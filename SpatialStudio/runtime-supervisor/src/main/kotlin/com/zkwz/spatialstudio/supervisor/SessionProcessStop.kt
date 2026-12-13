package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ProcessStopResult { EXITED, FORCED, STILL_ALIVE, UNCONFIRMED }

/** Observe exit without blocking the supervisor actor or masking coroutine cancellation. */
internal suspend fun stopSessionProcess(
    process: Process,
    graceMs: Long,
    forceMs: Long,
    onForce: () -> Unit = {},
): ProcessStopResult {
    require(graceMs > 0 && forceMs > 0)
    return try {
        if (awaitExit(process, graceMs)) return ProcessStopResult.EXITED
        onForce()
        process.destroyForcibly()
        if (awaitExit(process, forceMs)) ProcessStopResult.FORCED else ProcessStopResult.STILL_ALIVE
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ProcessStopResult.UNCONFIRMED
    }
}

private suspend fun awaitExit(process: Process, timeoutMs: Long): Boolean {
    if (!process.isAlive) return true
    val observed = withTimeoutOrNull(timeoutMs) {
        while (process.isAlive) delay(25)
        true
    } ?: false
    // Exit at the deadline still counts, but an unobserved exit never does.
    return observed || !process.isAlive
}


/** Observation only; an unknown liveness result must not authorize cleanup. */
enum class SessionProcessObservation { NO_PROCESS, RUNNING, EXITED, UNKNOWN }

internal fun observeSessionProcess(process: Process?): SessionProcessObservation {
    if (process == null) return SessionProcessObservation.NO_PROCESS
    return try {
        if (process.isAlive) SessionProcessObservation.RUNNING else SessionProcessObservation.EXITED
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SessionProcessObservation.UNKNOWN
    }
}

/** The control socket can outlive the session process; observe the process independently. */
internal suspend fun watchSessionProcess(process: Process, onExit: (Int?) -> Unit) {
    while (observeSessionProcess(process) != SessionProcessObservation.EXITED) delay(250)
    onExit(runCatching { process.exitValue() }.getOrNull())
}
