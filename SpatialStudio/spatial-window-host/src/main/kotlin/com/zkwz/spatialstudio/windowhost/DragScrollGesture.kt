package com.zkwz.spatialstudio.windowhost

import kotlin.math.hypot

/** A spatial primary contact is either a deferred click or a continuous scroll, never both. */
internal class DragScrollGesture {
    enum class Channel { TOUCH, BUTTON }
    data class Stream(val device: Int, val channel: Channel, val downTime: Long)
    sealed interface Output {
        data class Click(val x: Float, val y: Float) : Output
        data class Scroll(val x: Float, val y: Float, val vertical: Float, val horizontal: Float) : Output
        data object Stop : Output
    }
    private data class Contact(
        val device: Int, val x: Float, val y: Float, val slop: Float,
        val streams: MutableSet<Stream>, var lastX: Float = x, var lastY: Float = y,
        var scrolling: Boolean = false, var ended: Boolean = false,
    )
    private var contact: Contact? = null
    // Keep canceled/finished tokens so a mirrored or late release cannot become a mouse release.
    private val retired = linkedSetOf<Stream>()

    fun owns(stream: Stream): Boolean = stream in retired || contact?.streams?.contains(stream) == true

    fun discard(stream: Stream) {
        retired.add(stream)
        while (retired.size > 32) retired.remove(retired.first())
    }

    fun begin(stream: Stream, x: Float, y: Float, slop: Float): List<Output> {
        val current = contact
        if (current != null && !current.ended && current.device == stream.device &&
            current.streams.none { it.channel == stream.channel && it != stream }) {
            current.streams.add(stream)
            return emptyList()
        }
        val result = cancel()
        retired.remove(stream)
        contact = Contact(stream.device, x, y, slop.coerceAtLeast(1f), mutableSetOf(stream))
        return result
    }

    fun move(stream: Stream, x: Float, y: Float): List<Output> {
        val current = contact?.takeIf { stream in it.streams && !it.ended } ?: return emptyList()
        if (!x.isFinite() || !y.isFinite()) return cancel()
        if (!current.scrolling && hypot(x - current.x, y - current.y) <= current.slop) return emptyList()
        current.scrolling = true
        val dx = current.lastX - x
        val dy = current.lastY - y
        current.lastX = x
        current.lastY = y
        return if (dx == 0f && dy == 0f) emptyList()
        else listOf(Output.Scroll(current.x, current.y, dy, dx))
    }

    fun end(stream: Stream, x: Float, y: Float): List<Output> {
        val current = contact?.takeIf { stream in it.streams && !it.ended } ?: return emptyList()
        // Swan may coalesce MOVE events; release can carry the only displaced coordinate.
        val result = move(stream, x, y).toMutableList()
        if (current.ended) return result
        result.add(if (current.scrolling) Output.Stop else Output.Click(current.x, current.y))
        retire(current)
        return result
    }

    /** Focus loss, mode changes, resize and cancellation never synthesize a click. */
    fun cancel(): List<Output> {
        val current = contact?.takeIf { !it.ended } ?: return emptyList()
        val result = if (current.scrolling) listOf(Output.Stop) else emptyList()
        retire(current)
        return result
    }

    private fun retire(current: Contact) {
        current.ended = true
        retired.addAll(current.streams)
        while (retired.size > 32) retired.remove(retired.first())
    }
}

/** Spatial contacts and explicit mouse primary interaction; touchpad finger contact is not a press. */
internal fun isDragScrollSource(kind: String?, touchFinger: Boolean, controller: Boolean, mouse: Boolean = false): Boolean {
    if (mouse) return true
    if (kind != null && kind != "NONE" && !kind.startsWith("RESERVED_")) {
        return HandInputPolicy.isHandRaw(kind) || kind.startsWith("HANDLE_") || kind.startsWith("GAZE_HANDLE_")
    }
    return touchFinger || controller
}

/** Centers visible side controls while preserving their independent circular hit areas. */
internal fun sideControlOffsets(sizes: List<Float>, gap: Float = 12f): List<Float> {
    if (sizes.isEmpty()) return emptyList()
    var y = -(sizes.sum() + gap * (sizes.size - 1)) / 2
    return sizes.map { size -> (y + size / 2).also { y += size + gap } }
}
