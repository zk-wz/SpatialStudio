package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * CONTENT_SCROLL is the two-finger touchpad transport's own content owner. It shares content
 * arbitration with clicks but can never be mistaken for the pressed pointer that produced a
 * click on the same target.
 */
internal enum class ShellInputOwner { CONTENT_LINUX, CONTENT_HOST, CONTENT_SCROLL, WINDOW_FRAME, MODEL_PLACEMENT }

/**
 * One physical operation has one owner, independently of which transport delivers later packets.
 *
 * A capture is leased. SDK transports can silently stop producing samples without ever sending
 * Up/Cancel; a lease keeps such a capture from owning the workspace forever. The lease is a
 * deliberately conservative safety bound on how long an operation may run **without any sample
 * belonging to it**, not a measurement of tracking loss: a user can hold still with no MOVE and
 * is still present. Only a packet that matches the captured owner/pointer/window (or an
 * explicitly verified transport event for that owner) refreshes the lease; unrelated hover or a
 * competing pointer never does.
 */
/**
 * Classifies one primary contact as a confirmed click. Only the same pointer, still pressed, with no
 * drag, scroll or cancel becomes a click; hover, keyboard focus and programmatic activation never do.
 * The tracker carries no layout or focus state, so it can be shared by the host and guest transports.
 */
internal class MemberClickTracker(private val slopM: Float = .012f) {
    private var owner: ShellInputOwner? = null
    private var window: WindowId? = null
    private var pointer = -1L
    private var startX = 0f
    private var startY = 0f
    private var moved = false

    /** Coordinates are window-local metres; one physical slop applies at every raster scale. */
    fun down(owner: ShellInputOwner, id: WindowId, pointer: Long, xM: Float, yM: Float) {
        this.owner = owner; this.window = id; this.pointer = pointer
        startX = xM; startY = yM; moved = false
    }

    fun move(owner: ShellInputOwner, pointer: Long, xM: Float, yM: Float, travelZ: Float = 0f): Boolean {
        if (this.owner != owner || this.pointer != pointer || window == null) return false
        val dx = xM - startX; val dy = yM - startY
        if (dx * dx + dy * dy + travelZ * travelZ > slopM * slopM) moved = true
        return moved
    }

    /** Only the contact that produced this press can be ended by it. */
    fun cancel(owner: ShellInputOwner, pointer: Long) {
        if (this.owner != owner || this.pointer != pointer) return
        clear()
    }

    /** Global terminals (source switch, pause, scene close) are the only owner-less cancel. */
    fun cancelAll() = clear()

    /** Returns the confirmed window once, then clears the contact. */
    fun up(owner: ShellInputOwner, pointer: Long): WindowId? {
        if (this.owner != owner || this.pointer != pointer) return null
        val id = window.takeIf { !moved }
        clear()
        return id
    }

    private fun clear() {
        owner = null; window = null; pointer = -1L; moved = false
    }
}

/**
 * One physical operation has one owner, independently of which transport delivers later packets.
 *
 * A capture is leased. SDK transports can silently stop producing samples without ever sending
 * Up/Cancel; a lease keeps such a capture from owning the workspace forever. The lease is a
 * deliberately conservative safety bound on how long an operation may run **without any sample
 * belonging to it**, not a measurement of tracking loss: a user can hold still with no MOVE and
 * is still present. Only a packet that matches the captured owner/pointer/window (or an
 * explicitly verified transport event for that owner) refreshes the lease; unrelated hover or a
 * competing pointer never does.
 */
internal class ShellInteraction(
    private val idleTimeoutNanos: Long = DEFAULT_IDLE_TIMEOUT_NANOS,
) {
    data class Capture(val owner: ShellInputOwner, val window: WindowId?, val pointer: Long, val widgetId: String? = null)

    var capture: Capture? = null
        private set

    private var refreshedNanos = 0L

    /**
     * Acquires the operation, or confirms that the same operation already owns it. Confirming an
     * already-held identical capture is itself an owned sample and therefore refreshes the lease.
     */
    fun begin(owner: ShellInputOwner, window: WindowId?, pointer: Long, nowNanos: Long = System.nanoTime(), widgetId: String? = null): Boolean {
        val held = capture
        if (held != null) {
            if (held.owner != owner || held.window != window || held.pointer != pointer || held.widgetId != widgetId) return false
            refreshedNanos = nowNanos
            return true
        }
        capture = Capture(owner, window, pointer, widgetId)
        refreshedNanos = nowNanos
        return true
    }

    /** Refreshes only this owner/window/pointer; pointer identity is never a timestamp. */
    fun refresh(owner: ShellInputOwner, window: WindowId?, pointer: Long, nowNanos: Long = System.nanoTime(), widgetId: String? = null): Boolean {
        val held = capture ?: return false
        if (held.owner != owner || held.window != window || held.pointer != pointer || held.widgetId != widgetId) return false
        refreshedNanos = nowNanos
        return true
    }

    /**
     * True once the operation has gone [idleTimeoutNanos] without any owned sample. The caller
     * must end the real operation (release buttons, cancel the drag, cancel the content view),
     * never only clear this bookkeeping.
     */
    fun expired(nowNanos: Long = System.nanoTime()): Boolean {
        capture ?: return false
        return nowNanos - refreshedNanos >= idleTimeoutNanos
    }

    fun finish(owner: ShellInputOwner) {
        if (capture?.owner == owner) clear()
    }

    /** Clears only this owner's capture for the given target; other transports stay untouched. */
    fun finish(owner: ShellInputOwner, window: WindowId?): Boolean {
        val held = capture ?: return false
        if (held.owner != owner || held.window != window) return false
        clear()
        return true
    }

    /** Pointer-precise terminal: a late packet of an older contact cannot end a newer capture. */
    fun finish(owner: ShellInputOwner, window: WindowId?, pointer: Long, widgetId: String? = null): Boolean {
        val held = capture ?: return false
        if (held.owner != owner || held.window != window || held.pointer != pointer || held.widgetId != widgetId) return false
        clear()
        return true
    }

    fun owns(owner: ShellInputOwner) = capture?.owner == owner

    fun cancel() = clear()

    private fun clear() {
        capture = null
        refreshedNanos = 0L
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_NANOS = 30_000_000_000L
    }
}
