package com.zkwz.spatialstudio.content.tools

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ApplicationRestartPhase { IDLE, CONFIRMATION, RESTARTING, FINISHED, CANCELLED, FAILED }
enum class ApplicationRestartResult { RESTARTED, BUSY, SETTINGS_NOT_SAVED, STOP_UNCONFIRMED, REOPEN_FAILED }
data class ApplicationRestartState(
    val phase: ApplicationRestartPhase = ApplicationRestartPhase.IDLE,
    val request: Long = 0,
    val result: ApplicationRestartResult? = null,
) {
    val running: Boolean get() = phase == ApplicationRestartPhase.RESTARTING
}

/** Confirmation is fresh, single-use and never restored or replayed after process death. */
class ApplicationRestartWorkflow(
    private val scope: CoroutineScope,
    private val report: (Long, ApplicationRestartResult?) -> Unit = { _, _ -> },
    private val restart: suspend () -> ApplicationRestartResult,
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(ApplicationRestartState())
    val snapshot = state.asStateFlow()

    fun request() {
        val old = state.value
        if (old.running || old.phase == ApplicationRestartPhase.CONFIRMATION) return
        state.compareAndSet(old, ApplicationRestartState(ApplicationRestartPhase.CONFIRMATION, serial.incrementAndGet()))
    }

    fun cancel(request: Long) = state.update {
        if (it.request == request && it.phase == ApplicationRestartPhase.CONFIRMATION)
            it.copy(phase = ApplicationRestartPhase.CANCELLED) else it
    }

    fun confirmSaved(request: Long) {
        val old = state.value
        if (old.request != request || old.phase != ApplicationRestartPhase.CONFIRMATION) return
        if (!state.compareAndSet(old, old.copy(phase = ApplicationRestartPhase.RESTARTING))) return
        report(request, null)
        scope.launch {
            val result = try { restart() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { ApplicationRestartResult.REOPEN_FAILED }
            state.update { if (it.request == request) it.copy(
                phase = if (result == ApplicationRestartResult.RESTARTED) ApplicationRestartPhase.FINISHED else ApplicationRestartPhase.FAILED,
                result = result,
            ) else it }
            report(request, result)
        }.invokeOnCompletion { error ->
            if (error != null) state.update { if (it.request == request) it.copy(
                phase = ApplicationRestartPhase.FAILED, result = ApplicationRestartResult.REOPEN_FAILED,
            ) else it }
        }
    }
}
