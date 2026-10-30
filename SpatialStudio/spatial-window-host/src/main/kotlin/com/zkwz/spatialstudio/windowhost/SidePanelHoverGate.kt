package com.zkwz.spatialstudio.windowhost

/** Layout-induced Enter events must not reverse an exit animation or reopen a resized window. */
internal class SidePanelHoverGate {
    var targetOpen = false
        private set
    private var closing = false
    private var needsMotion = false
    private var settledAfter = Long.MIN_VALUE
    private var lastX: Float? = null
    private var lastCenteredY = 0f

    /** Hover changes need their own history; touch-drag previousPosition is not a hover delta. */
    fun observePosition(x: Float, y: Float, height: Int): Boolean {
        val centeredY = y - height / 2f
        val moved = lastX != null && (lastX != x || lastCenteredY != centeredY)
        lastX = x
        lastCenteredY = centeredY
        return moved
    }

    fun enter(time: Long, overHandle: Boolean) {
        if (!closing && !needsMotion && overHandle && time > settledAfter) targetOpen = true
    }

    fun move(time: Long, moved: Boolean, insidePanel: Boolean, overHandle: Boolean) {
        if (targetOpen) {
            if (!insidePanel) exit(time)
        } else if (!closing && overHandle && (!needsMotion || moved) && time > settledAfter) {
            targetOpen = true
            needsMotion = false
        }
    }

    fun exit(time: Long) {
        if (!targetOpen) return
        targetOpen = false
        closing = true
        needsMotion = true
        settledAfter = time
    }

    /** Called once the collapsed layout and its frame are ready, never on a timer. */
    fun collapsed(time: Long) {
        if (!closing) return
        closing = false
        settledAfter = time
    }
}
