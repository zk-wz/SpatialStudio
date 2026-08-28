package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

private const val DEFAULT_VIDEO_WIDTH = 16
private const val DEFAULT_VIDEO_HEIGHT = 9

/** Fits video inside a window without cropping or changing its pixel aspect ratio. */
internal fun fitVideoSurface(
    containerWidth: Int,
    containerHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
): IntSize {
    if (containerWidth <= 0 || containerHeight <= 0) return IntSize.Zero
    val sourceWidth = videoWidth.takeIf { it > 0 } ?: DEFAULT_VIDEO_WIDTH
    val sourceHeight = videoHeight.takeIf { it > 0 } ?: DEFAULT_VIDEO_HEIGHT
    val containerAspect = containerWidth.toDouble() / containerHeight.toDouble()
    val videoAspect = sourceWidth.toDouble() / sourceHeight.toDouble()
    return if (containerAspect > videoAspect) {
        IntSize(
            width = (containerHeight * videoAspect).roundToInt().coerceIn(1, containerWidth),
            height = containerHeight,
        )
    } else {
        IntSize(
            width = containerWidth,
            height = (containerWidth / videoAspect).roundToInt().coerceIn(1, containerHeight),
        )
    }
}

/** Caps diagnostic bitmap memory while preserving the already-fitted view ratio. */
internal fun limitVideoCaptureSize(
    width: Int,
    height: Int,
    maxWidth: Int,
    maxHeight: Int,
): IntSize {
    if (width <= 0 || height <= 0 || maxWidth <= 0 || maxHeight <= 0) return IntSize.Zero
    if (width <= maxWidth && height <= maxHeight) return IntSize(width, height)
    return fitVideoSurface(maxWidth, maxHeight, width, height)
}
