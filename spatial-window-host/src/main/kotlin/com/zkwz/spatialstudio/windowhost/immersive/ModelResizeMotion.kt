package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Clock-driven presentation; a deadline can report failure but can never certify a content frame. */
internal class ModelResizeMotion {
    enum class Phase { IDLE, FADING_OUT, PREVIEW, WAITING_FRAME, FADING_IN, FAILED }
    // Real first-frame callbacks may complete between display ticks. UI and input read this same
    // observable phase, so a desktop commit that goes straight to IDLE cannot leave a stale gate.
    var phase by mutableStateOf(Phase.IDLE); private set
    var alpha = 1f; private set
    var released = false; private set
    var ticket = 0L; private set
    private var since = 0L
    private var from = 1f
    /**
     * Desktop layout changes must keep the last committed content visible while the app prepares
     * the replacement frame. Fading the plane to zero starves guest frame callbacks and turns a
     * normal resize into a timeout; only direct user resize previews fade.
     */
    private var desktopHold = false
    val holdsCommittedFrame get() = desktopHold && busy
    /** A managed size draft previews only; its release must never commit a Guest request. */
    private var commitOnRelease = true
    val busy get() = phase != Phase.IDLE && phase != Phase.FAILED
    val canBegin get() = phase != Phase.WAITING_FRAME
    val needsCommit get() = released && phase == Phase.PREVIEW

    fun begin(now: Long, commitOnRelease: Boolean = true): Boolean {
        if (!canBegin) return false
        advance(now)
        desktopHold = false
        this.commitOnRelease = commitOnRelease
        ticket += 1; released = false; from = alpha; since = now; phase = Phase.FADING_OUT
        return true
    }
    /** Starts a desktop size transaction without blanking the currently committed content. */
    fun beginDesktop(now: Long): Boolean {
        if (!canBegin) return false
        advance(now)
        desktopHold = true
        commitOnRelease = true
        ticket += 1; released = false; from = alpha; since = now; phase = Phase.PREVIEW; alpha = 1f
        return true
    }
    fun release() { if (busy && commitOnRelease) released = true }
    /** Ends a visual-only draft: no frame is certified and no failure is reported. */
    fun endPreview(now: Long) {
        if (phase == Phase.IDLE) return
        released = false
        desktopHold = false
        commitOnRelease = true
        if (alpha < 1f) { phase = Phase.FADING_IN; since = now; from = alpha } else phase = Phase.IDLE
    }
    /** A failed/partial transaction may be reconciled by the repair path before its own timeout. */
    fun abandon() {
        if (phase == Phase.IDLE) return
        phase = Phase.FAILED
        alpha = 1f
        released = false
        desktopHold = false
    }
    fun commit(now: Long): Long {
        check(needsCommit)
        phase = Phase.WAITING_FRAME; since = now
        return ticket
    }
    fun frame(ticket: Long, now: Long): Boolean {
        if (this.ticket != ticket || (phase != Phase.WAITING_FRAME && phase != Phase.FAILED)) return false
        if (desktopHold) {
            desktopHold = false
            phase = Phase.IDLE
            alpha = 1f
            return true
        }
        phase = Phase.FADING_IN; since = now; alpha = 0f; from = 0f
        return true
    }
    fun shiftTime(delta: Long) { since += delta.coerceAtLeast(0) }
    fun advance(now: Long) {
        val elapsed = (now - since).coerceAtLeast(0)
        when (phase) {
            Phase.FADING_OUT -> {
                val t = (elapsed / 120_000_000f).coerceIn(0f, 1f)
                alpha = from * (1f - ease(t))
                if (t == 1f) { alpha = 0f; phase = Phase.PREVIEW }
            }
            Phase.FADING_IN -> {
                val t = (elapsed / 180_000_000f).coerceIn(0f, 1f)
                alpha = from + (1f - from) * ease(t)
                if (t == 1f) { alpha = 1f; phase = Phase.IDLE }
            }
            Phase.WAITING_FRAME -> if (elapsed >= 8_000_000_000L) {
                // Restore the last committed presentation, not readiness of the missing replacement.
                alpha = 1f
                desktopHold = false
                phase = Phase.FAILED
            }
            else -> Unit
        }
    }
    private fun ease(t: Float) = t * t * (3f - 2f * t)
}
