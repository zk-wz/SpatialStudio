package com.zkwz.spatialstudio.windowhost

/** Contract: protocol/guest-drag-v1.md. Android carries no guest URI or document body. */
data class GuestDragRequest(val dragId: String, val sourceWindowId: String, val button: Int)

enum class GuestDragAction(val wireValue: Int) {
    MOTION(0), DROP(1), CANCEL(2), STARTED(3),
}

interface LinuxDragEndpoint {
    fun startGuestDrag(request: GuestDragRequest): Boolean
    fun updateGuestDragIcon(dragId: String, width: Int, height: Int, rgba: ByteArray)
    fun endGuestDrag(dragId: String)
}
