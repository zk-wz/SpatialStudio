@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import com.zkwz.spatialstudio.media.MediaBenchmarkDecode
import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.pico.spatial.core.container.SpatialContainerManager
import com.pico.spatial.ui.platform.containers.openWindowContainer
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.runtime.api.SessionId
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Host attachment content limit in dp; the same bound ModelWindow normalizes against. */
internal const val MAX_HOST_PANEL_DP = 2048

/**
 * Real measured geometry of an attached tool, supplied by the Stage scene. [pose] is the measured
 * Stage-owner-space transform used for the one-time release animation; [placement] is the same
 * pose with an explicit Stage reference for later re-projection on another Stage. Its
 * `pixelsPerMeter` must be `widthPx / measuredWidthM` so the independent window keeps the
 * attached panel's exact physical size.
 */
internal data class TranslationDetachSeed(
    val placement: ShellPresentationMemory,
    val pose: ShellPose,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * The ONLY adapter between the app and PICO window containers. All container
 * operations (open/close/validate) go through this class; nothing else may call
 * SpatialContainerManager or the container DSL (module boundary, AGENTS.md).
 */
class SpatialWindowHost(
    private val context: Context,
    val registry: WindowContainerRegistry,
    private val sessionId: SessionId,
    private val childWindowFrameConfig: ChildWindowFrameConfig = ChildWindowFrameConfig(),
) {
    val mouseWheelMode get() = (context.applicationContext as SpatialWindowHostProvider).mouseWheelMode
    val workspace = WorkspaceController(this, context)
    internal val environmentPreparation = EnvironmentPreparation()
    internal val modelWorldArchive = ModelWorldArchive(java.io.File(context.filesDir, "model-worlds-v11.json"))
    internal val noteWindows = NoteWindows(this, context)
    val noteClipboard = NoteClipboard(context.applicationContext as android.app.Application)
    internal val calendarWidgetMonths by lazy { CalendarWidgetMonths(context.applicationContext) }
    internal val audioDiscSettings by lazy { AudioDiscSettings(context.applicationContext) }
    val savedNotes get() = noteWindows.store.notes
    val savedNotesLoadFailed get() = noteWindows.store.loadFailed
    fun reloadSavedNotes() = noteWindows.store.reload()
    fun openSavedNote(entryId: String): WindowId? = noteWindows.reopen(entryId)

    /** Main-thread Stage notification. Close the returned lease to dismiss a persistent notice. */
    @androidx.annotation.MainThread
    fun showSystemNotification(title: String, message: String? = null, durationMillis: Long? = null): AutoCloseable? =
        workspace.presenter?.showSystemNotification(title, message, durationMillis)
    /** Validate the passthrough portal before entering Full; scene files load over that backdrop. */
    suspend fun prepareEnvironmentStageEntry(): AutoCloseable = environmentPreparation.reserve()
    internal fun surfaceSink(): LinuxSurfaceSink? = (context.applicationContext as? SpatialWindowHostProvider)?.surfaceSink
    private val sharedKeyboardRoute=kotlinx.coroutines.flow.MutableStateFlow(SharedKeyboardInputOverride())
    val sharedKeyboardInputOverride: kotlinx.coroutines.flow.StateFlow<SharedKeyboardInputOverride> = sharedKeyboardRoute.asStateFlow()
    internal val sharedKeyboard by lazy {SharedKeyboardController(context.applicationContext,this,sharedKeyboardRoute)}
    private val sharedKeyboardTag get()="shared-keyboard-${sessionId.raw}"
    internal fun openSharedKeyboardWindow(generation: Long) {
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.CONTAINER_OPEN_REQUEST,
            fields=mapOf("container" to WindowContainerSpecs.SHARED_KEYBOARD.containerName,"generation" to generation.toString()))
        SpatialContainerManager.openWindowContainer(context,WindowContainerSpecs.SHARED_KEYBOARD.containerName,
            sharedKeyboardTag,Bundle().apply {putLong("keyboard-generation",generation)})
    }
    internal fun closeSharedKeyboardWindow() {
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.CONTAINER_CLOSE_REQUEST,
            fields=mapOf("container" to WindowContainerSpecs.SHARED_KEYBOARD.containerName))
        SpatialContainerManager.closeWindowContainer(WindowContainerSpecs.SHARED_KEYBOARD.containerName,sharedKeyboardTag)
    }

    /** One app-owned Back correlation state shared by every content Activity, including screenshots. */
    internal val backInputCoordinator = BackInputCoordinator()
    private val screenshotPinActivities = mutableMapOf<WindowId, WeakReference<ScreenshotPinActivity>>()
    private val screenshotPinPixels = mutableMapOf<WindowId, Long>()
    private val screenshotPins = mutableMapOf<WindowId, java.io.File>()
    private val translations = lazy { TranslationSessions(TranslationViewModel.Factory(context.applicationContext as SpatialWindowHostProvider)) }
    internal val translationSessions by translations
    internal val contentSessions = HostContentSessions(context)
    internal val handGestureTraces by lazy { createHandGestureTraceStore(context.applicationContext) }
    internal val handGestureProfiles by lazy { HandGestureProfiles(context.applicationContext) }
    private val translationActivities = mutableMapOf<WindowId, WeakReference<TranslationActivity>>()
    internal val screenshotShortcutPresses = KeyboardShortcutPresses()
    internal val translationShortcutPresses = KeyboardShortcutPresses()
    /** A desktop chord claimed in Full keeps its Up out of Shared/content keyboards after handoff. */
    internal val desktopShortcutPresses = KeyboardShortcutPresses()
    private val mainHandler = Handler(Looper.getMainLooper())
    internal val inputShortcutKeys = InputShortcutKeys(mainHandler) { (context.applicationContext as SpatialWindowHostProvider).inputShortcuts }
    val quickInputAllowed get() = inputShortcutKeys.quickInputAllowed
    @androidx.annotation.MainThread
    fun setShortcutInputMethod(method: LinuxInputMethod) = inputShortcutKeys.setInputMethod(method)

    var recordingShortcut = false
        set(value) {
            field = value
            if (value) inputShortcutKeys.cancel()
        }
    private var pastingScreenshot = false
    private val screenshotScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pinCleanup = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mediaControls = java.util.concurrent.ConcurrentHashMap<WindowId, MediaWindowEndpoint>()
    private val linuxSurfaces = java.util.concurrent.ConcurrentHashMap<WindowId, WeakReference<SurfaceView>>()
    private val linuxDragEndpoints = java.util.concurrent.ConcurrentHashMap<WindowId, WeakReference<LinuxDragEndpoint>>()
    private val linuxSizing = mutableMapOf<WindowId, LinuxWindowSizingState>()
    private val windowZoomPreferences = context.getSharedPreferences("linux_window_zoom", Context.MODE_PRIVATE)

    private val nativeZoomPreferences = context.getSharedPreferences("native_window_zoom", Context.MODE_PRIVATE)
    private val nativeZoom = mutableMapOf<WindowId, WindowDisplayZoom>()
    private fun windowZoom(id: WindowId) = linuxSizing[id]?.zoom ?: nativeZoom[id]

    internal fun windowZoomPercent(id: WindowId): Int? = windowZoom(id)?.percent

    internal fun windowZoomFactor(id: WindowId): Float = windowZoom(id)?.factor ?: 1f

    internal fun resizeSharedNative(activity: Activity, id: WindowId, size: IntSize): Boolean = runCatching {
        SpatialContainerManager.resizeWindowContainer(retrievePicoContainerId(activity), size.width, size.height)
        true
    }.onFailure {
        StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, Events.SURFACE_CHANGED,
            windowId = id.raw, result = "error", fields = mapOf("state" to "native_zoom_resize",
                "error" to it.javaClass.simpleName))
    }.getOrDefault(false)

    internal fun selectWindowZoom(id: WindowId, percent: Int, savePreference: Boolean = true,
        sharedNative: SharedNativeZoom? = null) {
        val state = windowZoom(id) ?: return
        val previous = state.percent
        val oldFactor = state.factor
        val factor = windowZoomScale(percent)
        val ratio = factor / oldFactor
        if (sharedNative != null && ratio != 1f && !sharedNative.resize(oldFactor, factor)) return
        state.select(percent)
        if (ratio != 1f && sharedNative == null) {
            // The presentation density belongs to the window, never to its resize policy.
            val metadata = workspace.metadata
            val presentation = metadata.get(id, ShellMetadata.presentation)
            val free = metadata.get(id, ShellMetadata.freeLayout)
            val changes = buildList {
                presentation?.let { add(WindowMetadataMutation.Put(id, ShellMetadata.presentation,
                    it.copy(pixelsPerMeter = it.pixelsPerMeter / ratio))) }
                free?.let { add(WindowMetadataMutation.Put(id, ShellMetadata.freeLayout,
                    it.copy(pixelsPerMeter = it.pixelsPerMeter / ratio))) }
            }
            if (changes.isNotEmpty()) metadata.commit(metadata.revision, changes)
            val presenter = workspace.presenter
            if (presenter is ImmersiveScene) {
                if (!presenter.zoomWindow(id, ratio)) {
                    // Respect the existing managed-layout rejection without changing guest pixels.
                    state.select(previous)
                    val restore = buildList {
                        presentation?.let { add(WindowMetadataMutation.Put(id, ShellMetadata.presentation, it)) }
                        free?.let { add(WindowMetadataMutation.Put(id, ShellMetadata.freeLayout, it)) }
                    }
                    if (restore.isNotEmpty()) metadata.commit(metadata.revision, restore)
                    return
                }
            } else if (fixedLinuxRenderSize(id) == null) {
                (linuxSurfaces[id]?.get()?.context as? LinuxContainerActivity)
                    ?.applySharedDisplayZoom(restoreNaturalSize = !savePreference)
            }
        }
        if (!savePreference) return
        val record = registry.windows.value[id] ?: return
        if (id in nativeZoom) {
            nativeZoomPreferences.edit().putInt(record.contentSource.name, percent).apply()
        } else record.appId?.takeIf { it.isNotEmpty() }?.let {
            windowZoomPreferences.edit().putInt(it, percent).apply()
        }
    }
    private val windowBundles = mutableMapOf<WindowId, Bundle>()
    private val recoveryNotLaunched = mutableSetOf<WindowId>()
    @Volatile
    private var spatialDensity = 2.0f
    private var launcherActivity: WeakReference<Activity>? = null
    private var launcherRestart: Pair<Activity, CompletableDeferred<Unit>>? = null

    /** Bind only from the default container, never from Linux/media Activities. */
    fun bindLauncherContext(context: Context): AutoCloseable {
        var current: Context? = context
        while (current is ContextWrapper && current !is Activity) current = current.baseContext
        val activity = current as? Activity ?: return AutoCloseable {}
        launcherActivity = WeakReference(activity)
        launcherRestart?.let { (previous, ready) -> if (previous !== activity) ready.complete(Unit) }
        // The management window can paste/close pins, but must never capture itself.
        val shortcuts = ScreenshotShortcutKeys(activity)
        val previous = activity.window.callback
        val binding = object : android.view.Window.Callback by previous {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (desktopShortcutPresses.consumeExisting(event.keyCode, event.downTime,
                        event.action == android.view.KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
                return inputShortcutKeys.consumeExisting(event) || shortcuts.key(event) || previous.dispatchKeyEvent(event)
            }

        }
        activity.window.callback = binding
        return AutoCloseable {
            if (activity.window.callback === binding) activity.window.callback = previous
            if (launcherActivity?.get() === activity) launcherActivity = null
        }
    }

    /** Called after observed runtime exit/compositor cleanup. No process kill or delayed alarm. */
    suspend fun restartLauncher(): Boolean {
        withContext(Dispatchers.Main.immediate) {
            registry.windows.value.values.toList().filter {
                it.state != WindowState.CLOSED && it.state != WindowState.CLOSING
            }.forEach { closeWindow(it.windowId) }
        }
        if (withTimeoutOrNull(5_000L) {
            registry.windows.first { windows -> windows.values.all { it.state == WindowState.CLOSED } }
        } == null) return false
        val ready = CompletableDeferred<Unit>()
        return try {
            val launched = withContext(Dispatchers.Main.immediate) {
                val previous = launcherActivity?.get() ?: return@withContext false
                val component = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component
                    ?: return@withContext false
                launcherRestart = previous to ready
                previous.startActivity(Intent.makeRestartActivityTask(component))
                true
            }
            launched && withTimeoutOrNull(5_000L) { ready.await(); true } == true
        } finally {
            withContext(Dispatchers.Main.immediate) {
                if (launcherRestart?.second === ready) launcherRestart = null
            }
        }
    }

    // Retiring an Activity for a space change must not run the real business-close callback.
    private val retiringShared = mutableMapOf<WindowId, CompletableDeferred<Unit>>()
    private val detachedShared = mutableSetOf<WindowId>()

    internal suspend fun retireSharedEndpoints() {
        val pending = registry.windows.value.values.mapNotNull { record ->
            val id = record.windowId
            if (record.parkedInFull || !record.sharedCapable || record.state == WindowState.CLOSING || id in detachedShared) return@mapNotNull null
            retiringShared[id]?.let { return@mapNotNull it }
            val done = CompletableDeferred<Unit>()
            retiringShared[id] = done
            try {
                if (recoveryNotLaunched.remove(id)) finishSharedRetirement(id)
                else SpatialContainerManager.closeWindowContainer(record.containerName, record.tag)
            } catch (failure: Exception) {
                retiringShared.remove(id)
                throw failure
            }
            done
        }
        check(withTimeoutOrNull(8_000) { pending.forEach { it.await() }; true } == true)
        // Complete the Activity's destruction before a new output claims its WindowId.
        kotlinx.coroutines.yield()
    }

    internal fun retiringToStage(id: WindowId): Boolean {
        if (id in retiringShared) return true
        // The platform can dispose a container as soon as the Stage takes foreground.
        val space = workspace.state.value
        return space.switching && space.target == WorkspaceMode.IMMERSIVE &&
            registry.windows.value[id]?.let { !it.parkedInFull && it.sharedCapable && it.state == WindowState.OPEN } == true
    }

    private fun finishSharedRetirement(id: WindowId): Boolean {
        if (!retiringToStage(id)) return false
        val done = retiringShared.remove(id)
        registry.advancePresentation(id)
        translationSessions.forgetEndpoint(id)
        if (workspace.state.value.switching) detachedShared.add(id)
        else restoreSharedEndpoint(id) // Late retirement after rollback.
        done?.complete(Unit)
        return true
    }

    internal fun commitSharedRetirement() {
        detachedShared.forEach { linuxSizing[it]?.changeSpace() }
        detachedShared.clear()
        registry.resumeFullWindows()
    }

    internal fun rollbackSharedRetirement() {
        detachedShared.toList().forEach { restoreSharedEndpoint(it) }
        detachedShared.clear()
    }

    internal fun recreateSharedEndpoints(records: Collection<WindowRecord> = registry.windows.value.values): Boolean {
        var restored = true
        for (record in records) {
            if (record.parkedInFull) {
                if (record.contentSource == WindowContentSource.LINUX) surfaceSink()?.onVisibility(record.windowId, 0)
                continue
            }
            if (!record.sharedCapable || record.state != WindowState.OPEN) continue
            val id = record.windowId
            linuxSizing[id]?.changeSpace()
            if (record.contentSource == WindowContentSource.HOST_MEDIA) contentSessions.leaveStage(id)
            if (record.contentSource == WindowContentSource.HOST_TRANSLATION) {
                windowBundles[id]?.putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, childWindowFrameConfig.edgePx(spatialDensity))
            }
            if (!restoreSharedEndpoint(id)) restored = false
        }
        return restored
    }

    private fun restoreSharedEndpoint(id: WindowId): Boolean {
        val opened = requestSharedWindow(id)
        if (!opened) recoveryNotLaunched.add(id)
        return opened
    }

    private fun clearSharedRetirement(id: WindowId) {
        detachedShared.remove(id)
        retiringShared.remove(id)?.complete(Unit)
    }

    internal fun entryWindowIds(): List<WindowId> = registry.windows.value.values.mapNotNull { record ->
        val id = record.windowId
        val parked = id in workspace.desktop.state.value.membership ||
            workspace.metadata.get(id, ShellMetadata.windowOptions)?.minimized == true
        id.takeIf { record.state == WindowState.OPEN && !record.onboardingOwned &&
            record.widgetMenu == null && (!parked || contentSessions.playing(id)) }
    }

    private fun hostWindowSizing(id: WindowId, bundle: Bundle): LinuxWindowSizing {
        val fallback = if (registry.windows.value[id]?.contentSource == WindowContentSource.HOST_FILES)
            WindowContainerSpecs.fullFileManagerInitialPixels(spatialDensity) else IntSize(1200, 800)
        return windowResizePolicy(id).constrain(bundleWindowSizing(bundle, defaultWidth = fallback.width, defaultHeight = fallback.height))
    }

    /**
     * Cold sizing must not plan content the Host attachment cannot present: Linux keeps its real
     * xdg bounds, host content additionally obeys the 2048dp attachment limit of this density.
     * The cap truncates only the maximum; a real minimum above it cannot be presented at all.
     */
    internal fun immersiveWindowSizing(id: WindowId): LinuxWindowSizing? {
        val record=registry.windows.value[id]?:return null
        val state=linuxSizing[id]
        val base=state?.effective ?: windowBundles[id]?.let { hostWindowSizing(id,it) } ?: return null
        return if(record.contentSource==WindowContentSource.LINUX) {
            val display=state?.committedDisplaySize
            if(fixedLinuxRenderSize(id)!=null && display!=null) linuxDisplaySizing(id, base.copy(width=display.width,height=display.height))
            else linuxDisplaySizing(id,state?.restorable ?: base)
        }
            else hostAttachmentSizing(base, windowResizePolicy(id))
    }
    private fun hostAttachmentSizing(value: LinuxWindowSizing, policy: WindowResizePolicy): LinuxWindowSizing? {
        val normalized=value.normalized()
        val maximum=(MAX_HOST_PANEL_DP*spatialDensity).roundToInt().coerceAtLeast(1)
        if(normalized.minWidth>maximum || normalized.minHeight>maximum)return null
        val maxWidth=minOf(normalized.maxWidth,maximum);val maxHeight=minOf(normalized.maxHeight,maximum)
        return policy.constrain(normalized.copy(width=normalized.width.coerceIn(normalized.minWidth,maxWidth),
            height=normalized.height.coerceIn(normalized.minHeight,maxHeight),maxWidth=maxWidth,maxHeight=maxHeight))
    }
    internal fun immersiveContentScale(id: WindowId): Float =
        WindowContainerSpecs.immersiveContentScale(registry.windows.value[id]?.containerName)

    /** Pixel-authored surfaces and measured detach seeds keep their original geometry units. */
    internal fun immersiveLogicalDensity(id: WindowId): Float? {
        val record = registry.windows.value[id] ?: return null
        return record.contentSource.takeIf { it.dpLayout }?.let {
            spatialDensity * WindowContainerSpecs.immersiveContentScale(record.containerName)
        }
    }

    internal fun immersiveBodyZoom(id: WindowId): Float =
        if (registry.windows.value[id]?.contentSource?.ordinaryHostUi == true &&
            windowBundles[id]?.containsKey(BUNDLE_KEY_MEDIA_BENCHMARK_DECODE) != true)
            WindowContainerSpecs.FULL_HOST_BODY_SCALE else 1f

    internal fun windowResizePolicy(id: WindowId): WindowResizePolicy =
        workspace.metadata.get(id, ShellMetadata.resizePolicy) ?: WindowResizePolicy.Default

    private fun setFixedLinuxResize(id: WindowId, size: IntSize) {
        val metadata = workspace.metadata
        val raster = size.fitInside(PICO_PLANAR_MAX_WIDTH, PICO_PLANAR_MAX_HEIGHT)
        metadata.commit(metadata.revision, listOf(WindowMetadataMutation.Put(id, ShellMetadata.resizePolicy,
            WindowResizePolicy(aspect = size, resolution = WindowRenderResolution.Fixed(raster)))))
    }

    internal fun fixedLinuxRenderSize(id: WindowId): IntSize? {
        val fixed = windowResizePolicy(id).resolution as? WindowRenderResolution.Fixed ?: return null
        return linuxSizing[id]?.temporaryRenderSize ?: fixed.pixels
    }

    internal fun linuxDisplaySizing(id: WindowId, value: LinuxWindowSizing): LinuxWindowSizing {
        if (fixedLinuxRenderSize(id) == null || linuxSizing[id]?.temporaryRenderSize != null) return value.normalized()
        // Guest min/max limit its render dimensions. They do not cap the size of that texture on screen.
        return windowResizePolicy(id).constrain(LinuxWindowSizing(value.width, value.height).normalized())
    }

    internal fun rememberLinuxDisplaySize(id: WindowId, size: IntSize) {
        if (linuxSizing[id]?.temporaryRenderSize == null)
            linuxSizing[id]?.onPresentationCommitted(size.width, size.height)
    }

    internal fun recreateImmersiveEndpoint(id: WindowId): Boolean {
        if (workspace.state.value.mode != WorkspaceMode.IMMERSIVE) return false
        val record=registry.windows.value[id]?:return false
        if(record.state!=WindowState.OPEN && record.state!=WindowState.OPENING)return false
        val presenter=workspace.presenter?:return false
        return try {
            if(record.contentSource==WindowContentSource.LINUX)presenter.open(id,immersiveWindowSizing(id)?:return false)
            else openTaggedContainer(id,record.containerName,record.tag,windowBundles[id]?:return false)
            true
        } catch(failure: Exception) {
            StructuredLog.event(LogLevel.ERROR,Component.WINDOW_HOST,"desktop_restore",windowId=id.raw,result="presentation_unavailable",
                fields=mapOf("reason" to failure.javaClass.simpleName))
            false
        }
    }
    /** Only a really committed host frame calls this; it becomes the cold-restore geometry. */
    internal fun rememberHostSize(id: WindowId,width: Int,height: Int) {
        windowBundles[id]?.apply {putInt(BUNDLE_KEY_WINDOW_WIDTH,width);putInt(BUNDLE_KEY_WINDOW_HEIGHT,height)}
    }

    fun initialLinuxWindowBudget(): InitialLinuxWindowBudget {
        val density = spatialDensity
        val contentLimit = initialLinuxWindowContentLimit(density, childWindowFrameConfig)
        return InitialLinuxWindowBudget(
            contentLimit.width,
            contentLimit.height,
            childWindowFrameConfig.edgePx(density),
        )
    }

    init {
        // Only the compositor knows if a guest close is pending. A container
        // receipt is never a request to stop an application.
        registry.onClosed = { windowId ->
            forgetWindow(windowId)
            surfaceSink()?.onWindowContainerClosed(windowId)
        }
    }

    private fun forgetWindow(windowId: WindowId) {
        clearSharedRetirement(windowId)
        workspace.forget(windowId)
        if (translations.isInitialized()) translationSessions.close(windowId)
        contentSessions.close(windowId)
        noteWindows.windowClosed(windowId)
        translationActivities.remove(windowId)
        screenshotPinPixels.remove(windowId)
        screenshotPins.remove(windowId)?.let { file -> pinCleanup.execute { file.delete() } }
        linuxSizing.remove(windowId)
        nativeZoom.remove(windowId)
        windowBundles.remove(windowId)
        recoveryNotLaunched.remove(windowId)
    }

    /**
     * Opens the placeholder Linux content window. Never starts a guest process
     * (Phase 1 boundary). Throws IllegalStateException on failure after logging.
     */
    fun openLinuxWindow(
        windowId: WindowId = Ids.newWindowId(),
        parentId: String = PARENT_ID_MAIN,
        sizing: LinuxWindowSizing = DEFAULT_LINUX_WINDOW_SIZING,
        appId: String = "",
        peerPid: Int = 0,
        presentationRevision: Int = 0,
        fixedRender: Size? = null,
        guestMapped: Boolean = false,
    ): WindowId {
        check(!workspace.state.value.switching) { "workspace switch in progress" }
        linuxSizing[windowId] = LinuxWindowSizingState(sizing)
        val spec = WindowContainerSpecs.LINUX_WINDOW
        val framedSizing = sizing.withTransparentEdge(childWindowFrameConfig.edgePx(spatialDensity))
        val contentCornerRadiusPx = childWindowFrameConfig.contentCornerRadiusPx(spatialDensity)
        val normalizedSizing = framedSizing.content
        val containerSizing = framedSizing.container
        val tag = containerTag(sessionId.raw, windowId.raw) + "/presentation-$presentationRevision"
        registry.onOpenRequested(
            windowId,
            WindowContentSource.LINUX,
            spec.containerName,
            tag,
            parentId,
            presentationRevision = presentationRevision,
            guestMapped = guestMapped,
        )
        if (appId.isNotEmpty()) {
            registry.updateAppId(windowId, appId)
            linuxSizing[windowId]?.pendingZoomPercent = windowZoomPreferences.getInt(appId, 0).takeUnless { it == 0 }
        }
        registry.updatePeerPid(windowId, peerPid)
        fixedRender?.let { setFixedLinuxResize(windowId, IntSize(it.width, it.height)) }
        if (registry.windows.value[windowId]?.parkedInFull == true) {
            registry.onContainerOpened(windowId)
            surfaceSink()?.onVisibility(windowId, 0)
            return windowId
        }
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            try {
                checkNotNull(workspace.presenter) { "immersive endpoint unavailable" }.open(windowId, linuxDisplaySizing(windowId, sizing))
                registry.onContainerOpened(windowId)
                return windowId
            } catch (error: Exception) {
                registry.onContainerClosed(windowId)
                throw error
            }
        }
        return StructuredLog.span(
            Component.WINDOW_HOST,
            Events.CONTAINER_OPEN_REQUEST,
            windowId = windowId.raw,
            errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
        ) {
            try {
                val bundle = linuxBundle(windowId, parentId, sizing, 0)
                openTaggedContainer(windowId, spec.containerName, tag, bundle)
                registry.onContainerOpened(windowId)
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_OPENED,
                    windowId = windowId.raw, result = "ok",
                    fields = mapOf(
                        "container" to spec.containerName,
                        "tag" to tag,
                        "parentId" to parentId,
                        "initialSize" to "${normalizedSizing.width}x${normalizedSizing.height}",
                        "minSize" to "${normalizedSizing.minWidth}x${normalizedSizing.minHeight}",
                        "maxSize" to "${normalizedSizing.maxWidth}x${normalizedSizing.maxHeight}",
                        "containerInitialSize" to "${containerSizing.width}x${containerSizing.height}",
                        "transparentEdgePx" to framedSizing.edgePx.toString(),
                        "contentCornerRadiusPx" to contentCornerRadiusPx.toString(),
                        "appId" to appId,
                    ),
                )
            } catch (e: IllegalStateException) {
                registry.onContainerClosed(windowId)
                val code = if (e.message?.contains("not registered", ignoreCase = true) == true) {
                    ErrorCode.CONTAINER_NOT_REGISTERED
                } else {
                    ErrorCode.CONTAINER_OPEN_FAILED
                }
                StructuredLog.event(
                    LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_OPEN_REQUEST,
                    windowId = windowId.raw, result = "error", errorCode = code,
                    fields = mapOf("container" to spec.containerName, "detail" to (e.message ?: "")),
                )
                throw e
            }
            windowId
        }
    }

    private fun linuxBundle(id: WindowId, parent: String, sizing: LinuxWindowSizing, generation: Int): Bundle {
        val framed = sizing.withTransparentEdge(childWindowFrameConfig.edgePx(spatialDensity))
        val content = framed.content
        return Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, id.raw)
            putInt(BUNDLE_KEY_WINDOW_GENERATION, generation)
            putInt(BUNDLE_KEY_WINDOW_PRESENTATION_REVISION, registry.windows.value[id]?.presentationRevision ?: 0)
            putString(BUNDLE_KEY_PARENT_ID, parent)
            putInt(BUNDLE_KEY_WINDOW_WIDTH, content.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, content.height)
            putInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, content.minWidth)
            putInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, content.minHeight)
            putInt(BUNDLE_KEY_WINDOW_MAX_WIDTH, content.maxWidth)
            putInt(BUNDLE_KEY_WINDOW_MAX_HEIGHT, content.maxHeight)
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, framed.edgePx)
            putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, childWindowFrameConfig.contentCornerRadiusPx(spatialDensity))
        }
    }

    internal fun ownsLinuxEndpoint(id: WindowId, generation: Int, revision: Int): Boolean =
        registry.ownsEndpoint(id, generation, revision)

    /** Recreated Activities consume the latest content size, not the original Intent size. */
    internal fun currentLinuxWindowSizing(id: WindowId, generation: Int, revision: Int): LinuxWindowSizingState? =
        linuxSizing[id]?.takeIf { ownsLinuxEndpoint(id, generation, revision) }

    fun updateLinuxWindowSizing(id: WindowId, sizing: LinuxWindowSizing, revision: Int, fixedRender: Size?) {
        if (registry.windows.value[id]?.presentationRevision != revision) return
        val normalized = sizing.normalized()
        linuxSizing[id]?.updateNatural(normalized)
        fixedRender?.let { setFixedLinuxResize(id, IntSize(it.width, it.height)) }
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            workspace.presenter?.constraintsChanged(id,linuxDisplaySizing(id,normalized))
            return
        }
        PicoWindowSizing.updateSizing(id)
    }

    fun onLinuxFrameSubmitted(id: WindowId, generation: Int, revision: Int,
        contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int,
        renderLeft: Int, renderTop: Int, renderWidth: Int, renderHeight: Int): Boolean {
        val record = registry.windows.value[id] ?: return false
        if (record.generation != generation || record.presentationRevision != revision ||
            record.state == WindowState.CLOSING || record.surfaceAttachFailed) return false
        // Only a frame the presentation really accepted certifies the body; a rejected or
        // out-of-target rect leaves the previous committed display in place.
        val presenter = workspace.presenter
        if (presenter == null) {
            val activity = linuxSurfaces[id]?.get()?.context as? LinuxContainerActivity ?: return false
            activity.onCommittedSurfaceViewport(
                modelContentViewport(contentLeft, contentTop, contentWidth, contentHeight),
                modelContentViewport(renderLeft, renderTop, renderWidth, renderHeight),
            )
            if (fixedLinuxRenderSize(id) == null && contentWidth > 0 && contentHeight > 0)
                rememberLinuxDisplaySize(id, activity.renderSizeForOutput(IntSize(contentWidth, contentHeight)))
        } else {
            val committed = presenter.frameReady(id, contentLeft, contentTop, contentWidth, contentHeight) ?: return false
            rememberLinuxDisplaySize(id, IntSize(committed.width, committed.height))
        }
        if (registry.onRecoveredSurface(id, generation)) {
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "container_recovered", windowId = id.raw,
                fields = mapOf("generation" to generation.toString()))
        }
        registry.setContentReady(id, generation, revision, true)
        applySavedWindowZoom(id)
        return true
    }

    private fun applySavedWindowZoom(id: WindowId) {
        val state = linuxSizing[id] ?: return
        val percent = state.pendingZoomPercent ?: return
        state.pendingZoomPercent = null
        selectWindowZoom(id, percent, savePreference = false)
    }

    internal fun onLinuxSurfacePreparing(id: WindowId, generation: Int, revision: Int) {
        registry.setContentReady(id, generation, revision, false)
    }

    internal fun onLinuxSurfaceReady(id: WindowId, generation: Int, revision: Int, width: Int, height: Int) {
        if (!ownsLinuxEndpoint(id, generation, revision)) return
        linuxSizing[id]?.renderSurfaceSize = IntSize(width,height)
        if (fixedLinuxRenderSize(id) == null) linuxSizing[id]?.onSurfaceSize(width, height)
    }

    fun onLinuxSurfaceAttachFailed(id: WindowId, generation: Int, revision: Int) {
        if (!ownsLinuxEndpoint(id, generation, revision)) return
        registry.surfaceAttachFailed(id, generation, revision)
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "surface_attach_failed", windowId = id.raw,
            result = "error", errorCode = ErrorCode.COMPOSITOR_SURFACE_INVALID,
            fields = mapOf("generation" to generation.toString(), "revision" to revision.toString()))
    }

    /** A lost Android endpoint is not permission to destroy the Linux window or its parent model. */
    internal fun onLinuxContainerDestroyed(id: WindowId, generation: Int, revision: Int) {
        val record = registry.windows.value[id] ?: return
        if (record.generation != generation || record.presentationRevision != revision) return
        if (record.state == WindowState.CLOSING) {
            registry.onContainerClosed(id)
            return
        }
        if (finishSharedRetirement(id)) return
        // A failed endpoint preserves the document; only an explicit restore retries.
        if (record.recovering) {
            recoveryNotLaunched.add(id)
            reportRecoveryFailure(id, generation)
            return
        }
        val next = registry.beginRecovery(id, generation) ?: return
        recoveryNotLaunched.add(id)
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "container_lost", windowId = id.raw,
            fields = mapOf("generation" to generation.toString(), "nextGeneration" to next.generation.toString()))
        (context.applicationContext as? SpatialWindowHostProvider)?.surfaceSink?.requestApplicationClose(id)
        // A loading endpoint has no guest buffer to restore. Its first mapped
        // request can supply the missing presentation later.
        if (!next.guestMapped) return
        mainHandler.postDelayed({
            val current = registry.windows.value[id]
            if (current?.generation != next.generation || current.presentationRevision != next.presentationRevision || !current.recovering || !current.guestMapped || current.state == WindowState.CLOSING) return@postDelayed
            launchRecovery(current)
        }, 700)
    }

    fun onLinuxMapped(id: WindowId, revision: Int) {
        val previous = registry.windows.value[id] ?: return
        if (previous.presentationRevision != revision || previous.guestMapped) return
        registry.onGuestMapped(id, revision)
        if (previous.recovering && previous.state != WindowState.CLOSING && id in recoveryNotLaunched) {
            launchRecovery(previous)
        }
    }

    private fun launchRecovery(record: WindowRecord): Boolean {
        val id = record.windowId
        return try {
            val sizing = linuxSizing[id]?.effective ?: error("missing Linux sizing")
            recoveryNotLaunched.remove(id)
            openTaggedContainer(id, record.containerName, record.tag,
                linuxBundle(id, record.parentId, sizing, record.generation))
            mainHandler.postDelayed({
                val pending = registry.windows.value[id]
                if (pending?.generation == record.generation && pending.presentationRevision == record.presentationRevision && pending.recovering) {
                    // Surface creation can wait for headset wake/foreground indefinitely.
                    // Missing display readiness is never permission to discard a document.
                    StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "container_recovery_waiting",
                        windowId = id.raw, fields = mapOf("generation" to record.generation.toString()))
                }
            }, 5000)
            true
        } catch (_: Exception) {
            recoveryNotLaunched.add(id)
            reportRecoveryFailure(id, record.generation)
            false
        }
    }

    private fun reportRecoveryFailure(id: WindowId, generation: Int) {
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "container_recovery_failed", windowId = id.raw,
            fields = mapOf("generation" to generation.toString()))
    }

    /** Resize an existing Linux container by physical pixels, within its xdg bounds. */
    fun resizeWindow(
        windowId: WindowId,
        width: Int,
        height: Int,
        transientOverflow: Boolean = false,
    ): Boolean {
        if (fixedLinuxRenderSize(windowId) != null) {
            return workspace.presenter?.resize(windowId, linuxDisplaySizing(windowId, LinuxWindowSizing(width, height))) == true
        }
        linuxSizing[windowId]?.requestResize(width, height, transientOverflow)
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            return workspace.presenter?.resize(windowId, linuxSizing[windowId]?.effective ?: return false) == true
        }
        return PicoWindowSizing.requestResize(windowId, width, height, transientOverflow)
    }

    fun resizeLinuxClientWindow(id: WindowId, width: Int, height: Int, transientOverflow: Boolean,
        clientGeometryChanged: Boolean): Boolean {
        val policy = windowResizePolicy(id)
        val fixed = policy.resolution as? WindowRenderResolution.Fixed
            ?: return resizeWindow(id, width, height, transientOverflow)
        val state = linuxSizing[id] ?: return false
        val requested = IntSize(width, height)
        var display = requested
        if (clientGeometryChanged) {
            setFixedLinuxResize(id, requested)
            state.updateTemporaryRenderSize(null)
        } else if (transientOverflow) {
            val raster = requested.fitInside(PICO_PLANAR_MAX_WIDTH,PICO_PLANAR_MAX_HEIGHT)
            if (raster == fixed.pixels && state.temporaryRenderSize != null)
                display = state.committedDisplaySize ?: requested
            state.updateTemporaryRenderSize(raster.takeUnless { it == fixed.pixels })
        }
        state.requestResize(width, height, transientOverflow)
        return if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            workspace.presenter?.resize(id, linuxDisplaySizing(id,
                state.effective.copy(width=display.width,height=display.height))) == true
        } else true // The live Activity observes the natural size and applies it to its native window.
    }

    internal fun registerLinuxSurface(windowId: WindowId, surfaceView: SurfaceView) {
        linuxSurfaces[windowId] = WeakReference(surfaceView)
    }

    internal fun registerLinuxDragEndpoint(windowId: WindowId, endpoint: LinuxDragEndpoint) {
        linuxDragEndpoints[windowId] = WeakReference(endpoint)
    }

    internal fun unregisterLinuxDragEndpoint(windowId: WindowId, endpoint: LinuxDragEndpoint) {
        linuxDragEndpoints.computeIfPresent(windowId) { _, reference ->
            if (reference.get() === endpoint) null else reference
        }
    }

    /** Called on the same main queue as all other window callbacks. */
    fun startGuestDrag(request: GuestDragRequest): Boolean =
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE)
            workspace.presenter?.startGuestDrag(request) == true
        else linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.startGuestDrag(request) == true

    fun updateGuestDragIcon(request: GuestDragRequest, width: Int, height: Int, rgba: ByteArray) {
        linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.updateGuestDragIcon(request.dragId, width, height, rgba)
    }

    fun endGuestDrag(request: GuestDragRequest) {
        workspace.presenter?.endGuestDrag(request.dragId)
        linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.endGuestDrag(request.dragId)
    }

    internal fun unregisterLinuxSurface(windowId: WindowId, surfaceView: SurfaceView) {
        linuxSurfaces.computeIfPresent(windowId) { _, reference ->
            if (reference.get() === surfaceView) null else reference
        }
    }

    internal fun linuxSurfaceForDebug(windowId: WindowId): SurfaceView? {
        val surface = linuxSurfaces[windowId]?.get()
        if (surface == null) linuxSurfaces.remove(windowId)
        return surface
    }

    internal fun linuxSurfacesForDebug(): Map<WindowId, SurfaceView> = buildMap {
        linuxSurfaces.forEach { (windowId, reference) ->
            val surface = reference.get()
            if (surface == null) {
                linuxSurfaces.remove(windowId, reference)
            } else {
                put(windowId, surface)
            }
        }
    }

    internal fun bindScreenshotPin(id: WindowId, activity: ScreenshotPinActivity) { screenshotPinActivities[id] = WeakReference(activity) }
    internal fun unbindScreenshotPin(id: WindowId, activity: ScreenshotPinActivity): Boolean {
        if (screenshotPinActivities[id]?.get() !== activity) return false
        screenshotPinActivities.remove(id)
        return true
    }
    internal fun pinActivityForDebug(id: WindowId): ScreenshotPinActivity? = if (BuildConfig.DEBUG) screenshotPinActivities[id]?.get() else null

    internal fun bindTranslation(id: WindowId, activity: TranslationActivity) {
        translationActivities[id] = WeakReference(activity)
    }
    internal fun resizeTranslation(activity: TranslationActivity, width: Int, height: Int) {
        SpatialContainerManager.resizeWindowContainer(retrievePicoContainerId(activity), width.coerceIn(PICO_PLANAR_MIN_WIDTH, PICO_PLANAR_MAX_WIDTH),
            height.coerceIn(PICO_PLANAR_MIN_HEIGHT, PICO_PLANAR_MAX_HEIGHT))
    }
    internal fun unbindTranslation(id: WindowId, activity: TranslationActivity): Boolean {
        if (translationActivities[id]?.get() !== activity) return false
        translationActivities.remove(id)
        return true
    }
    internal fun translationActivityForDebug(id: WindowId): TranslationActivity? = if (BuildConfig.DEBUG) translationActivities[id]?.get() else null

    /** A store launch owns a fresh session and has no attached panel to detach. */
    fun openTranslation(): WindowId? {
        if (!(context.applicationContext as SpatialWindowHostProvider).translationPreferences.enabled) return null
        val full = workspace.state.value.mode == WorkspaceMode.IMMERSIVE
        val spec = WindowContainerSpecs.TRANSLATION
        val size = if (full) expectedPx(FULL_TRANSLATION_WIDTH_DP.toInt(), FULL_TRANSLATION_HEIGHT_DP.toInt(), spatialDensity)
            else expectedPx(spec.widthDp, spec.heightDp, spatialDensity)
        return openTranslationWindow(size)
    }

    /**
     * Transfer the exact session; source closure cannot cancel the detached window's work.
     * [seed] is the real measured attached-tool geometry in Full Stage, so the new window keeps
     * the attached panel's size and pose instead of jumping to the default front position.
     * Shared Stage keeps the system transparent edge; Full Stage owns the window transform and
     * adds no edge.
     *
     * The placement and business size are written before [openTaggedContainer] so the
     * first composition already reads its own session; a failure rolls the transfer back.
     */
    internal fun detachTranslation(source: WindowId, heightDp: Float, seed: TranslationDetachSeed? = null): WindowId {
        val model = translationSessions.model(source)
        check(model.state.value.visible)
        val immersive = workspace.state.value.mode == WorkspaceMode.IMMERSIVE
        // Full Stage must keep real pose continuity; never fall back to the default front position.
        check(!immersive || seed != null) { "translation seed unavailable" }
        val placement = seed?.placement?.let {
            require(it.pixelsPerMeter.isFinite() && it.pixelsPerMeter > 0f) { "translation seed scale invalid" }
            // The seed keeps root scale separate from body geometry for standard window chrome.
            it
        }
        if (immersive) {
            requireNotNull(seed) { "translation seed unavailable" }
            require(seed.widthPx > 0 && seed.heightPx > 0) { "translation seed size invalid" }
        }
        val size = if (immersive) IntSize(checkNotNull(seed).widthPx, seed.heightPx)
            else IntSize((model.state.value.widthDp * spatialDensity).toInt(), (heightDp * spatialDensity).toInt())
        return openTranslationWindow(size, source, placement)
    }

    private fun openTranslationWindow(size: IntSize, source: WindowId? = null,
        placement: ShellPresentationMemory? = null): WindowId {
        check(registry.windows.value.values.count { it.contentSource == WindowContentSource.HOST_TRANSLATION } < 16)
        val id = Ids.newWindowId()
        val spec = WindowContainerSpecs.TRANSLATION
        val tag = containerTag(sessionId.raw, id.raw)
        val edge = if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) 0 else childWindowFrameConfig.edgePx(spatialDensity)
        val width = size.width + edge * 2
        val height = size.height + edge * 2
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, id.raw)
            putInt(BUNDLE_KEY_WINDOW_WIDTH, width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, height)
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, edge)
        }
        registry.onOpenRequested(id, WindowContentSource.HOST_TRANSLATION, spec.containerName, tag, PARENT_ID_MAIN,
            title = context.getString(R.string.translation_title))
        var transferred = false
        try {
            if (source != null) {
                translationSessions.transfer(source, id)
                transferred = true
            }
            if (placement != null) {
                check(workspace.rememberPresentation(id, placement)) { "translation seed rejected" }
            }
            val model = translationSessions.model(id)
            if (source == null) model.open()
            model.resize(size.width / spatialDensity, size.height / spatialDensity)
            openTaggedContainer(id, spec.containerName, tag, bundle)
            registry.onContainerOpened(id)
            translationSessions.forgetEndpoint(id)
        } catch (failure: Exception) {
            workspace.forget(id)
            if (source == null) translationSessions.close(id)
            else if (transferred) runCatching { translationSessions.transfer(id, source) }
            registry.onContainerClosed(id)
            throw failure
        }
        return id
    }

    /** Takes ownership only after the container open succeeds. No guest process/session is created. */
    internal fun openScreenshotPin(file: java.io.File, width: Int, height: Int, source: WindowId? = null): WindowId {
        check(screenshotPins.size < 16 && screenshotPinPixels.values.sum() + width.toLong() * height <= 64_000_000L) { "pin_limit" }
        require(file.parentFile == java.io.File(context.cacheDir, "screenshot-pins"))
        require(width > 0 && height > 0 && width.toLong() * height <= WindowScreenshot.MAX_PIXELS)
        val id = Ids.newWindowId()
        val spec = WindowContainerSpecs.SCREENSHOT_PIN
        val tag = containerTag(sessionId.raw, id.raw)
        val edge = childWindowFrameConfig.edgePx(spatialDensity)
        val radius = childWindowFrameConfig.contentCornerRadiusPx(spatialDensity)
        val original = IntSize(width, height)
        val policy = WindowResizePolicy(aspect = original, resolution = WindowRenderResolution.Fixed(original))
        val size = LinuxWindowSizing(width, height)
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, id.raw)
            putString("screenshot-token", file.name)
            putInt(BUNDLE_KEY_WINDOW_WIDTH, size.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, size.height)
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, edge)
            putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, radius)
        }
        registry.onOpenRequested(id, WindowContentSource.HOST_IMAGE, spec.containerName, tag, PARENT_ID_MAIN,
            title = context.getString(R.string.screenshot_pin_title))
        val metadata = workspace.metadata
        metadata.commit(metadata.revision, listOf(
            WindowMetadataMutation.Put(id, ShellMetadata.windowOptions, ShellWindowOptions(pinned = true)),
            WindowMetadataMutation.Put(id, ShellMetadata.resizePolicy, policy),
        ))
        screenshotPins[id] = file
        screenshotPinPixels[id] = width.toLong() * height
        try {
            if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE && source != null) {
                val displayWidth = hostAttachmentSizing(size, policy)?.width ?: width
                workspace.presenter?.screenshotPlacement(source, displayWidth, 32f * spatialDensity)?.let {
                    workspace.rememberPresentation(id, it)
                }
            }
            openTaggedContainer(id, spec.containerName, tag, bundle)
            registry.onContainerOpened(id)
        } catch (e: Exception) {
            screenshotPins.remove(id)
            screenshotPinPixels.remove(id)
            registry.onContainerClosed(id)
            throw e
        }
        // Bound abandoned process-death files, while keeping every currently owned pin.
        val owned = screenshotPins.values.map { it.name }.toSet()
        pinCleanup.execute {
            file.parentFile?.listFiles()?.filter { it.isFile && it.name !in owned }
                ?.sortedByDescending { it.lastModified() }?.drop(16)?.forEach { it.delete() }
        }
        return id
    }

    fun closeAllScreenshotPins() {
        registry.windows.value.values.filter { !it.parkedInFull && it.contentSource == WindowContentSource.HOST_IMAGE && it.state != WindowState.CLOSED && it.state != WindowState.CLOSING }
            .map { it.windowId }.forEach(::closeWindow)
    }

    internal fun pinClipboard(activity: Activity) {
        if (pastingScreenshot) return
        pastingScreenshot = true
        screenshotScope.launch {
            var bitmap: android.graphics.Bitmap? = null
            var file: java.io.File? = null
            try {
                bitmap = readScreenshotClipboard(activity)
                if (bitmap == null) {
                    android.widget.Toast.makeText(activity, R.string.screenshot_clipboard_empty, android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    file = writeScreenshotPinFile(context, bitmap)
                    openScreenshotPin(file, bitmap.width, bitmap.height)
                    file = null
                }
            } catch (_: Exception) {
                android.widget.Toast.makeText(activity, R.string.screenshot_failed, android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                bitmap?.recycle()
                file?.let { unused -> pinCleanup.execute { unused.delete() } }
                pastingScreenshot = false
            }
        }
    }

    internal fun screenshotPinFile(id: WindowId, token: String): java.io.File? =
        screenshotPins[id]?.takeIf { it.name == token }

    internal fun screenshotPinSource(id: WindowId): java.io.File? = screenshotPins[id]

    /** Transient Host task for the Full Space guide; no guest or catalog entry. */
    internal fun openOnboardingDemo(kind: OnboardingDemoKind=OnboardingDemoKind.TEST_APP,title:String?=null): WindowId {
        val id=Ids.newWindowId()
        val tag=containerTag(sessionId.raw,id.raw)
        val name="onboarding-demo"
        val size=WindowContainerSpecs.fullHostInitialPixels(WindowContainerSpecs.IMMERSIVE_SETTINGS,spatialDensity)
        registry.onOpenRequested(id,WindowContentSource.HOST_ONBOARDING_DEMO,name,tag,PARENT_ID_MAIN,
            title=title?:context.getString(kind.titleRes),recallInFullSpace=false,onboardingDemoKind=kind,onboardingOwned=true)
        val bundle=Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID,id.raw);putString(BUNDLE_KEY_PARENT_ID,PARENT_ID_MAIN)
            putInt(BUNDLE_KEY_WINDOW_WIDTH,if(kind.isPractice)(size.width*.84f).toInt() else size.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT,if(kind.isPractice)(size.height*.84f).toInt() else size.height)
        }
        try {openTaggedContainer(id,name,tag,bundle);registry.onContainerOpened(id)}
        catch(error: Throwable) {onHostWindowDestroyed(id);throw error}
        return id
    }

    /** The gesture control page reuses this registered Full Space Host window. */
    internal fun openHandGestureDebug(): WindowId = openImmersiveSingletonHost(
        WindowContentSource.HOST_GESTURE_DEBUG, WindowContainerSpecs.HAND_GESTURE_DEBUG,
        context.getString(R.string.hand_gesture_debug_title),
    )

    internal fun openImmersiveSettings(
        title: String = context.getString(R.string.full_navigation_settings),
        initialStageOffset: Vector3? = null,
    ) {
        openImmersiveManagementPanel(WindowContentSource.HOST_SETTINGS, WindowContainerSpecs.IMMERSIVE_SETTINGS,
            title, initialStageOffset)
    }

    /** Restore or open the same Settings window and navigate to the requested section. */
    fun openImmersiveAdvancedSettings() = openImmersiveSettingsDestination(HostSettingsDestination.ADVANCED)

    internal fun openImmersiveGestureSettings() = openImmersiveSettingsDestination(HostSettingsDestination.GESTURES)

    private fun openImmersiveSettingsDestination(destination: HostSettingsDestination) {
        if (workspace.presenter?.acceptsInput != true) return
        openImmersiveManagementPanel(WindowContentSource.HOST_SETTINGS, WindowContainerSpecs.IMMERSIVE_SETTINGS,
            context.getString(R.string.full_navigation_settings))?.let { contentSessions.requestSettingsDestination(it, destination) }
    }

    fun bindHostSettingsDestinationHandler(id: WindowId, handler: (HostSettingsDestination) -> Unit): AutoCloseable =
        contentSessions.bindSettingsDestinationHandler(id, handler)

    internal fun openImmersiveModelPlacement(title: String = context.getString(R.string.full_navigation_library),onboardingOwned:Boolean=false): WindowId? =
        openImmersiveManagementPanel(WindowContentSource.HOST_MODEL_PLACEMENT,
            WindowContainerSpecs.IMMERSIVE_MODEL_PLACEMENT, title,onboardingOwned=onboardingOwned)

    internal fun openImmersiveAppCenter(onboardingOwned: Boolean=false): WindowId? {
        return openImmersiveManagementPanel(WindowContentSource.HOST_APP_CENTER, WindowContainerSpecs.IMMERSIVE_APP_CENTER,
            context.getString(R.string.full_navigation_apps),
            minimum = expectedPx(WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_WIDTH_DP, WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP, spatialDensity),onboardingOwned=onboardingOwned)
    }

    fun bindHostBackHandler(id: WindowId, handler: () -> Boolean): AutoCloseable =
        contentSessions.bindBackHandler(id, handler)

    private fun openImmersiveManagementPanel(source: WindowContentSource, spec: WindowContainerSpec,
        title: String, initialStageOffset: Vector3? = null, minimum: IntSize = expectedPx(720, 400, spatialDensity),onboardingOwned: Boolean=false): WindowId? =
        try {
            openImmersiveSingletonHost(source, spec, title, minimum, initialStageOffset,
                WindowContainerSpecs.fullHostInitialPixels(spec, spatialDensity),onboardingOwned)
        } catch (failure: Exception) {
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_OPEN_REQUEST,
                result = "error", errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
                fields = mapOf("container" to spec.containerName, "reason" to failure.javaClass.simpleName))
            null
        }

    private fun openImmersiveSingletonHost(
        source: WindowContentSource,
        spec: WindowContainerSpec,
        title: String,
        minimum: IntSize? = null,
        initialStageOffset: Vector3? = null,
        initialPixels: IntSize = expectedPx(spec.widthDp, spec.heightDp, spatialDensity),
        onboardingOwned: Boolean=false,
    ): WindowId {
        registry.windows.value.values.firstOrNull {
            it.contentSource == source && it.onboardingOwned==onboardingOwned && it.state != WindowState.CLOSED && it.state != WindowState.CLOSING
        }?.let { restoreWindow(it.windowId); return it.windowId }
        val id = Ids.newWindowId()
        val tag = containerTag(sessionId.raw, id.raw)
        registry.onOpenRequested(id, source, spec.containerName, tag, PARENT_ID_MAIN, title = title,recallInFullSpace=!onboardingOwned,onboardingOwned=onboardingOwned)
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, id.raw)
            putString(BUNDLE_KEY_PARENT_ID, PARENT_ID_MAIN)
            putInt(BUNDLE_KEY_WINDOW_WIDTH, initialPixels.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, initialPixels.height)
            minimum?.let {
                putInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, it.width)
                putInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, it.height)
            }
        }
        try {
            openTaggedContainer(id, spec.containerName, tag, bundle, initialStageOffset)
            registry.onContainerOpened(id)
        } catch (error: Throwable) {
            onHostWindowDestroyed(id)
            throw error
        }
        return id
    }

    internal fun registerWidgetMenu(id: WindowId, menu: WidgetMenuTarget, scene: ImmersiveScene) =
        registerWidgetWindow(id, menu, null, null, scene)

    internal fun registerNotePaper(id: WindowId, entryId: String, besideBook: String?, scene: ImmersiveScene) =
        registerWidgetWindow(id, null, entryId, besideBook, scene)

    private fun Bundle.putWidgetSize(size: LinuxWindowSizing) {
        putInt(BUNDLE_KEY_WINDOW_WIDTH, size.width)
        putInt(BUNDLE_KEY_WINDOW_HEIGHT, size.height)
        putInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, size.minWidth)
        putInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, size.minHeight)
        putInt(BUNDLE_KEY_WINDOW_MAX_WIDTH, size.maxWidth)
        putInt(BUNDLE_KEY_WINDOW_MAX_HEIGHT, size.maxHeight)
    }

    /** Only issued paper gets an independent stage pose. A widget owns its tool surface's placement. */
    private fun registerWidgetWindow(id: WindowId, menu: WidgetMenuTarget?, entryId: String?, besideBook: String?,
        scene: ImmersiveScene): Boolean {
        val spec = menu?.menuSpec() ?: WindowContainerSpecs.NOTE_PAPER
        val source = if (menu != null) WindowContentSource.HOST_WIDGET_MENU else WindowContentSource.HOST_NOTE_PAPER
        val tag = containerTag(sessionId.raw, id.raw)
        val size = noteWindowSizing(spec, spatialDensity)
        return try {
            val seed = besideBook?.let { scene.notePaperPlacement(it, size, spatialDensity) ?: return false }
            registry.onOpenRequested(id, source, spec.containerName, tag, PARENT_ID_MAIN,
                title = context.getString(if (menu?.libraryFor != null) R.string.note_library_title else menu?.kind?.menuTitle ?: R.string.note_paper_title), noteEntryId = entryId,
                recallInFullSpace = menu == null, widgetMenu = menu)
            if (seed != null) check(workspace.rememberPresentation(id, seed))
            val bundle = Bundle().apply {
                putString(BUNDLE_KEY_WINDOW_ID, id.raw)
                putString(BUNDLE_KEY_PARENT_ID, PARENT_ID_MAIN)
                putWidgetSize(size)
            }
            openTaggedContainer(id, spec.containerName, tag, bundle)
            registry.onContainerOpened(id)
            true
        } catch (error: Exception) {
            onHostWindowDestroyed(id)
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_OPEN_REQUEST,
                result = "error", errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
                fields = mapOf("container" to spec.containerName, "reason" to error.javaClass.simpleName))
            false
        }
    }

    fun openFileManager(directory: String = "~", title: String = "文件管理器",onboardingOwned:Boolean=false): WindowId {
        val id = Ids.newWindowId()
        val spec = WindowContainerSpecs.FILE_MANAGER
        val tag = containerTag(sessionId.raw, id.raw)
        registry.onOpenRequested(id, WindowContentSource.HOST_FILES, spec.containerName, tag, PARENT_ID_MAIN, title = title.take(160),recallInFullSpace=!onboardingOwned,onboardingOwned=onboardingOwned)
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, id.raw)
            putString(BUNDLE_KEY_PARENT_ID, PARENT_ID_MAIN)
            putString(BUNDLE_KEY_FILE_DIRECTORY, directory)
            if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
                val initial = WindowContainerSpecs.fullFileManagerInitialPixels(spatialDensity)
                putInt(BUNDLE_KEY_WINDOW_WIDTH, initial.width)
                putInt(BUNDLE_KEY_WINDOW_HEIGHT, initial.height)
            }
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, childWindowFrameConfig.edgePx(spatialDensity))
            putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, childWindowFrameConfig.contentCornerRadiusPx(spatialDensity))
        }
        try { openTaggedContainer(id, spec.containerName, tag, bundle); registry.onContainerOpened(id) }
        catch (failure: Throwable) { onHostWindowDestroyed(id); throw failure }
        return id
    }

    internal fun onHostWindowDestroyed(id: WindowId) {
        if (registry.windows.value[id]?.state != WindowState.CLOSING && finishSharedRetirement(id)) return
        windowBundles.remove(id)
        registry.onContainerClosed(id)
    }

    /** Opens a product host-decoded media window over a private app-files-relative source. */
    fun openMediaLibrary(title: String): WindowId = openMediaWindow(null, title, null)

    fun openMediaPlayer(mediaPath: String, title: String, benchmarkDecode: MediaBenchmarkDecode? = null): WindowId =
        openMediaWindow(mediaPath, title, benchmarkDecode)

    private fun openMediaWindow(mediaPath: String?, title: String, benchmarkDecode: MediaBenchmarkDecode?): WindowId {
        require(benchmarkDecode == null || BuildConfig.DEBUG)
        val windowId = Ids.newWindowId()
        val spec = WindowContainerSpecs.MEDIA_PLAYER
        val tag = containerTag(sessionId.raw, windowId.raw)
        val edgePx = childWindowFrameConfig.edgePx(spatialDensity)
        val contentCornerRadiusPx = childWindowFrameConfig.contentCornerRadiusPx(spatialDensity)
        val contentSize = if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE && benchmarkDecode == null)
            WindowContainerSpecs.fullHostInitialPixels(spec, spatialDensity)
        else expectedPx(spec.widthDp, spec.heightDp, spatialDensity)
        registry.onOpenRequested(
            windowId, WindowContentSource.HOST_MEDIA, spec.containerName, tag, PARENT_ID_MAIN,
            title = title.take(160),
        )
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, windowId.raw)
            putString(BUNDLE_KEY_PARENT_ID, PARENT_ID_MAIN)
            putBoolean(BUNDLE_KEY_MEDIA_LIBRARY, mediaPath == null)
            putString(BUNDLE_KEY_MEDIA_PATH, mediaPath)
            benchmarkDecode?.let { putString(BUNDLE_KEY_MEDIA_BENCHMARK_DECODE, it.name) }
            putString(BUNDLE_KEY_MEDIA_TITLE, title.take(160))
            putInt(BUNDLE_KEY_WINDOW_WIDTH, contentSize.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, contentSize.height)
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, edgePx)
            putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, contentCornerRadiusPx)
        }
        return try {
            openTaggedContainer(windowId, spec.containerName, tag, bundle)
            registry.onContainerOpened(windowId)
            StructuredLog.event(
                LogLevel.INFO,
                Component.WINDOW_HOST,
                Events.CONTAINER_OPENED,
                windowId = windowId.raw,
                result = "ok",
                fields = mapOf(
                    "container" to spec.containerName,
                    "tag" to tag,
                    "contentSize" to "${contentSize.width}x${contentSize.height}",
                    "transparentEdgePx" to edgePx.toString(),
                    "contentCornerRadiusPx" to contentCornerRadiusPx.toString(),
                ),
            )
            windowId
        } catch (e: Throwable) {
            registry.onContainerClosed(windowId)
            StructuredLog.event(
                LogLevel.ERROR,
                Component.WINDOW_HOST,
                Events.CONTAINER_OPEN_REQUEST,
                windowId = windowId.raw,
                result = "error",
                errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
                fields = mapOf("container" to spec.containerName, "detail" to (e.message ?: "")),
            )
            throw e
        }
    }

    internal fun registerMediaControl(windowId: WindowId, endpoint: MediaWindowEndpoint) {
        mediaControls[windowId] = endpoint
    }

    internal fun unregisterMediaControl(windowId: WindowId, endpoint: MediaWindowEndpoint) {
        mediaControls.remove(windowId, endpoint)
    }

    fun controlMediaPlayer(windowId: WindowId, command: MediaCommand): MediaPlaybackSnapshot? {
        if (workspace.state.value.mode != WorkspaceMode.IMMERSIVE) return mediaControls[windowId]?.execute(command)
        if (command == MediaCommand.Close) {
            val snapshot = contentSessions.mediaSnapshot(windowId) ?: return null
            closeWindow(windowId)
            return snapshot
        }
        return contentSessions.controlMedia(windowId, command)
    }

    fun selectMediaLibraryFileForDebug(windowId: WindowId, relativePath: String): Boolean =
        BuildConfig.DEBUG && mediaControls[windowId]?.selectLibraryMediaForDebug(relativePath) == true

    fun captureMediaFrame(windowId: WindowId, requestId: String): Boolean =
        mediaControls[windowId]?.captureFrame(requestId) ?: false

    internal fun mediaActivityForDebug(windowId: WindowId): MediaPlayerActivity? =
        if (BuildConfig.DEBUG) mediaControls[windowId] as? MediaPlayerActivity else null

    fun recreateMediaSurface(windowId: WindowId, requestId: String): Boolean =
        mediaControls[windowId]?.recreateSurface(requestId) ?: false

    fun resizeMediaPlayer(windowId: WindowId, width: Int, height: Int): Boolean =
        mediaControls[windowId]?.resizeWindow(width, height) ?: false

    private fun openTaggedContainer(id: WindowId, name: String, tag: String, bundle: Bundle, initialStageOffset: Vector3? = null) {
        require(tag.isNotBlank()) { "display requires an existing non-empty tag" }
        check(!workspace.state.value.switching) { "workspace switch in progress" }
        val window = registry.windows.value[id]
        val source = window?.contentSource
        if (source != null && source.hasSideControls && source != WindowContentSource.LINUX &&
            !window.onboardingOwned && !bundle.containsKey(BUNDLE_KEY_MEDIA_BENCHMARK_DECODE)) {
            nativeZoom.getOrPut(id) { WindowDisplayZoom(nativeZoomPreferences.getInt(source.name, 0)) }
        }
        windowBundles[id] = Bundle(bundle)
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            val presenter = checkNotNull(workspace.presenter) { "immersive endpoint unavailable" }
            val sizing = hostWindowSizing(id,bundle)
            when (source) {
                WindowContentSource.HOST_SETTINGS, WindowContentSource.HOST_MODEL_PLACEMENT,
                WindowContentSource.HOST_APP_CENTER -> {
                    val provider = context.applicationContext as SpatialWindowHostProvider
                    presenter.openHost(id, sizing, initialStageOffset) {
                        contentSessions.Content(id) {
                            PicoTheme {
                                Box(Modifier.fillMaxSize().workspaceManagementPanelBackground()) {
                                    if (source == WindowContentSource.HOST_SETTINGS) {
                                        provider.ImmersiveSettingsContent(id)
                                    } else if (source == WindowContentSource.HOST_APP_CENTER) {
                                        provider.ImmersiveAppCenterContent(id, ::openImmersiveAdvancedSettings,
                                            (presenter as? ImmersiveScene)?.onboarding?.appCenterLesson?.takeIf {registry.windows.value[id]?.onboardingOwned==true})
                                    } else {
                                        val placement = presenter.modelPlacement
                                        val passthrough = presenter.passthroughRegionUpdates.collectAsState().value
                                        ModelPresentationFrame(placement.state, passthrough)
                                        val lesson=(presenter as? ImmersiveScene)?.onboarding?.environmentLesson?.takeIf {registry.windows.value[id]?.onboardingOwned==true}
                                        provider.ImmersiveModelPlacementContent(id, placement.state,
                                            { placement.placePracticeCuboid(id) }, { model -> placement.placeImported(id, model) }, placement::importModel, placement::deleteImportedModel, placement::clearWorld, placement::saveWorld, placement::importWorld, placement::toggleWorldDeleteMode, placement::deleteWorld,
                                            passthrough, presenter::togglePassthroughDrawing,
                                            presenter::identifyPassthroughRegion, presenter::deletePassthroughRegion,lesson)
                                    }
                                }
                            }
                        }
                    }
                }
                WindowContentSource.HOST_GESTURE_DEBUG -> {
                    val minimum = expectedPx(440, 300, spatialDensity)
                    presenter.openHost(id, sizing.copy(minWidth = minimum.width, minHeight = minimum.height).normalized()) {
                        contentSessions.Content(id) { com.pico.spatial.ui.design.PicoTheme { HandGestureDebugPanel() } }
                    }
                }
                WindowContentSource.HOST_ONBOARDING_DEMO -> presenter.openHost(id,sizing) {
                    contentSessions.Content(id) {
                        val record=registry.windows.value[id]
                        OnboardingDemoContent(record?.title,record?.onboardingDemoKind)
                    }
                }
                WindowContentSource.HOST_FILES -> presenter.openHost(id, sizing) {contentSessions.Content(id) {HostedFileManager(id, bundle.getString(BUNDLE_KEY_FILE_DIRECTORY) ?: "~")}}
                WindowContentSource.HOST_MEDIA -> presenter.openHost(id, sizing) {contentSessions.Content(id) {
                    HostedMedia(this, id, bundle.getString(BUNDLE_KEY_MEDIA_PATH), bundle.getString(BUNDLE_KEY_MEDIA_BENCHMARK_DECODE)?.let { MediaBenchmarkDecode.valueOf(it) })
                }}
                WindowContentSource.HOST_IMAGE -> presenter.openHost(id, sizing) {contentSessions.Content(id) {HostedImage(checkNotNull(screenshotPins[id]))}}
                WindowContentSource.HOST_WIDGET_MENU -> {
                    val menu = checkNotNull(registry.windows.value[id]?.widgetMenu)
                    presenter.openHost(id, sizing, bindPlacement = { presenter.modelPlacement.bindWidgetMenu(menu, it) }) {
                        if (menu.libraryFor != null) HostedNoteLibrary(this)
                        else if (menu.kind == DeskWidgetKind.NOTEBOOK) HostedNotebookMenu(this, id)
                        else if (menu.kind == DeskWidgetKind.AUDIO_VISUALIZER) contentSessions.Content(id) { menu.ToolContent() }
                        else DeskWidgetMenu(menu) { contentSessions.Content(id) { menu.ToolContent() } }
                    }
                }
                WindowContentSource.HOST_NOTE_PAPER -> {
                    val entryId = checkNotNull(registry.windows.value[id]?.noteEntryId)
                    presenter.openHost(id, sizing) { HostedNotePaper(this, id, entryId) }
                }
                WindowContentSource.HOST_TRANSLATION -> presenter.openHost(id, sizing) {contentSessions.Content(id) {HostedTranslation(this, id)}}
                else -> error("unsupported immersive content source")
            }
            return
        }
        context.openWindowContainer(name, tag, bundle)
    }

    /** Shared Space uses one Android task per container; Stage-only SDK hide is unsuitable. */
    fun minimizeLinuxWindow(windowId: WindowId, presentationRevision: Int): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper())
        val record = registry.windows.value[windowId] ?: return false
        if (record.contentSource != WindowContentSource.LINUX || record.state != WindowState.OPEN ||
            record.recovering || record.presentationRevision != presentationRevision) return false
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) return workspace.presenter?.minimize(windowId) == true
        val activity = linuxSurfaces[windowId]?.get()?.context as? LinuxContainerActivity ?: return false
        val requested = runCatching { activity.requestSystemMinimize() }.getOrDefault(false)
        StructuredLog.event(
            if (requested) LogLevel.INFO else LogLevel.WARN, Component.WINDOW_HOST, Events.CONTAINER_MINIMIZE_REQUEST,
            windowId = windowId.raw, result = if (requested) "requested" else "rejected",
            fields = mapOf("mode" to "android-task", "generation" to record.generation.toString(),
                "presentationRevision" to presentationRevision.toString()),
        )
        // Visibility/focus and rendering follow actual lifecycle/container callbacks, never this return value.
        return requested
    }

    /** Bring a parked window into Shared once. Subsequent requests reuse its Shared tag. */
    fun restoreWindow(windowId: WindowId): Boolean {
        val space = workspace.state.value
        if (space.mode == WorkspaceMode.IMMERSIVE) return workspace.presenter?.restore(windowId) == true
        if (!space.switching && registry.windows.value[windowId]?.parkedInFull == true) {
            val family = registry.prepareParkedFamily(windowId)
            return family.isNotEmpty() && recreateSharedEndpoints(family)
        }
        return requestSharedWindow(windowId)
    }

    private fun requestSharedWindow(windowId: WindowId): Boolean {
        var record = registry.windows.value[windowId]
        if (record == null) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw, result = "error",
                fields = mapOf("detail" to "unknown window"),
            )
            return false
        }
        if (record.parkedInFull || record.state == WindowState.CLOSING) return false
        if (record.recovering && windowId in recoveryNotLaunched) {
            record = registry.beginRecovery(windowId, record.generation, explicitRetry = true) ?: return false
            return launchRecovery(record)
        }
        if (record.surfaceAttachFailed) {
            val activity = linuxSurfaces[windowId]?.get()?.context as? LinuxContainerActivity
            activity?.retrySurfaceAttach()
        }
        return try {
            val bundle = if (record.contentSource == WindowContentSource.LINUX) {
                linuxBundle(windowId, record.parentId, linuxSizing[windowId]?.effective ?: error("missing Linux sizing"),
                    record.generation)
            } else Bundle(windowBundles[windowId] ?: error("missing media window data"))
            openTaggedContainer(windowId, record.containerName, record.tag, bundle)
            recoveryNotLaunched.remove(windowId)
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw, result = "requested",
                fields = mapOf("container" to record.containerName, "tag" to record.tag,
                    "mode" to "reuse-tag", "generation" to record.generation.toString()),
            )
            true
        } catch (e: Throwable) {
            StructuredLog.event(
                LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw, result = "error",
                fields = mapOf("detail" to (e.message ?: e.javaClass.simpleName)),
            )
            false
        }
    }

    private val pendingRetirements = mutableMapOf<String, WindowRecord>()

    /** Retire a host endpoint after guest unmap or migration into its parent. */
    fun retireLinuxWindow(windowId: WindowId, revision: Int): Boolean {
        val record = registry.retirePresentation(windowId, revision) ?: return false
        val immersive = workspace.state.value.mode == WorkspaceMode.IMMERSIVE
        // Shared has no Stage removal callback. A remap keeps its layout memory, not a live slot.
        if (!immersive) workspace.desktop.remove(windowId)
        if (record.parkedInFull || windowId in retiringShared || windowId in detachedShared) {
            clearSharedRetirement(windowId)
            linuxSizing.remove(windowId)
            windowBundles.remove(windowId)
            return true
        }
        if (immersive) {
            workspace.presenter?.remove(windowId)
            linuxSizing.remove(windowId)
            return true
        }
        linuxSizing.remove(windowId)
        windowBundles.remove(windowId)
        if (recoveryNotLaunched.remove(windowId)) return true
        pendingRetirements[record.tag] = record
        try {
            SpatialContainerManager.closeWindowContainer(record.containerName, record.tag)
            pendingRetirements.remove(record.tag)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "container_presentation_retired",
                windowId = windowId.raw, fields = mapOf("revision" to revision.toString(), "tag" to record.tag))
        } catch (e: Throwable) {
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "container_presentation_retire_failed",
                windowId = windowId.raw, result = "error", errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
                fields = mapOf("revision" to revision.toString(), "detail" to (e.message ?: "")))
            throw e
        }
        return true
    }

    /** Only a destroyed guest role takes this path. A deferred request may
     * have been withdrawn before any registry entry, Surface or SDK close
     * callback existed. Display-only retirements never acknowledge a close. */
    fun finishGuestWindow(id: WindowId, acknowledgeMissing: (WindowId) -> Unit) {
        val missing = id !in registry.windows.value
        closeWindow(id)
        if (missing) acknowledgeMissing(id)
    }

    /** Closes the window for [windowId]. Actual registry removal is activity-driven (onDestroy). */
    fun closeWindow(windowId: WindowId) {
        // A real guest close also retries any prior SDK retirement failure for its exact tags.
        pendingRetirements.values.filter { it.windowId == windowId }.toList().forEach { retired ->
            SpatialContainerManager.closeWindowContainer(retired.containerName, retired.tag)
            pendingRetirements.remove(retired.tag)
        }
        val record = registry.windows.value[windowId]
        if (record == null) {
            // Unmap or reparent already retired the endpoint. End the session
            // without acknowledging a second container close to the compositor.
            forgetWindow(windowId)
            return
        }
        registry.onCloseRequested(windowId)
        if (record.parkedInFull || windowId in detachedShared) {
            registry.onContainerClosed(windowId)
            return
        }
        if (windowId in retiringShared) return
        if (workspace.state.value.mode == WorkspaceMode.IMMERSIVE) {
            val presenter = workspace.presenter
            if (presenter != null) presenter.closePresentation(windowId) { registry.onContainerClosed(windowId) }
            else registry.onContainerClosed(windowId)
            return
        }
        if (recoveryNotLaunched.remove(windowId)) {
            registry.onContainerClosed(windowId)
            return
        }
        StructuredLog.span(
            Component.WINDOW_HOST,
            Events.CONTAINER_CLOSE_REQUEST,
            windowId = windowId.raw,
            errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
        ) {
            try {
                SpatialContainerManager.closeWindowContainer(record.containerName, record.tag)
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_CLOSED,
                    windowId = windowId.raw, result = "ok",
                    fields = mapOf("container" to record.containerName),
                )
            } catch (e: Throwable) {
                registry.onCloseFailed(windowId, record.state)
                StructuredLog.event(
                    LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_CLOSE_REQUEST,
                    windowId = windowId.raw, result = "error", errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
                    fields = mapOf("detail" to (e.message ?: "")),
                )
                throw e
            }
        }
    }

    /**
     * Validates both specs against the runtime Spatial density and logs the
     * computed pixel sizes. Density != 2.0 is recorded, not fatal (assertion
     * happens in the device smoke step).
     */
    fun validateSpecs(density: Float) {
        spatialDensity = density
        for (spec in listOf(
            WindowContainerSpecs.LAUNCHER,
            WindowContainerSpecs.LINUX_WINDOW,
            WindowContainerSpecs.MEDIA_PLAYER,
            WindowContainerSpecs.FILE_MANAGER,
            WindowContainerSpecs.SCREENSHOT_PIN,
            WindowContainerSpecs.TRANSLATION,
        )) {
            val px = expectedPx(spec.widthDp, spec.heightDp, density)
            val edgeDp = if (spec == WindowContainerSpecs.LAUNCHER) {
                0
            } else {
                childWindowFrameConfig.transparentEdgeDp
            }
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.WINDOW_SPEC_VALIDATED,
                fields = mapOf(
                    "container" to spec.containerName,
                    "dp" to "${spec.widthDp}x${spec.heightDp}",
                    "density" to density.toString(),
                    "expectedPx" to "${px.width}x${px.height}",
                    "materialBackground" to spec.materialBackground.toString(),
                    "transparentEdgeDp" to edgeDp.toString(),
                ),
            )
        }
    }
}
