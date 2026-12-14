package com.zkwz.spatialstudio.windowhost

/** Layout-induced Enter events must not reverse an exit animation or reopen a resized window. */
internal class SidePanelHoverGate {
    var targetOpen = false
        private set
    var clickExpanded = false
        private set
    var autoCollapseAt: Long? = null
        private set
    var lastAutoCollapseAt: Long? = null
        private set
    private var closing = false
    private var needsMotion = false
    private var settledAfter = Long.MIN_VALUE
    private var lastX: Float? = null
    private var lastCenteredY = 0f
    private var relocatedPosition = false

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
        if (!targetOpen || clickExpanded) return
        targetOpen = false
        closing = true
        needsMotion = true
        settledAfter = time
    }

    /** A deliberate click can reopen without pointer motion, but never interrupt a closing frame. */
    fun openByClick(time: Long): Boolean {
        if (closing || targetOpen || time <= settledAfter) return false
        clickExpanded = true
        autoCollapseAt = time + 5_000
        lastAutoCollapseAt = null
        needsMotion = false
        targetOpen = true
        return true
    }

    fun controlClicked(time: Long) {
        if (!clickExpanded) return
        autoCollapseAt = minOf(requireNotNull(autoCollapseAt), time + 1_000)
    }

    fun collapseIfDue(time: Long): Boolean {
        val deadline = autoCollapseAt ?: return false
        if (time < deadline) return false
        lastAutoCollapseAt = time
        clickExpanded = false
        autoCollapseAt = null
        exit(time)
        return true
    }

    /** Old hover coordinates and presses cannot survive a spatial relocation. */
    fun relocated(time: Long) {
        clickExpanded = false
        autoCollapseAt = null
        lastAutoCollapseAt = null
        relocatedPosition = true
        targetOpen = false
        closing = true
        needsMotion = true
        settledAfter = time
        lastX = null
        lastCenteredY = 0f
    }

    /** Called once the collapsed layout and its frame are ready, never on a timer. */
    fun collapsed(time: Long) {
        if (!closing) return
        closing = false
        settledAfter = time
        if (relocatedPosition) {
            lastX = null
            lastCenteredY = 0f
            relocatedPosition = false
        }
    }
}
