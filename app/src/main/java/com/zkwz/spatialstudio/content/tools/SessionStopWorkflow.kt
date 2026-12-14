package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.runtime.api.WindowId
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SessionStopPhase { IDLE, CONFIRMATION, REQUESTING_CLOSE, STOPPING, FINISHED, CANCELLED, FAILED }
enum class SessionStopResult { STOPPED, UNCONFIRMED, PACKAGE_BUSY, WINDOWS_OPEN, WINDOW_STATE_UNKNOWN }

data class SessionStopState(
    val phase: SessionStopPhase = SessionStopPhase.IDLE,
    val request: Long = 0,
    val result: SessionStopResult? = null,
    val closeRequested: Boolean = false,
) {
    val running: Boolean get() = phase == SessionStopPhase.REQUESTING_CLOSE || phase == SessionStopPhase.STOPPING
}

/** Closing windows never authorizes a later automatic stop. Confirmation is an explicit new action. */
class SessionStopWorkflow(
    private val scope: CoroutineScope,
    private val windows: () -> List<WindowId>,
    private val requestClose: suspend (WindowId) -> Unit,
    // The consumer must invoke the predicate again under its exclusive stop admission.
    private val stop: suspend (() -> Boolean) -> SessionStopResult,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(SessionStopState())
    val snapshot = state.asStateFlow()

    fun request() {
        val old = state.value
        if (old.running || old.phase == SessionStopPhase.CONFIRMATION) return
        state.compareAndSet(old, SessionStopState(SessionStopPhase.CONFIRMATION, serial.incrementAndGet()))
    }

    fun cancel(request: Long) {
        state.update {
            if (it.request == request && it.phase == SessionStopPhase.CONFIRMATION)
                it.copy(phase = SessionStopPhase.CANCELLED) else it
        }
    }

    fun closeWindows(request: Long) = submit(request, SessionStopPhase.REQUESTING_CLOSE) {
        // Snapshot once: late/new/save-dialog windows are not swept into a recursive close loop.
        windows().distinct().forEach { requestClose(it) }
        change(request) { it.copy(phase = SessionStopPhase.CONFIRMATION, closeRequested = true) }
    }

    fun confirm(request: Long) = submit(request, SessionStopPhase.STOPPING) {
        val result = if (windows().isNotEmpty()) SessionStopResult.WINDOWS_OPEN
            else stop { windows().isEmpty() }
        change(request) { it.copy(
            phase = if (result == SessionStopResult.WINDOWS_OPEN) SessionStopPhase.CONFIRMATION else SessionStopPhase.FINISHED,
            result = result,
        ) }
    }

    private fun submit(request: Long, phase: SessionStopPhase, action: suspend () -> Unit) {
        val old = state.value
        if (old.request != request || old.phase != SessionStopPhase.CONFIRMATION) return
        if (!state.compareAndSet(old, old.copy(phase = phase, result = null))) return
        scope.launch(dispatcher) {
            try { action() } catch (e: CancellationException) { throw e
            } catch (_: Exception) { change(request) { it.copy(phase = SessionStopPhase.FAILED) } }
        }.invokeOnCompletion { cause ->
            if (cause != null) change(request) { it.copy(phase = SessionStopPhase.FAILED) }
        }
    }

    private fun change(request: Long, update: (SessionStopState) -> SessionStopState) {
        state.update { if (it.request == request) update(it) else it }
    }
}
