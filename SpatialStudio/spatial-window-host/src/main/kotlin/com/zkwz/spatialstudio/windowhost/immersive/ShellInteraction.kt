package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * CONTENT_SCROLL is the two-finger touchpad transport's own content owner. It shares content
 * arbitration with clicks but can never be mistaken for the pressed pointer that produced a
 * click on the same target.
 */
internal enum class ShellInputOwner { CONTENT_LINUX, CONTENT_HOST, CONTENT_SCROLL, WINDOW_FRAME, REGION_FRAME }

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
    data class Capture(val owner: ShellInputOwner, val window: WindowId?, val pointer: Long)

    var capture: Capture? = null
        private set

    private var refreshedNanos = 0L

    /**
     * Acquires the operation, or confirms that the same operation already owns it. Confirming an
     * already-held identical capture is itself an owned sample and therefore refreshes the lease.
     */
    fun begin(owner: ShellInputOwner, window: WindowId?, pointer: Long, nowNanos: Long = System.nanoTime()): Boolean {
        val held = capture
        if (held != null) {
            if (held.owner != owner || held.window != window || held.pointer != pointer) return false
            refreshedNanos = nowNanos
            return true
        }
        capture = Capture(owner, window, pointer)
        refreshedNanos = nowNanos
        return true
    }

    /** Refreshes only this owner/window/pointer; pointer identity is never a timestamp. */
    fun refresh(owner: ShellInputOwner, window: WindowId?, pointer: Long, nowNanos: Long = System.nanoTime()): Boolean {
        val held = capture ?: return false
        if (held.owner != owner || held.window != window || held.pointer != pointer) return false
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
