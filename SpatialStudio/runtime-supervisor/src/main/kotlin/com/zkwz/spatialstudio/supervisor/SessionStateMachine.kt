package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId

/** Session lifecycle states (persisted in supervisor-state.json). */
enum class SessionState { STOPPED, STARTING, RUNNING, STOPPING, FAILED }

/** One guest process launched through the session control socket. */
data class GuestProcess(
    val launchId: LaunchId,
    val guestPid: Int,
    val argv: List<String>,
)

/**
 * Pure transition table (no android.* dependencies; unit-testable).
 * Thread-confined to the supervisor's single-threaded state owner.
 */
class SessionStateMachine(initial: SessionState = SessionState.STOPPED) {
    var state: SessionState = initial
        private set

    var startupRecoveryComplete: Boolean = false
        private set

    /** Recovery is process-local and must never clear a newly owned session. */
    fun recoverStartup(hasOwnedProcess: Boolean): SessionState? {
        if (startupRecoveryComplete) return null
        startupRecoveryComplete = true
        if (hasOwnedProcess) return null
        return when (val previous = state) {
            SessionState.RUNNING, SessionState.STARTING, SessionState.STOPPING -> {
                state = SessionState.STOPPED
                previous
            }
            else -> null
        }
    }

    /** STOPPED/FAILED -> STARTING (returns true); anything else rejected. */
    fun onStartRequest(previousProcessAlive: Boolean = false): Boolean = if (previousProcessAlive) false else when (state) {
        SessionState.STOPPED, SessionState.FAILED -> {
            state = SessionState.STARTING
            true
        }
        else -> false
    }

    /** STARTING -> RUNNING. */
    fun onSessionStarted() {
        check(state == SessionState.STARTING) { "started in unexpected state $state" }
        state = SessionState.RUNNING
    }

    /** RUNNING/STARTING/FAILED -> STOPPING; a failed process still needs exit confirmation. */
    fun onStopRequest(): Boolean = when (state) {
        SessionState.RUNNING, SessionState.STARTING, SessionState.FAILED -> {
            state = SessionState.STOPPING
            true
        }
        else -> false
    }

    /** STOPPING/FAILED -> STOPPED (convergence after cleanup). */
    fun onStopped() {
        state = SessionState.STOPPED
    }

    /** any -> FAILED. */
    fun onFailure() {
        state = SessionState.FAILED
    }
}
