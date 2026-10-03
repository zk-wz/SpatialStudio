package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.media.MediaItem
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ToolTaskState<T>(val running: Boolean = false, val value: T? = null, val failed: Boolean = false, internal val token: Long = 0)

/** Application-owned single-flight work; cancelling a UI collector never cancels the operation. */
class ApplicationToolTask<T>(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val operation: suspend () -> T,
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(ToolTaskState<T>())
    val snapshot = state.asStateFlow()

    fun start(): Boolean {
        val old = state.value
        if (old.running) return false
        val token = serial.incrementAndGet()
        if (!state.compareAndSet(old, old.copy(running = true, failed = false, token = token))) return false
        scope.launch(dispatcher) {
            try {
                val result = operation()
                state.update { if (it.token == token) it.copy(running = false, value = result, failed = false) else it }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                state.update { if (it.token == token) it.copy(running = false, failed = true) else it }
            }
        }.invokeOnCompletion { cause ->
            if (cause != null) state.update {
                if (it.token == token && it.running) it.copy(running = false, failed = true) else it
            }
        }
        return true
    }
}

class RuntimeTools(
    scope: CoroutineScope,
    scan: suspend () -> List<MediaItem>,
    deploy: suspend () -> String,
    export: suspend () -> String,
    installRootfs: suspend () -> com.zkwz.spatialstudio.rootfs.InstallOutcome,
    refreshAfterInstall: suspend () -> Unit,
    inspectSession: suspend () -> com.zkwz.spatialstudio.supervisor.SessionProcessObservation,
) {
    val sessionInspection = ApplicationToolTask(scope, operation = inspectSession)
    val videos = ApplicationToolTask(scope, operation = scan)
    val benchmark = ApplicationToolTask(scope, operation = deploy)
    val diagnostics = ApplicationToolTask(scope, operation = export)
    val rootfsInstall = RootfsInstallWorkflow(scope, installRootfs, refreshAfterInstall)
}
