package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

enum class WorkspaceMode { SHARED, IMMERSIVE }
data class WorkspaceSnapshot(
    val mode: WorkspaceMode = WorkspaceMode.SHARED,
    val switching: Boolean = false,
    val target: WorkspaceMode? = null,
    val error: Boolean = false,
    val immersiveInputMethod: LinuxInputMethod = LinuxInputMethod.BUILTIN,
    val immersiveBuiltinInputMethod: String = InputMethodSettings.DEFAULT_BUILTIN,
) {
    val usesImmersiveInput get()=mode==WorkspaceMode.IMMERSIVE || switching && target==WorkspaceMode.IMMERSIVE
    fun inputMethod(shared: LinuxInputMethod)=if(usesImmersiveInput)immersiveInputMethod else shared
    fun builtinInputMethod(shared: String)=if(usesImmersiveInput)immersiveBuiltinInputMethod else shared
}

/** Application-owned transaction survives disposal of the initiating Activity. */
class WorkspaceController internal constructor(private val host: SpatialWindowHost, context: Context) {
    internal var inputSource by mutableStateOf(WorkspaceInputSource.SPATIAL);private set
    internal fun recordInputSource(value: WorkspaceInputSource) {inputSource=value}
    private val mutable = MutableStateFlow(WorkspaceSnapshot())
    val state: StateFlow<WorkspaceSnapshot> = mutable
    private val bound = MutableStateFlow<ImmersiveWindowPresenter?>(null)
    internal var presenter: ImmersiveWindowPresenter?
        get() = bound.value
        private set(value) { bound.value = value }
    fun selectImmersiveInputMethod(method: LinuxInputMethod, builtinId: String? = null) {
        require(method!=LinuxInputMethod.SYSTEM) {"PICO input method is disabled in Full Space"}
        val current=mutable.value
        mutable.value=current.copy(immersiveInputMethod=method,
            immersiveBuiltinInputMethod=builtinId?:current.immersiveBuiltinInputMethod)
    }
    private val ready = MutableStateFlow(false)
    val presentationReady: StateFlow<Boolean> = ready.asStateFlow()
    internal val metadata = WindowMetadataStore { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }.also(ShellMetadata::register)
    // Only the last committed public mode survives a process restart, never live window IDs.
    private val layoutMemory = context.getSharedPreferences("workspace-layout", Context.MODE_PRIVATE)
    var completedOnboardingTasks by mutableStateOf(layoutMemory.getStringSet("onboarding-completed-tasks", null)?.toSet() ?: emptySet())
        private set
    fun markOnboardingCompleted(taskId: String) {
        completedOnboardingTasks = completedOnboardingTasks + taskId
        layoutMemory.edit().putStringSet("onboarding-completed-tasks", completedOnboardingTasks).apply()
    }
    private var onboardingEveryEntry by mutableStateOf(layoutMemory.getBoolean("play-onboarding-every-entry", true))
    val playOnboardingEveryEntry get() = onboardingEveryEntry
    fun updateOnboardingReplay(value: Boolean) {
        onboardingEveryEntry = value
        layoutMemory.edit().putBoolean("play-onboarding-every-entry", value).apply()
    }
    internal val desktop = ShellDesktop(
        initialMode = ShellDesktopMode.restorePublicMode(layoutMemory.getString("mode", null)),
        onModeCommitted = { mode ->
            if (mode.isPublicMode) layoutMemory.edit().putString("mode", mode.name).apply()
        },
    ) { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }
    internal fun presentation(id: WindowId): ShellPresentationMemory? = metadata.get(id, ShellMetadata.presentation)
    internal fun rememberPresentation(id: WindowId, value: ShellPresentationMemory): Boolean =
        metadata.commit(metadata.revision, listOf(WindowMetadataMutation.Put(id, ShellMetadata.presentation, value)))
    internal fun forget(id: WindowId) { metadata.removeWindow(id); desktop.remove(id) }
    /** True only after the current producer has presented its actual entry frame (guide or Stage backdrop). */
    fun isReady() = presenter!=null && ready.value

    fun openOnboarding() { presenter?.openOnboarding() }
    private var restoreFailed = false
    fun requestExit() {
        presenter?.let { it.requestExit(); return }
        if (!restoreFailed || mutable.value.switching) return
        // The launcher is already open and there is no Stage left to show the chooser.
        // Use its empty selection: keep every document parked for the next Full entry.
        host.registry.prepareSharedPresentations(emptySet())
        commitMode(mutable.value, WorkspaceMode.SHARED)
    }
    fun placeWidget(kind: DeskWidgetKind) { presenter?.modelPlacement?.placeWidget(kind) }
    fun placeProp(kind: DeskPropKind) { presenter?.modelPlacement?.placeProp(kind) }

    internal fun bind(value: ImmersiveWindowPresenter): AutoCloseable {
        if (presenter !== value) {
            // Retire the previous producer synchronously before admitting any replacement Surfaces.
            val previous = presenter
            presenter = null
            ready.value = false
            previous?.close()
        }
        presenter = value
        ready.value = false
        return AutoCloseable {
            if (presenter === value) { ready.value = false; presenter = null }
        }
    }

    internal fun markReady(value: ImmersiveWindowPresenter) {
        if (presenter === value) {
            restoreFailed = false
            ready.value = true
        }
    }
    internal fun markNotReady(value: ImmersiveWindowPresenter) {
        if(presenter===value)ready.value=false
    }

    suspend fun awaitPresenter(): Boolean = withTimeoutOrNull(8_000) { ready.first { it }; true } == true

    /** Restoration has no authority to discard retained application windows. Keep the launcher usable. */
    fun reportRestoreFailure(): Boolean {
        val current=mutable.value
        if(current.switching || current.mode!=WorkspaceMode.IMMERSIVE || isReady())return false
        restoreFailed = true
        mutable.value=current.copy(error=true)
        report(WorkspaceMode.IMMERSIVE,"failed","presentation_unavailable")
        return true
    }

    suspend fun switchSpace(
        target: WorkspaceMode,
        prepareImmersive: suspend () -> Unit,
        changeSpace: suspend () -> Boolean,
        sharedWindows: Set<WindowId>,
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val previous = mutable.value
        if (previous.switching || previous.mode == target) return@withContext false
        mutable.value = previous.copy(switching = true, target = target, error = false)
        val entering = target == WorkspaceMode.IMMERSIVE
        report(target, "requested")
        try {
            if (entering) {
                ready.value = false
                prepareImmersive()
            }
            check(changeSpace())
            if (entering) {
                check(awaitPresenter())
                host.retireSharedEndpoints()
                check(awaitPresenter())
                host.commitSharedRetirement()
            } else {
                // ModelWindow.close detaches its Surface by WindowId. Never let it run after
                // the new Shared Activity has already published a replacement Surface.
                check(withTimeoutOrNull(8_000) { bound.first { it == null }; true } == true)
                kotlinx.coroutines.yield()
                host.registry.prepareSharedPresentations(sharedWindows)
            }
        } catch (error: Exception) {
            mutable.value = previous.copy(error = true)
            if (entering) host.rollbackSharedRetirement()
            report(target, "failed", error.javaClass.simpleName)
            if (error is CancellationException) throw error
            return@withContext false
        }
        commitMode(previous, target)
        true
    }

    private fun commitMode(previous: WorkspaceSnapshot, target: WorkspaceMode) {
        // Open requests are synchronous on Main. The subsequent Activity/Surface callbacks
        // and queued Guest maps must see the new space, even if one presentation fails.
        restoreFailed = false
        mutable.value = previous.copy(mode = target, error = false)
        val restored = target == WorkspaceMode.IMMERSIVE || host.recreateSharedEndpoints()
        if (!restored) mutable.value = mutable.value.copy(error = true)
        report(target, if (restored) "completed" else "presentation_unavailable")
    }

    internal fun entryWindowFailed() {
        mutable.value = mutable.value.copy(error = true)
        report(WorkspaceMode.IMMERSIVE, "presentation_unavailable")
    }

    private fun report(target: WorkspaceMode, result: String, reason: String = "") {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_switch", result = result,
            fields = mapOf("target" to target.name, "reason" to reason),
        )
    }

}

/** Presentation endpoints are replaceable; these methods never create or launch a Guest process. */
internal interface ImmersiveWindowPresenter : AutoCloseable {
    fun startGuestDrag(request: GuestDragRequest): Boolean
    fun endGuestDrag(dragId: String)
    val acceptsInput: Boolean
    fun openOnboarding()
    fun requestExit()
    val modelPlacement: ImmersiveModelPlacement
    val passthroughRegionUpdates: StateFlow<PassthroughRegionControlState>
    fun togglePassthroughDrawing()
    fun identifyPassthroughRegion(id: Long)
    fun deletePassthroughRegion(id: Long)
    fun showSystemNotification(title: String, message: String?, durationMillis: Long?): AutoCloseable
    fun open(id: WindowId, sizing: LinuxWindowSizing)
    fun openHost(id: WindowId, sizing: LinuxWindowSizing, initialStageOffset: Vector3? = null,
        bindPlacement: ((ModelWindow) -> AutoCloseable)? = null,
        content: @androidx.compose.runtime.Composable () -> Unit)
    fun resize(id: WindowId, sizing: LinuxWindowSizing): Boolean
    fun constraintsChanged(id: WindowId, sizing: LinuxWindowSizing)
    fun screenshotPlacement(source: WindowId, widthPx: Int, gapPx: Float): ShellPresentationMemory?
    fun remove(id: WindowId)
    fun closePresentation(id: WindowId, complete: () -> Unit) { remove(id); complete() }
    fun minimize(id: WindowId): Boolean
    fun restore(id: WindowId): Boolean
    fun frameReady(id: WindowId, contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int): ShellContentSize?
    fun key(event: android.view.KeyEvent): Boolean
}
