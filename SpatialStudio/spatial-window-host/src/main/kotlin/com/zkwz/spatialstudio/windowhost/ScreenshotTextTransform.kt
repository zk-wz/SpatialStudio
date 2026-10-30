package com.zkwz.spatialstudio.windowhost

import kotlin.math.atan2
import kotlin.math.sqrt

internal enum class ScreenshotTextHandle { MOVE, SCALE, ROTATE }
internal data class ScreenshotTextTransform(val scale: Float, val rotation: Float)

/** One-pointer continuous transform around the text's own center, without angle snapping. */
internal fun screenshotTextTransform(initial: ScreenshotTextTransform, handle: ScreenshotTextHandle,
    centerX: Float, centerY: Float, startX: Float, startY: Float, x: Float, y: Float): ScreenshotTextTransform {
    if (!listOf(centerX,centerY,startX,startY,x,y,initial.scale,initial.rotation).all { it.isFinite() }) return initial
    val initialRadius = sqrt((startX-centerX)*(startX-centerX) + (startY-centerY)*(startY-centerY))
    if (initialRadius < 1f) return initial
    return when(handle) {
        ScreenshotTextHandle.SCALE -> initial.copy(scale = (initial.scale * sqrt((x-centerX)*(x-centerX) + (y-centerY)*(y-centerY)) / initialRadius).coerceIn(0.2f,8f))
        ScreenshotTextHandle.ROTATE -> {
            var angle = Math.toDegrees((atan2(y-centerY,x-centerX) - atan2(startY-centerY,startX-centerX)).toDouble()).toFloat()
            if (angle > 180f) angle -= 360f
            if (angle < -180f) angle += 360f
            initial.copy(rotation = (initial.rotation + angle) % 360f)
        }
        ScreenshotTextHandle.MOVE -> initial
    }
}
