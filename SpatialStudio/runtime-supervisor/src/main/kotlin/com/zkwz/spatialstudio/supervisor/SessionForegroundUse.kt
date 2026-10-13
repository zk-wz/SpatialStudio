package com.zkwz.spatialstudio.supervisor

/** Actor-confined ownership; failed or uncertain process exit retains the request. */
internal class SessionForegroundUse(
    private val start: () -> Unit,
    private val stop: () -> Unit,
) {
    private var requested = false

    fun acquire() {
        if (requested) return
        start()
        requested = true
    }

    fun releaseIfExited(observation: SessionProcessObservation) {
        if (!requested || observation !in setOf(SessionProcessObservation.NO_PROCESS, SessionProcessObservation.EXITED)) return
        stop()
        requested = false
    }
}
