package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

enum class WorkspaceMode { SHARED, IMMERSIVE }
data class WorkspaceSnapshot(
    val mode: WorkspaceMode = WorkspaceMode.SHARED,
    val switching: Boolean = false,
    val target: WorkspaceMode? = null,
    val error: Boolean = false,
)

/** Application-owned transaction; confirmation is supplied by the UI, never inferred from elapsed time. */
class WorkspaceController(private val host: SpatialWindowHost) {
    private val mutable = MutableStateFlow(WorkspaceSnapshot())
    val state: StateFlow<WorkspaceSnapshot> = mutable
    internal var presenter: ImmersiveWindowPresenter? = null
    private val ready = MutableStateFlow(false)
    internal data class Placement(val position: com.pico.spatial.core.math.Vector3, val rotation: com.pico.spatial.core.math.EulerAngles, val pixelsPerMeter: Float, val minimized: Boolean, val referenceDistance: Float?=null, val visualScale: Float=1f)
    internal val placements = mutableMapOf<WindowId, Placement>()
    private val exitMutable = MutableStateFlow(0L)
    val exitRequests: StateFlow<Long> = exitMutable
    internal fun requestExit() { exitMutable.value = exitMutable.value + 1L }
    fun consumeExitRequest() { exitMutable.value = 0L }
    internal fun forget(id: WindowId) { placements.remove(id) }
    internal fun isReady() = ready.value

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
        if (presenter === value) ready.value = true
    }

    suspend fun awaitPresenter(): Boolean = withTimeoutOrNull(8_000) { ready.first { it }; true } == true

    /** The caller has explicitly accepted destruction of ALL open application windows. */
    suspend fun switchConfirmed(target: WorkspaceMode, changeSpace: suspend () -> Boolean): Boolean {
        val previous = mutable.value
        if (previous.switching || previous.mode == target) return false
        mutable.value = previous.copy(switching = true, target = target, error = false)
        report(target, "requested")
        try {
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
            report(target, "completed")
            return true
        } catch (cancelled: CancellationException) {
            mutable.value = previous.copy(error = true)
            throw cancelled
        } catch (error: Exception) {
            report(target, "failed", error.javaClass.simpleName)
            mutable.value = previous.copy(error = true)
            return false
        }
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
    fun open(id: WindowId, sizing: LinuxWindowSizing)
    fun openHost(id: WindowId, sizing: LinuxWindowSizing, content: @androidx.compose.runtime.Composable () -> Unit)
    fun resize(id: WindowId, sizing: LinuxWindowSizing): Boolean
    fun remove(id: WindowId)
    fun minimize(id: WindowId): Boolean
    fun restore(id: WindowId): Boolean
    fun frameReady(id: WindowId)
    fun key(event: android.view.KeyEvent): Boolean
}
