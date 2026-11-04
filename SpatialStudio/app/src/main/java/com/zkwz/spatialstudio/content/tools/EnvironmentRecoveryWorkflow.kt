package com.zkwz.spatialstudio.content.tools

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class EnvironmentRecoveryPhase { IDLE, EXPLANATION, VERIFICATION, CLEARING, FAILED }

data class EnvironmentRecoveryState(
    val phase: EnvironmentRecoveryPhase = EnvironmentRecoveryPhase.IDLE,
    val request: Long = 0,
    val failureRequest: Long = 0,
    val remainingSeconds: Int = 10,
    internal val readyAtNanos: Long = 0,
)

/** Two explicit confirmations, bound to one failed install. Nothing is persisted or replayed. */
class EnvironmentRecoveryWorkflow(
    private val scope: CoroutineScope,
    private val install: RootfsInstallWorkflow,
    private val clearApplicationData: () -> Boolean,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(EnvironmentRecoveryState())
    val snapshot = state.asStateFlow()

    fun request(failureRequest: Long) {
        val old = state.value
        if (old.phase !in setOf(EnvironmentRecoveryPhase.IDLE, EnvironmentRecoveryPhase.FAILED)) return
        if (!install.snapshot.value.canRecover(failureRequest)) return
        state.compareAndSet(old, EnvironmentRecoveryState(EnvironmentRecoveryPhase.EXPLANATION,
            serial.incrementAndGet(), failureRequest))
    }

    fun cancel(request: Long) {
        val old = state.value
        if (old.request == request && old.phase != EnvironmentRecoveryPhase.CLEARING)
            state.compareAndSet(old, EnvironmentRecoveryState())
    }

    fun acknowledgeDeletion(request: Long) {
        val old = state.value
        if (old.request != request || old.phase != EnvironmentRecoveryPhase.EXPLANATION) return
        if (!install.snapshot.value.canRecover(old.failureRequest)) { cancel(request); return }
        val verification = old.copy(phase = EnvironmentRecoveryPhase.VERIFICATION,
            remainingSeconds = 10, readyAtNanos = nowNanos() + 10_000_000_000L)
        if (!state.compareAndSet(old, verification)) return
        scope.launch {
            while (true) {
                val current = state.value
                if (current.request != request || current.phase != EnvironmentRecoveryPhase.VERIFICATION) return@launch
                val remaining = ((current.readyAtNanos - nowNanos()).coerceAtLeast(0) + 999_999_999L) / 1_000_000_000L
                state.compareAndSet(current, current.copy(remainingSeconds = remaining.toInt()))
                if (remaining == 0L) return@launch
                delay(100)
            }
        }
    }

    fun confirmDeletion(request: Long) {
        val old = state.value
        if (old.request != request || old.phase != EnvironmentRecoveryPhase.VERIFICATION || nowNanos() < old.readyAtNanos) return
        if (!state.compareAndSet(old, old.copy(phase = EnvironmentRecoveryPhase.CLEARING))) return
        val failure = install.reserveDataReset(old.failureRequest)
        if (failure == null) {
            state.value = EnvironmentRecoveryState()
            return
        }
        scope.launch(Dispatchers.IO) {
            // Android owns the full deletion and process termination. A true return is acceptance,
            // not proof that deletion has completed; never signal success or try to restart here.
            val accepted = runCatching(clearApplicationData).getOrDefault(false)
            if (!accepted) {
                install.rejectDataReset(failure)
                state.update { if (it.request == request && it.phase == EnvironmentRecoveryPhase.CLEARING)
                    old.copy(phase = EnvironmentRecoveryPhase.FAILED) else it }
            }
        }
    }
}

internal fun RootfsInstallState.canRecover(failureRequest: Long): Boolean = !cacheUnavailable && request == failureRequest &&
    phase in setOf(RootfsInstallPhase.FAILED, RootfsInstallPhase.PREPARE_FAILED, RootfsInstallPhase.REFRESH_FAILED, RootfsInstallPhase.CANCELLED)
