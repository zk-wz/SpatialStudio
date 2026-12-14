package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.windowhost.GuestDragRequest

/** One Wayland seat, one drag; lifecycle transitions are matched by stable token. */
internal class GuestDragState {
    private var request: GuestDragRequest? = null
    private var terminalForwarded = false
    private var targetWindow: String? = null

    @Synchronized fun begin(next: GuestDragRequest): Boolean {
        if (request != null) return false
        request = next
        terminalForwarded = false
        targetWindow = null
        return true
    }

    @Synchronized fun current(): GuestDragRequest? = request
    @Synchronized fun matches(id: String): Boolean = request?.dragId == id && !terminalForwarded
    @Synchronized fun protectsButtons(windowId: String): Boolean = request?.sourceWindowId == windowId
    @Synchronized fun setTarget(id: String, windowId: String?) {
        if (matches(id)) targetWindow = windowId
    }
    @Synchronized fun usesWindow(windowId: String): Boolean =
        request?.sourceWindowId == windowId || (request != null && targetWindow == windowId)

    /** Android ENDED/result and repeated Activity callbacks cannot overwrite a forwarded drop. */
    @Synchronized fun claimTerminal(id: String): Boolean {
        if (!matches(id)) return false
        terminalForwarded = true
        return true
    }

    @Synchronized fun finish(id: String): GuestDragRequest? {
        if (request?.dragId != id) return null
        return clear()
    }

    @Synchronized fun clear(): GuestDragRequest? {
        val old = request
        request = null
        terminalForwarded = false
        targetWindow = null
        return old
    }
}
