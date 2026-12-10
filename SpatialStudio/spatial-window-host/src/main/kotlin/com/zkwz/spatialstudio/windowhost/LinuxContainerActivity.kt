@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt


private fun windowHost(activity: ComponentActivity): SpatialWindowHost =
    (activity.applicationContext as? SpatialWindowHostProvider)?.windowHost
        ?: throw IllegalStateException("SpatialWindowHostProvider not implemented by application")

private fun surfaceSink(activity: ComponentActivity): LinuxSurfaceSink? =
    (activity.applicationContext as? SpatialWindowHostProvider)?.surfaceSink

/**
 * Linux content SurfaceView and input endpoint, hosted by the Spatial UI delegate
 * so the full-keyboard entry can live in a window-owned external Augment.
 * Surface pixels and input still use the same [LinuxSurfaceSink].
 */
class LinuxContainerActivity : ComponentActivity() {

    private var windowId: WindowId? = null
    private var windowGeneration = 0
    private var windowPresentationRevision = 0
    private var containerStateObserver: Any? = null
    private var observable: com.pico.spatial.core.container.SpatialContainerStateObservable? = null
    private var spatialFocused: Boolean? = null
    private var lastReportedSpatialState: SpatialFocusState? = null
    private var imeView: LinuxImeView? = null
    private val spatialDelegate by spatialActivityDelegate()
    internal val screenshotSave = ScreenshotSave(this)
    private lateinit var contentRoot: android.widget.FrameLayout
    private var cursorKeyboardShortcut: FullKeyboardShortcut? = null
    private var sidebarKeyboardShortcut: FullKeyboardShortcut? = null
    internal val fullKeyboardShortcut: FullKeyboardShortcut?
        get() = cursorKeyboardShortcut ?: sidebarKeyboardShortcut
    private var keyboardMode by mutableStateOf(LinuxKeyboardMode.HIDDEN)
    private var systemKeyboardExpanded by mutableStateOf(false)
    private val sharedKeyboard get()=windowHost(this).sharedKeyboard
    private var builtinTarget: SharedKeyboardTarget?=null
    internal val keyboardExpanded get()=if(keyboardMode==LinuxKeyboardMode.BUILTIN)sharedKeyboard.expanded else systemKeyboardExpanded
    private val inputFocused get()=windowInputFocused || sharedKeyboard.serves(builtinTarget)
    private var windowInputFocused by mutableStateOf(false)
    private var physicalTypingEpoch by mutableStateOf<Long?>(null)
    internal var chineseCandidateRoot: android.view.View? = null
        private set
    internal var firstChineseCandidateBounds: android.graphics.RectF? = null
        private set
    private var pendingKeyboardOpen = false
    private var keyboardOpenDeadline = 0L
    private val imeSettingsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var surfaceView: SurfaceView
    private val surfaceLocation = IntArray(2)
    private val backInputCoordinator get() = windowHost(this).backInputCoordinator
    private var screenshot: WindowScreenshot? by mutableStateOf(null)
    internal fun screenshotControllerForDebug(): WindowScreenshot? = if (BuildConfig.DEBUG) screenshot else null
    private var guestDragEndpoint: LinuxGuestDrag? = null
    private val pressedKeys = linkedSetOf<Int>()
    private val pcPressedKeys = linkedSetOf<Int>()
    private val pressedPointerButtons = linkedSetOf<Int>()
    private var touchLeftPressed = false
    internal var dragScrollEnabled by mutableStateOf(false)
        private set
    private val dragScroll = DragScrollGesture()
    private val spatialContacts = linkedMapOf<DragScrollGesture.Channel, DragScrollGesture.Stream>()
    private val touchpadScroll = TouchpadScrollTracker()
    private var touchpadScrollPercent = TouchpadScrollSpeed.DEFAULT
    private var picoWindowSizing: PicoWindowSizing? = null
    private var lastSurfacePixels by mutableStateOf(IntSize.Zero)
    private val lastSurfaceWidth get() = lastSurfacePixels.width
    private val lastSurfaceHeight get() = lastSurfacePixels.height
    private var lastRenderPixels by mutableStateOf(IntSize.Zero)
    private var restoredFixedSize: IntSize? = null
    private var nativeFrameSize by mutableStateOf(IntSize.Zero)
    private var zoomResizeJob: Job? = null
    private var zoomResizeRender: IntSize? = null
    private var committedSurfaceViewport by mutableStateOf<IntRect?>(null)
    private var sharedSurfaceProjection: SharedLinuxSurfaceProjection? = null
    private var frameEdgePx = 0
    private lateinit var platformBackCallback: OnBackPressedCallback

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bundle = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)
        val windowIdRaw = bundle?.getString(BUNDLE_KEY_WINDOW_ID)
        if (windowIdRaw == null) {
            StructuredLog.event(
                LogLevel.ERROR, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                result = "error", errorCode = ErrorCode.SURFACE_INVALID,
                fields = mapOf("detail" to "missing window_id in container bundle"),
            )
            finish()
            return
        }
        val id = WindowId(windowIdRaw)
        windowGeneration = bundle?.getInt(BUNDLE_KEY_WINDOW_GENERATION, 0) ?: 0
        windowPresentationRevision = bundle?.getInt(BUNDLE_KEY_WINDOW_PRESENTATION_REVISION, 0) ?: 0
        if (!windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
            finish()
            return
        }
        val transparentEdgePx = bundle?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, 0)
            ?.coerceAtLeast(0) ?: 0
        frameEdgePx = transparentEdgePx
        val contentCornerRadiusPx = bundle?.getInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, 0)
            ?.coerceAtLeast(0) ?: 0
        windowId = id
        platformBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                dispatchPlatformBack()
            }
        }
        // PICO OS 6 sends the focused Activity a KEYCODE_BACK and subsequently
        // invokes Android's platform Back path for the same physical B press.
        // Consuming only dispatchKeyEvent therefore cannot keep a guest-owned
        // WindowContainer alive. Own both paths and correlate the duplicate.
        onBackPressedDispatcher.addCallback(this, platformBackCallback)
        windowHost(this).registry.onContainerOpened(id, windowGeneration)
        bindWindowLabel(windowHost(this).registry, id)
        picoWindowSizing = PicoWindowSizing(
            this,
            id,
            windowHost(this).currentLinuxWindowSizing(id, windowGeneration, windowPresentationRevision)
                ?: LinuxWindowSizingState(bundleWindowSizing(bundle)),
            transparentEdgePx,
        ) {
            windowHost(this).fixedLinuxRenderSize(id)?.let { pixels ->
                LinuxWindowSizing(pixels.width,pixels.height).normalized()
            }
        }
        restoredFixedSize = windowHost(this).fixedLinuxRenderSize(id)
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                    windowId = id.raw, fields = mapOf("state" to event.name),
                )
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        if (imeView?.directHardwareInput != true || hasWindowFocus() || sharedKeyboard.serves(builtinTarget)) {
                            sink()?.onFocus(id, true)
                        }
                        recomputeVisibility(id)
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        releasePressedInput(id)
                        if(sharedKeyboard.serves(builtinTarget))recomputeVisibility(id)
                        else {sink()?.onFocus(id,false);sink()?.onVisibility(id,0);imeView?.hideIme()}
                    }
                    else -> Unit
                }
            },
        )

        // PICO container state (Phase 5 frame budget): focus/stage/sighted
        // drive the visible/hidden tiers (both visible tiers use 16 ms).
        // These are viewport/focus states, not eye-tracking measurements.
        // (R8-processed AAR: no Kotlin metadata, so the extension is called
        // as a Java static on the ContextExtKt facade.)
        try {
            // ContextExtKt's Kotlin metadata is stripped by R8 (unresolvable
            // from source); the static factory is invoked reflectively.
            val obsClass = Class.forName("com.pico.spatial.core.container.ContextExtKt")
            val factory = obsClass.getMethod(
                "getSpatialContainerStateObservable",
                android.app.Activity::class.java,
            )
            val obs = factory.invoke(null, this)
                as com.pico.spatial.core.container.SpatialContainerStateObservable
            val observer = object : com.pico.spatial.core.container.SpatialContainerStateObserver {
                override fun onStateChanged(
                    owner: com.pico.spatial.core.container.SpatialContainerStateOwner,
                    event: com.pico.spatial.core.container.SpatialContainerStateEvent,
                ) {
                    recomputeVisibility(id)
                }
            }
            obs.addObserver(observer)
            observable = obs
            containerStateObserver = observer
            recomputeVisibility(id)
        } catch (e: Throwable) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                windowId = id.raw,
                fields = mapOf("detail" to "container state observation unavailable: ${e.message}"),
            )
        }

        surfaceView = SurfaceView(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            // The native renderer publishes RGBA. Keep the Android layer
            // translucent so unavoidable PICO-floor padding is not flattened
            // to black before the spatial compositor receives it.
            holder.setFormat(PixelFormat.TRANSLUCENT)
            val state = windowHost(this@LinuxContainerActivity).currentLinuxWindowSizing(id, windowGeneration, windowPresentationRevision)
            val preserved = restoredFixedSize ?: state?.takeIf { it.zoomActive }?.let {
                it.renderSurfaceSize ?: IntSize(it.effective.width, it.effective.height)
            }
            // The Android buffer always follows the real output View. Only the Guest budget is held.
            if (restoredFixedSize == null && preserved != null)
                awaitSharedZoomFrame(preserved)
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    if (!windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
                    windowHost(this@LinuxContainerActivity).onLinuxSurfacePreparing(id, windowGeneration, windowPresentationRevision)
                    val frame = holder.surfaceFrame
                    val width = frame.width().coerceAtLeast(1)
                    val height = frame.height().coerceAtLeast(1)
                    lastSurfacePixels = IntSize(width,height)
                    val render = renderBudget(lastSurfacePixels)
                    lastRenderPixels = render
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_CREATED,
                        windowId = id.raw,
                        fields = mapOf("width" to width.toString(), "height" to height.toString(),
                            "render_width" to render.width.toString(), "render_height" to render.height.toString()),
                    )
                    windowHost(this@LinuxContainerActivity).onLinuxSurfaceReady(id, windowGeneration, windowPresentationRevision, render.width, render.height)
                    holder.surface?.let {
                        surfaceSink(this@LinuxContainerActivity)?.onSurfaceReady(
                            id,
                            it,
                            width,
                            height,
                            contentCornerRadiusPx,
                            render.width,
                            render.height,
                        )
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    if (!windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
                    publishOutputSize(IntSize(width, height))
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    cancelDragScroll()
                    committedSurfaceViewport = null
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_DESTROYED,
                        windowId = id.raw,
                    )
                    if (windowHost(this@LinuxContainerActivity).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
                        windowHost(this@LinuxContainerActivity).onLinuxSurfacePreparing(id, windowGeneration, windowPresentationRevision)
                        surfaceSink(this@LinuxContainerActivity)?.onSurfaceGone(id)
                    }
                }
            })
        }
        windowHost(this).registerLinuxSurface(id, surfaceView)
        val ime = LinuxImeView(this, object : LinuxImeSink {
            override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {
                surfaceSink(this@LinuxContainerActivity)?.imePreedit(text, cursorBegin, cursorEnd)
            }
            override fun imeCommit(text: String) {
                surfaceSink(this@LinuxContainerActivity)?.imeCommit(text)
            }
            override fun imeCommitFinal(text: String) {
                surfaceSink(this@LinuxContainerActivity)?.imeCommitDirect(text)
            }
            override fun imeDelete(before: Int, after: Int) {
                surfaceSink(this@LinuxContainerActivity)?.imeDelete(before, after)
            }
            override fun imeKey(scanCode: Int, pressed: Boolean): Boolean {
                if (pressed && (!hasWindowFocus() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) return false
                val current = sink() ?: return false
                val target = windowId ?: return false
                val wasDown = scanCode in pressedKeys || scanCode in pcPressedKeys
                if (pressed) pcPressedKeys.add(scanCode) else pcPressedKeys.remove(scanCode)
                val isDown = scanCode in pressedKeys || scanCode in pcPressedKeys
                if (wasDown != isDown) current.onKey(target, scanCode, isDown, android.os.SystemClock.uptimeMillis())
                return true
            }
        }, id.raw)
        imeView = ime
        // Do not offer the keyboard before the durable preference has loaded.
        ime.setSoftKeyboardOnClick(false)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        sink()?.attachIme(id, ime)
        val provider = applicationContext as SpatialWindowHostProvider
        imeSettingsScope.launch {
            provider.windowDragScroll.collect { updateDragScrollMode(it) }
        }
        imeSettingsScope.launch {
            provider.linuxTouchpadScrollPercent.collect { touchpadScrollPercent = it }
        }
        imeSettingsScope.launch { provider.linuxInputMethod.collect { ime.setInputMethodMode(it) } }
        imeSettingsScope.launch {
            kotlinx.coroutines.flow.combine(provider.linuxKeyboardMode,windowHost(this@LinuxContainerActivity).sharedKeyboardInputOverride) {mode,override ->
                mode to override
            }.collect { (mode,override) ->
                val transport=override.transport(mode)
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                    if(transport==LinuxKeyboardMode.STANDARD)android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
                    else android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                pendingKeyboardOpen=false
                if(mode!=LinuxKeyboardMode.FULL)systemKeyboardExpanded=false
                val keepPhysical=keyboardMode==mode && physicalTypingEpoch==ime.editorEpoch
                keyboardMode=mode
                ime.setKeyboardMode(transport)
                if(keepPhysical)physicalTypingEpoch=ime.editorEpoch
            }
        }
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        val match = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            setMargins(transparentEdgePx, transparentEdgePx, transparentEdgePx, transparentEdgePx)
        }
        root.addView(surfaceView, match)
        root.addView(ime, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            setMargins(transparentEdgePx, transparentEdgePx, transparentEdgePx, transparentEdgePx)
        })
        val loading = LinuxLoadingView(this, contentCornerRadiusPx)
        root.addView(loading, android.widget.FrameLayout.LayoutParams(match))
        ime.onKeyboardVisibilityChanged = { visible ->
            if(keyboardMode==LinuxKeyboardMode.FULL)systemKeyboardExpanded=visible
        }
        ime.onKeyBeforeIme = { event ->
            if (ime.directHardwareInput && hasWindowFocus() && event.isPhysicalKeyboardKey()) {
                provider.chineseInput?.observeHardwareKey(event.action, id)
                dispatchKeyEvent(event)
            } else {
                observePhysicalKeyboardInput(event)
                false
            }
        }
        ime.retainEditorWindowFocus={sharedKeyboard.serves(builtinTarget)}
        builtinTarget=SharedKeyboardTarget(id,
            available={!isFinishing && !isDestroyed && sink()!=null && imeView?.directHardwareInput==true},
            key={dispatchKeyEvent(it)},literal={sink()?.imeCommit(it)},
            acquire={sink()?.onFocus(id,true)},release={replacement ->if(replacement!=id)sink()?.onFocus(id,false)},
            literalAvailable={imeView?.inputActive==true})

        imeSettingsScope.launch {
            windowHost(this@LinuxContainerActivity).registry.windows.distinctUntilChangedBy { it[id] }.collect { windows ->
                val record = windows[id] ?: return@collect
                if (record.generation != windowGeneration || record.presentationRevision != windowPresentationRevision) return@collect
                val next = if (record.contentReady) android.view.View.GONE else android.view.View.VISIBLE
                if (loading.visibility != next) {
                    loading.visibility = next
                    StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "window_loading", windowId = id.raw,
                        fields = mapOf("visible" to (next == android.view.View.VISIBLE).toString(),
                            "generation" to windowGeneration.toString(), "revision" to windowPresentationRevision.toString()))
                }
            }
        }
        contentRoot = root
        spatialDelegate.setSpatialContent()
        screenshot = WindowScreenshot(this, id, root,
            contentBounds = { sharedSurfaceProjection?.content?.let { android.graphics.Rect(it.left,it.top,it.right,it.bottom) }
                ?: android.graphics.Rect(surfaceView.left, surfaceView.top, surfaceView.right, surfaceView.bottom) },
            cornerRadiusPx = contentCornerRadiusPx,
            linuxSurface = surfaceView,
            beforeCapture = { releasePressedInput(id) },
            backInputCoordinator = backInputCoordinator,
            saveDialog = screenshotSave,
            copyToGuest = { sink()?.clipboardSetImage(it) },
            surfaceCrop = { if (sharedSurfaceProjection != null)
                committedSurfaceViewport?.intersect(IntRect(0,0,lastSurfacePixels.width,lastSurfacePixels.height))
                    ?.takeUnless { it.isEmpty }?.let { android.graphics.Rect(it.left,it.top,it.right,it.bottom) } else null })
        guestDragEndpoint = LinuxGuestDrag(id, root, surfaceView, {
            (lastSurfaceWidth.takeIf { it > 0 } ?: surfaceView.width) to
                (lastSurfaceHeight.takeIf { it > 0 } ?: surfaceView.height)
        }, ::sink).also { windowHost(this).registerLinuxDragEndpoint(id, it) }
    }

    internal fun onCommittedSurfaceViewport(viewport: IntRect) {
        committedSurfaceViewport = viewport
    }

    private fun renderBudget(output: IntSize): IntSize {
        val id = windowId ?: return output
        val host = windowHost(this)
        host.fixedLinuxRenderSize(id)?.let { return it }
        zoomResizeRender?.let { return it }
        val state = host.currentLinuxWindowSizing(id, windowGeneration, windowPresentationRevision) ?: return output
        if (!state.zoomActive || state.zoomPercent == 0) return output
        val desired = state.renderPixels(output)
        val bounds = state.effective
        return IntSize(desired.width.coerceIn(bounds.minWidth, bounds.maxWidth),
            desired.height.coerceIn(bounds.minHeight, bounds.maxHeight))
    }

    /** Actual output, not Guest pixels, is the input and screenshot Surface coordinate space. */
    private val outputScale: Double get() =
        if (lastRenderPixels == IntSize.Zero || lastSurfacePixels == IntSize.Zero) 1.0 else
            minOf(lastSurfacePixels.width.toDouble() / lastRenderPixels.width, lastSurfacePixels.height.toDouble() / lastRenderPixels.height)

    internal fun renderSizeForOutput(size: IntSize): IntSize =
        IntSize((size.width / outputScale).roundToInt(), (size.height / outputScale).roundToInt())

    private fun publishOutputSize(output: IntSize) {
        val id = windowId ?: return
        val render = renderBudget(output)
        val changed = output != lastSurfacePixels || render != lastRenderPixels
        if (changed) {
            cancelDragScroll()
            lastSurfacePixels = output
            lastRenderPixels = render
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SURFACE_CHANGED, windowId = id.raw,
                fields = mapOf("width" to output.width.toString(), "height" to output.height.toString(),
                    "render_width" to render.width.toString(), "render_height" to render.height.toString()))
        }
        picoWindowSizing?.onSurfaceSize(render.width, render.height)
        windowHost(this).onLinuxSurfaceReady(id, windowGeneration, windowPresentationRevision, render.width, render.height)
        if (changed) sink()?.onSurfaceSizeChanged(id, output.width, output.height, render.width, render.height)
    }

    /** A magnifier action holds only the Guest budget, not the native Android buffer. */
    internal fun applySharedDisplayZoom(restoreNaturalSize: Boolean) {
        val id = windowId ?: return
        val state = windowHost(this).currentLinuxWindowSizing(id, windowGeneration, windowPresentationRevision) ?: return
        // The first real Guest frame can arrive while Android still presents the provisional
        // loading Surface. On reopen, the natural resize request already owns the new budget.
        val pixels = if (restoreNaturalSize) {
            val natural = state.effective.withTransparentEdge(frameEdgePx).content
            IntSize(natural.width, natural.height)
        } else lastRenderPixels.takeUnless { it == IntSize.Zero } ?: return
        awaitSharedZoomFrame(pixels)
        picoWindowSizing?.requestResize(state.effective.width, state.effective.height, false)
    }

    private fun awaitSharedZoomFrame(render: IntSize) {
        zoomResizeJob?.cancel()
        val frame = picoWindowSizing?.displayFrameSize ?: return
        val target = IntSize(frame.width - frameEdgePx * 2, frame.height - frameEdgePx * 2)
        zoomResizeRender = render
        zoomResizeJob = imeSettingsScope.launch {
            // Keep the old Guest target through actual Surface callbacks, including intermediate sizes.
            withTimeoutOrNull(1_000) {
                snapshotFlow { lastSurfacePixels }.first {
                    kotlin.math.abs(it.width - target.width) <= 1 && kotlin.math.abs(it.height - target.height) <= 1
                }
            }
            zoomResizeRender = null
        }
    }

    @Composable
    private fun LinuxSurfaceContent() {
        val id = windowId ?: return
        val host = windowHost(this)
        val revision by host.workspace.metadata.revisions.collectAsState()
        val policy = remember(id,revision) { host.windowResizePolicy(id) }
        val pixels = if (policy.resolution is WindowRenderResolution.Fixed) host.fixedLinuxRenderSize(id) else null
        val projection = if (pixels == null) null else {
            val state = host.currentLinuxWindowSizing(id,windowGeneration,windowPresentationRevision)
            val temporary = state?.temporaryRenderSize != null
            val zoomPercent = state?.zoomPercent ?: 0
            val visualPolicy = policy.copy(aspect=pixels)
            val reference = remember(id,pixels,temporary,zoomPercent) {
                val seed = if(!temporary && pixels==restoredFixedSize)state?.committedDisplaySize?:pixels else pixels
                visualPolicy.sharedReference(if (temporary) seed else state?.displayPixels(seed) ?: seed,frameEdgePx)
            }
            androidx.compose.runtime.SideEffect { if (!temporary) restoredFixedSize = pixels }
            val locked = SharedWindowResize(this,id,visualPolicy.sharedFrame(reference,frameEdgePx)) { nativeFrameSize }
            val available = visualPolicy.sharedContentRect(nativeFrameSize,reference,frameEdgePx)
            val guestViewport = committedSurfaceViewport?.let {
                IntRect((it.left / outputScale).roundToInt(), (it.top / outputScale).roundToInt(),
                    (it.right / outputScale).roundToInt(), (it.bottom / outputScale).roundToInt())
            }
            val projected = if (available.isEmpty) null else projectSharedLinuxSurface(pixels, guestViewport, available)
            // Guest-owned resolution can change without changing the actual Android output.
            LaunchedEffect(id,pixels) {
                if (lastSurfacePixels != IntSize.Zero &&
                    host.ownsLinuxEndpoint(id,windowGeneration,windowPresentationRevision))
                    publishOutputSize(lastSurfacePixels)
            }
            val content = projected?.content
            LaunchedEffect(id,locked,content) {
                if(locked && content!=null &&
                    host.ownsLinuxEndpoint(id,windowGeneration,windowPresentationRevision))
                    host.rememberLinuxDisplaySize(id,state?.renderPixels(IntSize(content.width,content.height))
                        ?: IntSize(content.width,content.height))
            }
            projected
        }
        val bodyModifier = Modifier.fillMaxSize().handProtectedContent()
        val measured = bodyModifier.onSizeChanged { nativeFrameSize = it }
        AndroidView(factory = { contentRoot }, modifier = measured, update = { root ->
            if (projection != null && projection != sharedSurfaceProjection) {
                sharedSurfaceProjection = projection
                for(index in 0 until root.childCount) {
                    val child = root.getChildAt(index)
                    // Existing pointer and cursor conversions use the View bounds and the full buffer.
                    val rect = if (child === surfaceView || child === imeView) projection.backing else projection.content
                    child.layoutParams=android.widget.FrameLayout.LayoutParams(
                        rect.width,rect.height,android.view.Gravity.TOP or android.view.Gravity.LEFT).apply {
                        leftMargin=rect.left
                        topMargin=rect.top
                    }
                }
            }
        })
    }

    @Composable
    internal fun LinuxContent() {
        var handLocked by androidx.compose.runtime.remember { mutableStateOf(false) }
        androidx.compose.runtime.CompositionLocalProvider(LocalWindowHandLocked provides handLocked) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            LinuxSurfaceContent()
            screenshot?.ControlsPanel()
            screenshotSave.notice.Content()
            ScreenshotSavePanel(screenshotSave, owner=windowId)
            val protection by (applicationContext as SpatialWindowHostProvider).windowHandProtection.collectAsState<Boolean, Boolean?>(null)

            val editor=imeView
            val cursor=editor?.candidateCursor
            val editorEpoch=editor?.editorEpoch
            val cursorKeyboard=keyboardMode.ownsShortcut && inputFocused && cursor!=null &&
                !keyboardExpanded && !(keyboardMode!=LinuxKeyboardMode.BUILTIN && sharedKeyboard.window.requested) && physicalTypingEpoch!=editorEpoch
            WindowSideControls(protection,beforeOpenBuiltinKeyboard=::hideSystemKeyboard,
                onKeyboardAttach = {sidebarKeyboardShortcut=it as FullKeyboardShortcut},
                onKeyboardDetach = {if(sidebarKeyboardShortcut===it)sidebarKeyboardShortcut=null},
                windowKey = windowId?.raw.orEmpty(), onLockedChanged = { handLocked = it },
                translationState = screenshot?.translationState,
                onOpenTranslation = screenshot?.let { it::openTranslation },
                zoomPercent = windowId?.let { windowHost(this@LinuxContainerActivity).windowZoomPercent(it) },
                onZoom = { percent -> windowId?.let { windowHost(this@LinuxContainerActivity).selectWindowZoom(it, percent) } })
            androidx.compose.runtime.SideEffect {
                if(windowInputFocused && cursor!=null)
                    builtinTarget?.takeIf {it.available()}?.let(sharedKeyboard::select)
            }
            if (inputFocused && cursor != null) {
                val input = (applicationContext as SpatialWindowHostProvider).chineseInput
                val panel = input?.panel?.collectAsState()?.value?.takeIf { it.windowId == windowId?.raw }
                val keyboard = if(cursorKeyboard)CursorKeyboardControl(
                    {if(imeView===editor && editor?.editorEpoch==editorEpoch && inputFocused && keyboardMode.ownsShortcut) {
                        openFullKeyboard()
                    }},{cursorKeyboardShortcut=it as FullKeyboardShortcut},
                    {if(cursorKeyboardShortcut===it)cursorKeyboardShortcut=null},editorEpoch?:0L)else null
                if (rememberCandidateSurface(panel,keyboard)) {
                    val scale = input?.scalePercent?.collectAsState()?.value ?: InputMethodSettings.DEFAULT_SCALE
                    ChineseCandidatePopup(panel ?: remember { ChineseCandidatePanel() }, cursor, input, scale,
                        attach = { chineseCandidateRoot = it },
                        detach = { if (chineseCandidateRoot === it) { chineseCandidateRoot = null; firstChineseCandidateBounds = null } },
                        firstCandidateBounds = { firstChineseCandidateBounds = it },
                        keyboard = keyboard)
                }
            }
        }
        }
    }

    internal fun requestSystemMinimize(): Boolean {
        val id = windowId ?: return false
        if (isFinishing || isDestroyed || !isTaskRoot ||
            !windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return false
        return moveTaskToBack(false)
    }

    private fun hideSystemKeyboard() {
        pendingKeyboardOpen=false;keyboardOpenDeadline=0L
        imeView?.releasePcKeys();imeView?.hideIme()
    }

    private fun openFullKeyboard() {
        if (!keyboardMode.ownsShortcut || isFinishing || isDestroyed || (keyboardMode==LinuxKeyboardMode.FULL && sharedKeyboard.window.requested)) return
        if (inputFocused) {
            if(keyboardMode==LinuxKeyboardMode.BUILTIN) {
                builtinTarget?.takeIf {it.available()}?.let(sharedKeyboard::select)
                sharedKeyboard.open()
            } else imeView?.openKeyboard()
        } else {
            // The clicked window owns the keyboard. Wait for real focus, never send to a stale seat.
            pendingKeyboardOpen = true
            keyboardOpenDeadline = android.os.SystemClock.uptimeMillis() + 5_000
            val id = windowId
            if (id == null || !windowHost(this).restoreWindow(id)) pendingKeyboardOpen = false
        }
    }

    /**
     * Frame-budget tier from the PICO container state:
     * 2 = focused + onstage (Focused), 1 = sighted (Visible), 0 = hidden.
     * Sighted stays Visible; the compositor also paces Visible at 16 ms.
     */
    private fun recomputeVisibility(id: WindowId) {
        if (!windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) return
        val state = try {
            val s = observable?.currentState
            if (s == null) null else SpatialFocusState(
                focused = s.isFocused,
                onstage = s.isOnstage,
                sighted = s.isSighted,
                visibility = when {
                    s.isFocused && s.isOnstage -> 2
                    s.isSighted -> 1
                    else -> 0
                },
            )
        } catch (e: Throwable) {
            null
        }
        if (state != lastReportedSpatialState) {
            lastReportedSpatialState = state
            StructuredLog.event(
                LogLevel.DEBUG, Component.WINDOW_HOST, Events.WINDOW_VISIBILITY,
                windowId = id.raw,
                fields = mapOf(
                    "source" to "pico_container_state",
                    "focused" to (state?.focused?.toString() ?: "unknown"),
                    "onstage" to (state?.onstage?.toString() ?: "unknown"),
                    "sighted" to (state?.sighted?.toString() ?: "unknown"),
                    "tier" to (state?.visibility ?: 1).toString(),
                    "androidFocused" to hasWindowFocus().toString(),
                    "lifecycle" to lifecycle.currentState.name,
                    "uptimeMs" to android.os.SystemClock.uptimeMillis().toString(),
                ),
            )
        }
        val focused = state?.focused
        if (focused != null && focused != spatialFocused) {
            spatialFocused = focused
            // Direct keyboard ownership follows Android window focus. The PICO state can arrive
            // earlier or later and still controls visibility and frame pacing.
            val direct = imeView?.directHardwareInput == true
            if (!focused) {
                screenshot?.focusLost()
                if (!direct) releasePressedInput(id)
            }
            if (!direct) sink()?.onFocus(id, focused || sharedKeyboard.serves(builtinTarget))
        }
        sink()?.onVisibility(id, state?.visibility ?: 1)
    }

    /** Android 16: the source or its leased input-device window must hold focus. Origin token skips loops. */
    private fun offerAndroidClipboard() {
        if (!hasWindowFocus() && !sharedKeyboard.hasInputWindowFocus(builtinTarget)) return
        runCatching {
            val clip = getSystemService(android.content.ClipboardManager::class.java) ?: return
            val data = clip.primaryClip ?: return
            val text = ClipboardBridge.textForGuest(data) ?: return
            sink()?.clipboardSet(text, data.description.timestamp)
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                fields = mapOf(
                    "clipboard" to "set",
                    "mime" to "text/plain",
                    "bytes" to text.toByteArray(Charsets.UTF_8).size.toString(),
                ),
            )
        }.onFailure {
            StructuredLog.event(
                LogLevel.WARN,
                Component.WINDOW_HOST,
                Events.ACTIVITY_LIFECYCLE,
                result = "error",
                errorCode = ErrorCode.CLIPBOARD_DENIED,
                fields = mapOf("clipboard" to "read_denied", "type" to it.javaClass.simpleName),
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowInputFocused=hasFocus
        if(hasFocus) {
            windowId?.let(sharedKeyboard::focusWindow)
            // Application key focus exists before (and without) an IME text editor.
            builtinTarget?.let(sharedKeyboard::select)
        }

        if (!hasFocus) screenshot?.focusLost()
        val id = windowId ?: return
        StructuredLog.event(
            LogLevel.DEBUG, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
            windowId = id.raw,
            fields = mapOf(
                "source" to "android_window_focus",
                "focused" to hasFocus.toString(),
                "uptimeMs" to android.os.SystemClock.uptimeMillis().toString(),
            ),
        )
        if (hasFocus) {
            picoWindowSizing?.onContainerInteractive()
            sink()?.onFocus(id, true)
            if (pendingKeyboardOpen) {
                pendingKeyboardOpen = false
                if (android.os.SystemClock.uptimeMillis() <= keyboardOpenDeadline) openFullKeyboard()
                else imeView?.offerImeIfActive()
            } else imeView?.offerImeIfActive()
        } else {
            releasePressedInput(id)
            sink()?.onFocus(id, sharedKeyboard.serves(builtinTarget))
        }
    }

    private fun sink(): LinuxSurfaceSink? = windowId
        ?.takeIf { windowHost(this).ownsLinuxEndpoint(it, windowGeneration, windowPresentationRevision) }
        ?.let { surfaceSink(this) }

    private fun bufferXY(ev: MotionEvent, historyIndex: Int = -1): Pair<Float, Float> {
        val eventX = if (historyIndex >= 0) ev.getHistoricalX(historyIndex) else ev.x
        val eventY = if (historyIndex >= 0) ev.getHistoricalY(historyIndex) else ev.y
        if (::surfaceView.isInitialized) {
            surfaceView.getLocationInWindow(surfaceLocation)
            val w = surfaceView.width
            val h = surfaceView.height
            return toBufferCoords(
                eventX - surfaceLocation[0],
                eventY - surfaceLocation[1],
                w,
                h,
                lastSurfaceWidth.takeIf { it > 0 } ?: w,
                lastSurfaceHeight.takeIf { it > 0 } ?: h,
            )
        }
        return toBufferCoords(
            eventX,
            eventY,
            1,
            1,
            lastSurfaceWidth.coerceAtLeast(1),
            lastSurfaceHeight.coerceAtLeast(1),
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (screenshot?.motion(ev) == true) return true
        val id = windowId ?: return super.dispatchTouchEvent(ev)
        val sink = sink() ?: return super.dispatchTouchEvent(ev)
        val t = ev.eventTime
        val position = bufferXY(ev)
        val (x, y) = position
        // Swan forwards a two-finger scroll as SOURCE_MOUSE + TOOL_TYPE_FINGER
        // through dispatchTouchEvent, including DOWN before any axis value.
        // Classification identifies the stream even when pointerCount is one.
        val scrollAnchor = touchpadScroll.update(
            ev.deviceId, ev.downTime,
            starts = ev.actionMasked == MotionEvent.ACTION_DOWN,
            ends = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL,
            scrollEvidence = ev.classification == MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE ||
                (-1 until ev.historySize).any { pointerAxis(ev, it) != null },
            position = position,
        )
        if (scrollAnchor != null) {
            if (touchLeftPressed && ev.buttonState and MotionEvent.BUTTON_PRIMARY == 0) {
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                touchLeftPressed = false
                sink.onPointerFrame(id, t)
            }
            if (ev.actionMasked != MotionEvent.ACTION_CANCEL) forwardAxis(sink, id, ev, scrollAnchor)
            return true
        }
        // Android may mirror touchpad finger contact through the touch path
        // while delivering its real motion/buttons/scroll through generic
        // motion. Treating that contact as BTN_LEFT turns every two-finger
        // scroll into a drag-selection. Physical touchpad clicks still arrive
        // as ACTION_BUTTON_* below.
        if (ev.isFromSource(android.view.InputDevice.SOURCE_TOUCHPAD)) return true
        // Mouse secondary contact is mirrored here as DOWN/UP as well as generic BUTTON_*.
        // Keep it on the generic path rather than turning a context click into a primary drag.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE) &&
            ev.buttonState != 0 && ev.buttonState and MotionEvent.BUTTON_PRIMARY == 0) {
            dragScroll.discard(scrollStream(ev, DragScrollGesture.Channel.TOUCH))
            return true
        }
        if (handleDragScroll(ev, DragScrollGesture.Channel.TOUCH, sink, id, x, y)) return true
        trackSpatialContact(ev, DragScrollGesture.Channel.TOUCH)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sink.onPointerMotion(id, x, y, t)
                touchLeftPressed = forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, true, t)
                sink.onPointerFrame(id, t)
                imeView?.offerImeIfActive()
            }
            MotionEvent.ACTION_UP -> {
                sink.onPointerMotion(id, x, y, t)
                // The press can belong to another spatial-window Activity.
                // compositor-host routes this release to the seat owner.
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                touchLeftPressed = false
                sink.onPointerFrame(id, t)
            }
            MotionEvent.ACTION_MOVE -> {
                sink.onPointerMotion(id, x, y, t)
                sink.onPointerFrame(id, t)
            }
            MotionEvent.ACTION_CANCEL -> {
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                touchLeftPressed = false
                sink.onPointerFrame(id, t)
            }
            // Multi-touch is not exposed as fake extra mouse clicks. Android
            // touchpad scrolling arrives through generic-motion gesture axes.
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> Unit
        }
        return true
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (screenshot?.motion(ev) == true) return true
        val id = windowId ?: return super.dispatchGenericMotionEvent(ev)
        val sink = sink() ?: return super.dispatchGenericMotionEvent(ev)
        val t = ev.eventTime
        val (x, y) = bufferXY(ev)
        if ((ev.actionMasked == MotionEvent.ACTION_BUTTON_PRESS || ev.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) &&
            ev.actionButton == MotionEvent.BUTTON_PRIMARY || ev.actionMasked == MotionEvent.ACTION_MOVE ||
            ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            if (handleDragScroll(ev, DragScrollGesture.Channel.BUTTON, sink, id, x, y)) return true
            trackSpatialContact(ev, DragScrollGesture.Channel.BUTTON)
        }
        val handled = when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                sink.onPointerMotion(id, x, y, t)
                sink.onPointerFrame(id, t)
                true
            }
            MotionEvent.ACTION_SCROLL, MotionEvent.ACTION_MOVE -> forwardAxis(sink, id, ev)
            MotionEvent.ACTION_BUTTON_PRESS -> {
                val button = linuxPointerButton(ev.actionButton)
                    ?: return super.dispatchGenericMotionEvent(ev)
                if (button == LinuxEvdev.BTN_SIDE) {
                    backInputCoordinator.claimKeyDelivery(t, android.os.SystemClock.uptimeMillis())
                }
                dispatchPointerButtonAt(
                    motion = { sink.onPointerMotion(id, x, y, t) },
                    button = {
                        forwardPointerButton(sink, id, button, true, t)
                    },
                    frame = { sink.onPointerFrame(id, t) },
                )
                true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                val button = linuxPointerButton(ev.actionButton)
                    ?: return super.dispatchGenericMotionEvent(ev)
                if (button == LinuxEvdev.BTN_SIDE) {
                    backInputCoordinator.claimKeyDelivery(t, android.os.SystemClock.uptimeMillis())
                }
                // Android dispatches ACTION_BUTTON_RELEASE before ACTION_UP.
                // PICO may coalesce nearly every MOVE during a spatial drag,
                // so the release event can be the first event carrying the
                // final coordinate. Wayland buttons have no coordinates:
                // update pointer focus/location before ending the grab.
                dispatchPointerButtonAt(
                    motion = { sink.onPointerMotion(id, x, y, t) },
                    button = {
                        forwardPointerButton(sink, id, button, false, t)
                    },
                    frame = { sink.onPointerFrame(id, t) },
                )
                true
            }
            else -> false
        }
        return if (handled) true else super.dispatchGenericMotionEvent(ev)
    }

    private fun forwardAxis(
        sink: LinuxSurfaceSink, id: WindowId, ev: MotionEvent, anchor: Pair<Float, Float>? = null,
    ): Boolean {
        var forwarded = false
        for (historyIndex in 0 until ev.historySize) {
            forwarded = forwardAxisSample(sink, id, ev, historyIndex, anchor) || forwarded
        }
        return forwardAxisSample(sink, id, ev, -1, anchor) || forwarded
    }

    private fun isSpatialContact(ev: MotionEvent): Boolean {
        val kind = try { HandInputPolicy.rawKind(ev, 0) }
            catch (_: ReflectiveOperationException) { null }
            catch (_: RuntimeException) { null }
            catch (_: LinkageError) { null }
        return isDragScrollSource(kind,
            touchFinger = ev.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) && ev.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER,
            controller = ev.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD) || ev.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK),
            mouse = ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE) &&
                (ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE || ev.buttonState and MotionEvent.BUTTON_PRIMARY != 0))
    }

    private fun scrollStream(ev: MotionEvent, channel: DragScrollGesture.Channel) =
        DragScrollGesture.Stream(ev.deviceId, channel, ev.downTime)

    private fun trackSpatialContact(ev: MotionEvent, channel: DragScrollGesture.Channel) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_BUTTON_PRESS ->
                if (isSpatialContact(ev)) spatialContacts[channel] = scrollStream(ev, channel)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_BUTTON_RELEASE -> spatialContacts.remove(channel)
        }
    }

    private fun handleDragScroll(ev: MotionEvent, channel: DragScrollGesture.Channel, sink: LinuxSurfaceSink,
        id: WindowId, x: Float, y: Float): Boolean {
        val stream = scrollStream(ev, channel)
        val starts = ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_BUTTON_PRESS
        if (!dragScroll.owns(stream) && !(dragScrollEnabled && starts && isSpatialContact(ev))) return false
        if (starts && !dragScrollEnabled) return true
        val t = ev.eventTime
        if (starts) {
            val scale = maxOf(lastSurfaceWidth.toFloat() / surfaceView.width.coerceAtLeast(1),
                lastSurfaceHeight.toFloat() / surfaceView.height.coerceAtLeast(1)).coerceAtLeast(.01f)
            val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop * scale
            emitDragScroll(dragScroll.begin(stream, x, y, slop), sink, id, t)
        } else if (ev.actionMasked == MotionEvent.ACTION_CANCEL || ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            emitDragScroll(dragScroll.cancel(), sink, id, t)
        } else {
            for (index in 0 until ev.historySize) {
                val (hx, hy) = bufferXY(ev, index)
                emitDragScroll(dragScroll.move(stream, hx, hy), sink, id, ev.getHistoricalEventTime(index))
            }
            val outputs = if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) {
                dragScroll.end(stream, x, y)
            } else dragScroll.move(stream, x, y)
            emitDragScroll(outputs, sink, id, t)
        }
        return true
    }

    private fun emitDragScroll(outputs: List<DragScrollGesture.Output>, sink: LinuxSurfaceSink, id: WindowId, t: Long) {
        outputs.forEach { output -> when (output) {
            is DragScrollGesture.Output.Click -> {
                sink.onPointerMotion(id, output.x, output.y, t)
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, true, t)
                sink.onPointerFrame(id, t)
                forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
                sink.onPointerFrame(id, t)
                imeView?.offerImeIfActive()
            }
            is DragScrollGesture.Output.Scroll -> dispatchPointerAxisAt(
                motion = { sink.onPointerMotion(id, output.x, output.y, t) },
                axis = { sink.onPointerAxis(id, output.vertical, output.horizontal, PointerAxisSource.FINGER, t) },
                frame = { sink.onPointerFrame(id, t) })
            DragScrollGesture.Output.Stop -> {
                sink.onPointerAxis(id, 0f, 0f, PointerAxisSource.FINGER, t)
                sink.onPointerFrame(id, t)
            }
        } }
    }

    private fun cancelDragScroll() {
        val outputs = dragScroll.cancel()
        spatialContacts.values.forEach(dragScroll::discard)
        spatialContacts.clear()
        val id = windowId ?: return
        val sink = sink() ?: return
        emitDragScroll(outputs, sink, id, android.os.SystemClock.uptimeMillis())
    }

    private fun updateDragScrollMode(enabled: Boolean) {
        if (dragScrollEnabled == enabled) return
        val spatialPressed = spatialContacts.isNotEmpty()
        cancelDragScroll()
        if (spatialPressed) windowId?.let { id -> sink()?.let { sink ->
            forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, android.os.SystemClock.uptimeMillis())
            sink.onPointerFrame(id, android.os.SystemClock.uptimeMillis())
            touchLeftPressed = false
        } }
        dragScrollEnabled = enabled
    }

    private fun pointerAxis(ev: MotionEvent, historyIndex: Int): PointerAxisDelta? {
        fun axis(axis: Int): Float = if (historyIndex >= 0) {
            ev.getHistoricalAxisValue(axis, historyIndex)
        } else {
            ev.getAxisValue(axis)
        }
        return decodePointerAxis(
            wheelVertical = axis(MotionEvent.AXIS_VSCROLL),
            wheelHorizontal = axis(MotionEvent.AXIS_HSCROLL),
            gestureVertical = axis(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE) *
                lastSurfaceHeight.coerceAtLeast(1).toFloat() / surfaceView.height.coerceAtLeast(1),
            gestureHorizontal = axis(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE) *
                lastSurfaceWidth.coerceAtLeast(1).toFloat() / surfaceView.width.coerceAtLeast(1),
            // Legacy proportional finger-travel axes remain a fallback;
            // the current keyboard's PICO virtual stream uses distance axes.
            gestureOffsetVertical = axis(MotionEvent.AXIS_GESTURE_Y_OFFSET),
            gestureOffsetHorizontal = axis(MotionEvent.AXIS_GESTURE_X_OFFSET),
            bufferWidth = lastSurfaceWidth.coerceAtLeast(1).toFloat(),
            bufferHeight = lastSurfaceHeight.coerceAtLeast(1).toFloat(),
        )
    }

    private fun forwardAxisSample(
        sink: LinuxSurfaceSink,
        id: WindowId,
        ev: MotionEvent,
        historyIndex: Int,
        anchor: Pair<Float, Float>?,
    ): Boolean {
        val delta = pointerAxis(ev, historyIndex)?.withTouchpadSpeed(touchpadScrollPercent) ?: return false
        val t = if (historyIndex >= 0) ev.getHistoricalEventTime(historyIndex) else ev.eventTime
        val (x, y) = anchor ?: bufferXY(ev, historyIndex)
        // Some Android touchpad stacks omit SOURCE_TOUCHPAD on the mirrored
        // contact event. A gesture axis is conclusive evidence of scrolling,
        // so release only our synthetic touch BTN_LEFT before forwarding it.
        if (touchLeftPressed && ev.buttonState and MotionEvent.BUTTON_PRIMARY == 0) {
            forwardPointerButton(sink, id, LinuxEvdev.BTN_LEFT, false, t)
            touchLeftPressed = false
        }
        // ACTION_SCROLL carries the authoritative cursor location. Swan often
        // emits HOVER_EXIT -> HOVER_ENTER -> SCROLL without HOVER_MOVE; if the
        // location is not synchronized here, Wayland keeps the previous
        // wl_surface focus. Keep motion and axis in separate Wayland frames:
        // GTK 3 flushes only the motion when both event types share a frame,
        // while Chromium happens to accept the combined form.
        dispatchPointerAxisAt(
            motion = { sink.onPointerMotion(id, x, y, t) },
            axis = {
                sink.onPointerAxis(id, delta.vertical, delta.horizontal, delta.source, t)
            },
            frame = { sink.onPointerFrame(id, t) },
        )
        return true
    }

    private fun forwardPointerButton(
        sink: LinuxSurfaceSink,
        id: WindowId,
        button: Int,
        pressed: Boolean,
        t: Long,
    ): Boolean {
        if (pressed) {
            if(button==LinuxEvdev.BTN_LEFT) {
                physicalTypingEpoch=null
                builtinTarget?.let(sharedKeyboard::select)
            }
            pressedPointerButtons.add(button)
        } else {
            pressedPointerButtons.remove(button)
        }
        // All PICO WindowContainers feed one Wayland seat. Do not discard a
        // release merely because this Activity did not receive its press.
        sink.onPointerButton(id, button, pressed, t)
        return true
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        // A desktop chord claimed in Full keeps its Up out of the guest keyboard/history path.
        if (windowHost(this).desktopShortcutPresses.consumeExisting(ev.keyCode, ev.downTime,
                ev.action == KeyEvent.ACTION_UP, ev.repeatCount > 0)) return true
        if (backInputCoordinator.consumePointerBackKey(ev)) return true
        if (screenshot?.key(ev) == true) return true
        if (ev.keyCode == LinuxKeycodes.KEYCODE_BACK) {
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                if (backInputCoordinator.claimKeyDelivery(ev.eventTime, android.os.SystemClock.uptimeMillis())) {
                    sendBrowserBack("key", ev.eventTime)
                } else logBackNavigation("key-duplicate")
            }
            // Consume down, repeat and up: one physical Back must never also
            // fall through to Android and close the WindowContainer.
            return true
        }
        if (LinuxKeycodes.isSystemKey(ev.keyCode)) {
            return super.dispatchKeyEvent(ev)
        }
        val id = windowId ?: return super.dispatchKeyEvent(ev)
        val sink = sink() ?: return super.dispatchKeyEvent(ev)
        if (ev.action != KeyEvent.ACTION_DOWN && ev.action != KeyEvent.ACTION_UP) {
            return true
        }
        val pressed = ev.action == KeyEvent.ACTION_DOWN
        observePhysicalKeyboardInput(ev)
        val t = ev.eventTime
        if (pressed && ev.isCtrlPressed && ev.keyCode == LinuxKeycodes.KEYCODE_V) {
            // Make the current Android clipboard the Wayland selection before
            // foot handles its Ctrl+V binding.
            offerAndroidClipboard()
        }
        when (ev.keyCode) {
            LinuxKeycodes.KEYCODE_COPY -> {
                if (pressed) injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_C)
                return true
            }
            LinuxKeycodes.KEYCODE_PASTE -> {
                if (pressed) {
                    offerAndroidClipboard()
                    injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_V)
                }
                return true
            }
            LinuxKeycodes.KEYCODE_CUT -> {
                if (pressed) injectChord(sink, id, t, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_X)
                return true
            }
        }
        val scan = LinuxKeycodes.resolve(ev.scanCode, ev.keyCode)
        if (!LinuxKeycodes.isModifier(scan)) {
            syncModifiers(sink, id, ev, t)
        }
        if (scan in 1..255) {
            forwardKey(sink, id, scan, pressed, t, repeat = pressed && ev.repeatCount > 0)
        }
        // Consume so the IME view does not also insert the same hardware key.
        return true
    }

    private fun observePhysicalKeyboardInput(ev: KeyEvent) {
        if(ev.action==KeyEvent.ACTION_DOWN && (keyboardMode.ownsShortcut || sharedKeyboard.serves(builtinTarget)) &&
            (imeView?.inputActive==true || sharedKeyboard.serves(builtinTarget)) && screenshot?.active!=true &&
            ev.keyCode!=LinuxKeycodes.KEYCODE_BACK && !LinuxKeycodes.isSystemKey(ev.keyCode) &&
            ev.isFromSource(android.view.InputDevice.SOURCE_KEYBOARD) && ev.device?.isVirtual==false &&
            ev.flags and KeyEvent.FLAG_SOFT_KEYBOARD==0) {
            physicalTypingEpoch=imeView?.editorEpoch
            sharedKeyboard.physical(builtinTarget)
        }
    }

    private fun dispatchPlatformBack() {
        if (screenshot?.platformBack() == true) return
        val now = android.os.SystemClock.uptimeMillis()
        if (backInputCoordinator.claimPlatformDelivery(now)) sendBrowserBack("platform", now)
        else logBackNavigation("platform-duplicate")
    }

    private fun sendBrowserBack(source: String, time: Long) {
        val id = windowId ?: return
        val sink = sink() ?: return
        sink.sendBrowserBack(id, time)
        logBackNavigation(source)
    }

    private fun logBackNavigation(source: String) {
        StructuredLog.event(
            LogLevel.INFO,
            Component.WINDOW_HOST,
            Events.BACK_NAVIGATION,
            windowId = windowId?.raw,
            result = "ok",
            fields = mapOf(
                "source" to source,
                "route" to "browser-back",
            ),
        )
    }

    private fun syncModifiers(sink: LinuxSurfaceSink, id: WindowId, ev: KeyEvent, t: Long) {
        syncModifierGroup(sink, id, t, ev.isCtrlPressed, LinuxEvdev.KEY_LEFTCTRL, LinuxEvdev.KEY_RIGHTCTRL)
        syncModifierGroup(sink, id, t, ev.isAltPressed, LinuxEvdev.KEY_LEFTALT, LinuxEvdev.KEY_RIGHTALT)
        syncModifierGroup(sink, id, t, ev.isShiftPressed, LinuxEvdev.KEY_LEFTSHIFT, LinuxEvdev.KEY_RIGHTSHIFT)
        syncModifierGroup(sink, id, t, ev.isMetaPressed, LinuxEvdev.KEY_LEFTMETA, LinuxEvdev.KEY_RIGHTMETA)
    }

    private fun syncModifierGroup(
        sink: LinuxSurfaceSink,
        id: WindowId,
        t: Long,
        want: Boolean,
        left: Int,
        right: Int,
    ) {
        val leftDown = left in pressedKeys
        val rightDown = right in pressedKeys
        if (want) {
            if (!leftDown && !rightDown) forwardKey(sink, id, left, true, t)
        } else {
            if (leftDown) forwardKey(sink, id, left, false, t)
            if (rightDown) forwardKey(sink, id, right, false, t)
        }
    }

    private fun forwardKey(
        sink: LinuxSurfaceSink,
        id: WindowId,
        scan: Int,
        pressed: Boolean,
        t: Long,
        repeat: Boolean = false,
    ) {
        val wasDown = scan in pressedKeys || scan in pcPressedKeys
        if (pressed) pressedKeys.add(scan) else pressedKeys.remove(scan)
        val isDown = scan in pressedKeys || scan in pcPressedKeys
        if (wasDown != isDown) sink.onKey(id, scan, isDown, t)
        else if (repeat && pressed && isDown && !LinuxKeycodes.isModifier(scan)) sink.onKeyRepeat(id, scan, t)
    }

    private fun injectChord(
        sink: LinuxSurfaceSink,
        id: WindowId,
        t: Long,
        modifier: Int,
        key: Int,
    ) {
        val modifierWasPressed = modifier in pressedKeys
        if (!modifierWasPressed) forwardKey(sink, id, modifier, true, t)
        forwardKey(sink, id, key, true, t)
        forwardKey(sink, id, key, false, t)
        if (!modifierWasPressed) forwardKey(sink, id, modifier, false, t)
    }

    private fun releasePressedInput(id: WindowId) {
        cancelDragScroll()
        imeView?.releasePcKeys()
        val sink = sink() ?: return
        val t = android.os.SystemClock.uptimeMillis()
        pressedKeys.toList().asReversed().forEach { sink.onKey(id, it, false, t) }
        pressedKeys.clear()
        if (pressedPointerButtons.isNotEmpty()) {
            pressedPointerButtons.toList().asReversed().forEach {
                forwardPointerButton(sink, id, it, false, t)
            }
            sink.onPointerFrame(id, t)
            pressedPointerButtons.clear()
        }
        touchLeftPressed = false
        touchpadScroll.reset()
    }

    override fun onDestroy() {
        builtinTarget?.let(sharedKeyboard::forget);builtinTarget=null
        cancelDragScroll()
        screenshot?.destroy()
        screenshot = null
        pendingKeyboardOpen = false
        imeView?.disposeEditor()
        imeSettingsScope.cancel()
        guestDragEndpoint?.let { endpoint ->
            endpoint.detach()
            windowId?.let { windowHost(this).unregisterLinuxDragEndpoint(it, endpoint) }
        }
        guestDragEndpoint = null
        // Detach the old Surface before advancing generation; old callbacks must
        // never detach or close the endpoint that replaces this Activity.
        windowId?.let { id -> imeView?.let { sink()?.detachIme(id, it) } }
        windowId?.let { id ->
            if (::surfaceView.isInitialized) windowHost(this).unregisterLinuxSurface(id, surfaceView)
        }
        if (!isChangingConfigurations) windowId?.let { id ->
            if (windowHost(this).ownsLinuxEndpoint(id, windowGeneration, windowPresentationRevision)) {
                sink()?.onSurfaceGone(id)
                windowHost(this).onLinuxContainerDestroyed(id, windowGeneration, windowPresentationRevision)
            }
        }
        val obs = observable
        val observer =
            containerStateObserver as? com.pico.spatial.core.container.SpatialContainerStateObserver
        if (obs != null && observer != null) {
            try {
                obs.removeObserver(observer)
            } catch (_: Throwable) {
            }
        }
        observable = null
        containerStateObserver = null
        picoWindowSizing?.release()
        picoWindowSizing = null
        windowId = null
        super.onDestroy()
    }

    companion object {
        /** Process-wide because one Swan Back can outlive the focused Activity. */
    }
}

private data class SpatialFocusState(
    val focused: Boolean,
    val onstage: Boolean,
    val sighted: Boolean,
    val visibility: Int,
)

/**
 * Wayland button events do not carry coordinates. Keep this ordering explicit
 * because Android mouse release precedes the matching touch-path ACTION_UP.
 */
internal inline fun dispatchPointerButtonAt(
    motion: () -> Unit,
    button: () -> Boolean,
    frame: () -> Unit,
) {
    motion()
    if (button()) frame()
}

/** Resolve the pointer target first, then deliver scroll in its own frame. */
internal inline fun dispatchPointerAxisAt(
    motion: () -> Unit,
    axis: () -> Unit,
    frame: () -> Unit,
) {
    motion()
    frame()
    axis()
    frame()
}
