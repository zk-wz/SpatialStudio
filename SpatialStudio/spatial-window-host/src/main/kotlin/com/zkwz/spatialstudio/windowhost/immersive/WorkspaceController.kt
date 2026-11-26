package com.zkwz.spatialstudio.windowhost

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
class WorkspaceStageTransitionFailure(val phase: String, val outcome: String, val sdkCode: Int? = null,
    cause: Throwable? = null) : IllegalStateException("$phase:$outcome", cause)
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

/** Application-owned transaction; confirmation is supplied by the UI, never inferred from elapsed time. */
class WorkspaceController(private val host: SpatialWindowHost) {
    internal var inputSource by mutableStateOf(WorkspaceInputSource.SPATIAL);private set
    internal fun recordInputSource(value: WorkspaceInputSource) {inputSource=value}
    private val mutable = MutableStateFlow(WorkspaceSnapshot())
    val state: StateFlow<WorkspaceSnapshot> = mutable
    internal var presenter: ImmersiveWindowPresenter? = null
    fun selectImmersiveInputMethod(method: LinuxInputMethod, builtinId: String? = null) {
        require(method!=LinuxInputMethod.SYSTEM) {"PICO input method is disabled in Full Space"}
        val current=mutable.value
        mutable.value=current.copy(immersiveInputMethod=method,
            immersiveBuiltinInputMethod=builtinId?:current.immersiveBuiltinInputMethod)
    }
    internal val accessories = ShellAccessories()
    private val ready = MutableStateFlow(false)
    val presentationReady: StateFlow<Boolean> = ready.asStateFlow()
    private val bound = MutableStateFlow(false)
    internal var isEnvironmentRecreating = false; private set
    internal val metadata = WindowMetadataStore { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }.also(ShellMetadata::register)
    internal val desktop = ShellDesktop { id ->
        host.registry.windows.value[id]?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }
    }
    // The persistent management anchor has no business WindowRecord.
    private var controlPresentation: ShellPresentationMemory? = null
    internal fun presentation(id: WindowId, control: Boolean = false): ShellPresentationMemory? =
        if (control) controlPresentation else metadata.get(id, ShellMetadata.presentation)
    internal fun rememberPresentation(id: WindowId, value: ShellPresentationMemory, control: Boolean = false): Boolean {
        if (control) { controlPresentation = value; return true }
        return metadata.commit(metadata.revision, listOf(WindowMetadataMutation.Put(id, ShellMetadata.presentation, value)))
    }
    private val exitMutable = MutableStateFlow(0L)
    val exitRequests: StateFlow<Long> = exitMutable
    internal fun requestExit() { exitMutable.value = exitMutable.value + 1L }
    fun consumeExitRequest() { exitMutable.value = 0L }
    internal fun forget(id: WindowId) { metadata.removeWindow(id); desktop.remove(id) }
    /** True only after the current producer has presented its visible navigation frame. */
    fun isReady() = presenter!=null && ready.value

    internal fun bind(value: ImmersiveWindowPresenter): AutoCloseable {
        if (presenter !== value) {
            // Retire the previous producer synchronously before admitting any replacement Surfaces.
            val previous = presenter
            presenter = null
            bound.value = false
            ready.value = false
            previous?.close()
        }
        presenter = value
        bound.value = true
        ready.value = false
        return AutoCloseable {
            if (presenter === value) { ready.value = false; presenter = null; bound.value = false }
        }
    }

    internal fun markReady(value: ImmersiveWindowPresenter) {
        if (presenter === value) ready.value = true
    }
    internal fun markNotReady(value: ImmersiveWindowPresenter) {
        if(presenter===value)ready.value=false
    }

    suspend fun awaitPresenter(): Boolean = withTimeoutOrNull(8_000) { ready.first { it }; true } == true
    suspend fun awaitPresenterDetached(): Boolean = withTimeoutOrNull(5_000) { bound.first { !it }; true } == true

    /** Restoration has no authority to discard retained application windows. Keep the launcher usable. */
    fun reportRestoreFailure(): Boolean {
        val current=mutable.value
        if(current.switching || current.mode!=WorkspaceMode.IMMERSIVE || isReady())return false
        mutable.value=current.copy(error=true)
        report(WorkspaceMode.IMMERSIVE,"failed","presentation_unavailable")
        return true
    }

    /** The caller has explicitly accepted destruction of ALL open application windows. */
    suspend fun switchConfirmed(target: WorkspaceMode, prepareImmersive: suspend () -> Unit = {}, changeSpace: suspend () -> Boolean): Boolean = withContext(Dispatchers.Main.immediate) {
        val previous = mutable.value
        if (previous.switching || previous.mode == target) return@withContext false
        mutable.value = previous.copy(switching = true, target = target, error = false)
        if(target==WorkspaceMode.IMMERSIVE)ready.value=false
        report(target, "requested")
        try {
            if (target == WorkspaceMode.IMMERSIVE) prepareImmersive()
            val sink = host.surfaceSink()
            host.registry.windows.value.values.toList().forEach { record ->
                if (record.contentSource == WindowContentSource.LINUX) {
                    checkNotNull(sink).forceStopApplication(record.windowId)
                } else host.closeWindow(record.windowId)
            }
            check(withTimeoutOrNull(8_000) { host.registry.windows.first { it.isEmpty() }; true } == true)
            check(changeSpace())
            if (target == WorkspaceMode.IMMERSIVE) {
                check(withTimeoutOrNull(8_000) { ready.first { it }; true } == true)
            }
            mutable.value = WorkspaceSnapshot(mode = target)
            if (target == WorkspaceMode.IMMERSIVE) {
                host.openImmersiveModelPlacement(initialStageOffset = ModelWindowPlacement.ENVIRONMENT_ENTRY_OFFSET)
            }
            report(target, "completed")
            true
        } catch (cancelled: CancellationException) {
            mutable.value = previous.copy(error = true)
            throw cancelled
        } catch (error: Exception) {
            report(target, "failed", error.javaClass.simpleName)
            mutable.value = previous.copy(error = true)
            false
        }
    }
    /** Change the environment style, retaining the registry and all Guest processes. */
    suspend fun recreateEnvironmentStage(prepare: suspend () -> Unit = {}, recreate: suspend () -> Boolean, recover: suspend () -> Unit): Boolean =
        withContext(Dispatchers.Main.immediate) {
            val previous = mutable.value
            if (previous.mode != WorkspaceMode.IMMERSIVE || previous.switching || presenter == null) return@withContext false
            mutable.value = previous.copy(switching = true, target = WorkspaceMode.IMMERSIVE, error = false)
            var retiring = false
            try {
                // Keep the current Stage and its input until all replacement resources are ready.
                prepare()
                retiring = true
                isEnvironmentRecreating = true
                ready.value = false
                check(withTimeoutOrNull(15_000) {
                    if (!recreate()) throw WorkspaceStageTransitionFailure("open_stage", "rejected")
                    if (!awaitPresenter()) throw WorkspaceStageTransitionFailure("new_presentation", "timeout")
                    true
                } == true) { "environment_transition_timeout" }
                mutable.value = previous.copy(switching = false, target = null, error = false)
                host.recreateImmersiveEndpoints()
                reportEnvironmentStage("recreated")
                true
            } catch (cancelled: CancellationException) {
                mutable.value = previous.copy(switching = false, target = null, error = true)
                throw cancelled
            } catch (failure: Exception) {
                // Retain application records and data; do not replay the destructive workspace switch.
                mutable.value = if (retiring) WorkspaceSnapshot(mode = WorkspaceMode.SHARED, error = true) else previous.copy(error = true)
                if (retiring) {
                    try { withTimeoutOrNull(5_000) { recover() } }
                    catch (recovery: Exception) { reportEnvironmentStage("recovery_failed", recovery.javaClass.simpleName) }
                }
                val detail = failure as? WorkspaceStageTransitionFailure
                reportEnvironmentStage("recreate_failed", failure.cause?.javaClass?.simpleName ?: failure.javaClass.simpleName,
                    detail?.phase ?: "transition", detail?.outcome ?: "exception", detail?.sdkCode)
                false
            } finally { isEnvironmentRecreating = false }
        }

    private fun reportEnvironmentStage(result: String, reason: String = "", phase: String = "", outcome: String = "", sdkCode: Int? = null) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            com.zkwz.spatialstudio.diagnostics.Events.SPATIAL_ENVIRONMENT,
            result = result, fields = mapOf("reason" to reason, "phase" to phase, "outcome" to outcome,
                "sdk_code" to (sdkCode?.toString() ?: "")))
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
    val modelPlacement: ImmersiveModelPlacement
    val passthroughRegionUpdates: StateFlow<PassthroughRegionControlState>
    fun openHomeAdvanced()
    fun togglePassthroughDrawing()
    fun identifyPassthroughRegion(id: Long)
    fun deletePassthroughRegion(id: Long)
    fun showSystemNotification(title: String, message: String?, durationMillis: Long?): AutoCloseable
    fun open(id: WindowId, sizing: LinuxWindowSizing)
    fun openHost(id: WindowId, sizing: LinuxWindowSizing, initialStageOffset: Vector3? = null,
        content: @androidx.compose.runtime.Composable () -> Unit)
    fun resize(id: WindowId, sizing: LinuxWindowSizing): Boolean
    fun constraintsChanged(id: WindowId, sizing: LinuxWindowSizing)
    fun presentationPose(id: WindowId): ShellPose?
    fun screenshotPlacement(source: WindowId, widthPx: Int, gapPx: Float): ShellPresentationMemory?
    fun remove(id: WindowId)
    fun minimize(id: WindowId): Boolean
    fun restore(id: WindowId): Boolean
    fun frameReady(id: WindowId, contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int): ShellContentSize?
    fun key(event: android.view.KeyEvent): Boolean
}
