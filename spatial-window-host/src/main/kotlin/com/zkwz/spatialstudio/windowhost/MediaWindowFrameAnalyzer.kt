package com.zkwz.spatialstudio.windowhost

import kotlin.math.roundToInt

internal data class MediaWindowFrameAlpha(
    val outerCornerAlpha: List<Int>,
    val contentCornerAlpha: List<Int>,
    val contentInteriorAlpha: List<Int>,
) {
    val outerFrameTransparent: Boolean
        get() = outerCornerAlpha.all { it <= TRANSPARENT_ALPHA_MAX }

    val contentCornersTransparent: Boolean
        get() = contentCornerAlpha.all { it <= TRANSPARENT_ALPHA_MAX }

    val contentInteriorOpaque: Boolean
        get() = contentInteriorAlpha.all { it >= OPAQUE_ALPHA_MIN }

    val pass: Boolean
        get() = outerFrameTransparent && contentCornersTransparent

    private companion object {
        const val TRANSPARENT_ALPHA_MAX = 64
        const val OPAQUE_ALPHA_MIN = 224
    }
}

/**
 * Samples the Android View tree separately from the decoder texture. This verifies that the
 * transparent carrier frame and four content cutouts survive normal View composition; it does
 * not claim to capture the PICO Shared Space final composition.
 */
internal fun analyzeMediaWindowFrameAlpha(
    pixels: IntArray,
    bitmapWidth: Int,
    bitmapHeight: Int,
    sourceWidth: Int,
    sourceHeight: Int,
    transparentEdgePx: Int,
    contentCornerRadiusPx: Int,
): MediaWindowFrameAlpha {
    require(bitmapWidth > 0 && bitmapHeight > 0)
    require(sourceWidth > 0 && sourceHeight > 0)
    require(pixels.size == bitmapWidth * bitmapHeight)

    fun scaleX(value: Int): Int =
        (value.toDouble() * bitmapWidth / sourceWidth).roundToInt().coerceIn(0, bitmapWidth - 1)
    fun scaleY(value: Int): Int =
        (value.toDouble() * bitmapHeight / sourceHeight).roundToInt().coerceIn(0, bitmapHeight - 1)
    fun alphaAt(x: Int, y: Int): Int =
        pixels[y.coerceIn(0, bitmapHeight - 1) * bitmapWidth + x.coerceIn(0, bitmapWidth - 1)] ushr 24

    val edgeX = scaleX(transparentEdgePx)
    val edgeY = scaleY(transparentEdgePx)
    val radiusX = (scaleX(transparentEdgePx + contentCornerRadiusPx) - edgeX).coerceAtLeast(1)
    val radiusY = (scaleY(transparentEdgePx + contentCornerRadiusPx) - edgeY).coerceAtLeast(1)
    val cornerOffsetX = (radiusX / 8).coerceAtLeast(1)
    val cornerOffsetY = (radiusY / 8).coerceAtLeast(1)
    val contentRight = (bitmapWidth - 1 - edgeX).coerceAtLeast(edgeX)
    val contentBottom = (bitmapHeight - 1 - edgeY).coerceAtLeast(edgeY)

    val outer = listOf(
        alphaAt(0, 0),
        alphaAt(bitmapWidth - 1, 0),
        alphaAt(0, bitmapHeight - 1),
        alphaAt(bitmapWidth - 1, bitmapHeight - 1),
    )
    val cutout = if (contentCornerRadiusPx > 0) {
        listOf(
            alphaAt(edgeX + cornerOffsetX, edgeY + cornerOffsetY),
            alphaAt(contentRight - cornerOffsetX, edgeY + cornerOffsetY),
            alphaAt(edgeX + cornerOffsetX, contentBottom - cornerOffsetY),
            alphaAt(contentRight - cornerOffsetX, contentBottom - cornerOffsetY),
        )
    } else {
        emptyList()
    }
    val interior = listOf(
        alphaAt(edgeX + radiusX, edgeY + radiusY),
        alphaAt(contentRight - radiusX, edgeY + radiusY),
        alphaAt(edgeX + radiusX, contentBottom - radiusY),
        alphaAt(contentRight - radiusX, contentBottom - radiusY),
    )
    return MediaWindowFrameAlpha(outer, cutout, interior)
}
