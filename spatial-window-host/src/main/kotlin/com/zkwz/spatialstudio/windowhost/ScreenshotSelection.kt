package com.zkwz.spatialstudio.windowhost

import kotlin.math.ceil
import kotlin.math.floor

internal data class ScreenshotCrop(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right get() = left + width
    val bottom get() = top + height
    val area get() = width.toLong() * height
    fun contains(x: Float, y: Float) = x >= left && y >= top && x < right && y < bottom
}

/** Smallest visible rectangle first; full-window fallback is always available. */
internal fun screenshotTarget(candidates: List<ScreenshotCrop>, x: Float, y: Float, level: Int = 0): ScreenshotCrop? =
    candidates.filter { it.contains(x, y) }.distinct().sortedBy { it.area }
        .let { it.getOrNull(level.coerceIn(0, (it.size - 1).coerceAtLeast(0))) }

/** Android MotionEvent actions: one primary gesture across touch and generic mouse deliveries. */
internal class ScreenshotPointer {
    var isDown = false
        private set

    fun normalize(action: Int, actionButton: Int): Int? = when (action) {
        0 -> down()
        1 -> up()
        3 -> { reset(); 3 }
        7 -> if (isDown) 2 else 7
        11 -> if (actionButton == 1) down() else null
        12 -> if (actionButton == 1) up() else null
        else -> action
    }

    private fun down(): Int? = if (isDown) null else { isDown = true; 0 }
    private fun up(): Int? = if (!isDown) null else { isDown = false; 1 }
    fun reset() { isDown = false }
}

internal fun screenshotCrop(x1: Float, y1: Float, x2: Float, y2: Float, width: Int, height: Int): ScreenshotCrop? {
    if (width <= 0 || height <= 0 || !listOf(x1, y1, x2, y2).all { it.isFinite() }) return null
    val left = floor(minOf(x1, x2)).toInt().coerceIn(0, width)
    val top = floor(minOf(y1, y2)).toInt().coerceIn(0, height)
    val right = ceil(maxOf(x1, x2)).toInt().coerceIn(0, width)
    val bottom = ceil(maxOf(y1, y2)).toInt().coerceIn(0, height)
    return if (right > left && bottom > top) ScreenshotCrop(left, top, right - left, bottom - top) else null
}

internal enum class ScreenshotHandle(val horizontal: Int, val vertical: Int) {
    TOP_LEFT(-1,-1), TOP(0,-1), TOP_RIGHT(1,-1), RIGHT(1,0), BOTTOM_RIGHT(1,1), BOTTOM(0,1), BOTTOM_LEFT(-1,1), LEFT(-1,0), MOVE(0,0)
}

/** Resize from the gesture's original rectangle; clipping never shifts an untouched edge. */
internal fun screenshotResize(original: ScreenshotCrop, handle: ScreenshotHandle, dx: Int, dy: Int, width: Int, height: Int, minimum: Int = 16): ScreenshotCrop {
    if (handle == ScreenshotHandle.MOVE) return original.copy(
        left = (original.left + dx).coerceIn(0, width - original.width),
        top = (original.top + dy).coerceIn(0, height - original.height))
    val minW = minimum.coerceAtMost(original.width)
    val minH = minimum.coerceAtMost(original.height)
    val left = if (handle.horizontal < 0) (original.left + dx).coerceIn(0, original.right - minW) else original.left
    val right = if (handle.horizontal > 0) (original.right + dx).coerceIn(original.left + minW, width) else original.right
    val top = if (handle.vertical < 0) (original.top + dy).coerceIn(0, original.bottom - minH) else original.top
    val bottom = if (handle.vertical > 0) (original.bottom + dy).coerceIn(original.top + minH, height) else original.bottom
    return ScreenshotCrop(left, top, right - left, bottom - top)
}

/** Hit the visible square handles first, then the thin edges between them. */
internal fun screenshotHandleAt(crop: ScreenshotCrop, x: Float, y: Float, radius: Float, edgeRadius: Float = 0f): ScreenshotHandle? {
    if (!x.isFinite() || !y.isFinite()) return null
    val handle = ScreenshotHandle.entries.filter { it != ScreenshotHandle.MOVE }.mapNotNull { handle ->
        val hx = when(handle.horizontal) { -1 -> crop.left.toFloat(); 1 -> crop.right.toFloat(); else -> crop.left + crop.width / 2f }
        val hy = when(handle.vertical) { -1 -> crop.top.toFloat(); 1 -> crop.bottom.toFloat(); else -> crop.top + crop.height / 2f }
        val dx = kotlin.math.abs(x-hx); val dy = kotlin.math.abs(y-hy)
        if (dx <= radius && dy <= radius) handle to (dx*dx+dy*dy) else null
    }.minByOrNull { it.second }?.first
    if (handle != null) return handle
    if (edgeRadius <= 0 || x < crop.left-edgeRadius || x > crop.right+edgeRadius ||
        y < crop.top-edgeRadius || y > crop.bottom+edgeRadius) return null
    return listOf(ScreenshotHandle.LEFT to kotlin.math.abs(x-crop.left), ScreenshotHandle.RIGHT to kotlin.math.abs(x-crop.right),
        ScreenshotHandle.TOP to kotlin.math.abs(y-crop.top), ScreenshotHandle.BOTTOM to kotlin.math.abs(y-crop.bottom))
        .filter { it.second <= edgeRadius }.minByOrNull { it.second }?.first
}
