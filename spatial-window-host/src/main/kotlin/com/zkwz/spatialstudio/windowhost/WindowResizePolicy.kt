package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

internal sealed interface WindowRenderResolution {
    data object FollowWindow : WindowRenderResolution
    data class Fixed(val pixels: IntSize) : WindowRenderResolution

    fun pixelsFor(display: IntSize): IntSize = when (this) {
        FollowWindow -> display
        is Fixed -> pixels
    }
}

/** Stable window properties. Only the content owner supplies a new aspect reference. */
internal data class WindowResizePolicy(
    val aspect: IntSize? = null,
    val resolution: WindowRenderResolution = WindowRenderResolution.FollowWindow,
) {
    /**
     * Project a drag onto the proportional resize direction, or fit content inside a layout slot.
     * The lower bound yields to the upper bound only when the aspect cannot satisfy both axes.
     */
    fun constrain(bounds: LinuxWindowSizing, width: Int, height: Int, drag: Boolean = false): IntSize {
        val ratio = aspect ?: return IntSize(
            width.coerceIn(bounds.minWidth, bounds.maxWidth), height.coerceIn(bounds.minHeight, bounds.maxHeight),
        )
        val w = ratio.width.toDouble()
        val h = ratio.height.toDouble()
        val maximum = minOf(bounds.maxWidth / w, bounds.maxHeight / h)
        val minimum = maxOf(bounds.minWidth / w, bounds.minHeight / h).coerceAtMost(maximum)
        if (width in bounds.minWidth..bounds.maxWidth && height in bounds.minHeight..bounds.maxHeight) {
            val rounded = ratio.scaled(if (w >= h) width / w else height / h)
            if (rounded.width == width && rounded.height == height) return rounded
        }
        val scale = if (drag) projectedSpanRatio(w, h, width.toDouble(), height.toDouble()) else minOf(width / w, height / h)
        return ratio.scaled(scale.coerceIn(minimum, maximum))
    }

    fun constrain(bounds: LinuxWindowSizing): LinuxWindowSizing {
        if (aspect == null) return bounds
        val size = constrain(bounds, bounds.width, bounds.height)
        // Very narrow or short content may reach the far-axis maximum before the near-axis minimum.
        return bounds.copy(width = size.width, height = size.height,
            minWidth = minOf(bounds.minWidth, size.width), minHeight = minOf(bounds.minHeight, size.height))
    }

    fun sharedReference(content: IntSize, edge: Int): IntSize {
        val bounds = LinuxWindowSizing(content.width, content.height).withTransparentEdge(edge).content
        return constrain(bounds, content.width, content.height)
    }

    fun sharedFrame(reference: IntSize, edge: Int): IntSize {
        val outer = reference.scaled(sharedFrameFactor(reference, edge))
        val bounds = LinuxWindowSizing(outer.width, outer.height).normalized()
        val proportional = constrain(bounds, outer.width, outer.height)
        // The native planar limits still apply to the container for extreme image shapes.
        return IntSize(proportional.width.coerceAtLeast(bounds.minWidth), proportional.height.coerceAtLeast(bounds.minHeight))
    }

    fun sharedContentRect(frame: IntSize, reference: IntSize, edge: Int): IntRect {
        if (frame.width == 0 || frame.height == 0) return IntRect.Zero
        val ratio = aspect ?: reference
        val content = ratio.scaled(minOf(frame.width.toDouble() / ratio.width,
            frame.height.toDouble() / ratio.height) / sharedFrameFactor(reference, edge))
        val left = (frame.width - content.width) / 2
        val top = (frame.height - content.height) / 2
        return IntRect(left, top, left + content.width, top + content.height)
    }

    private fun sharedFrameFactor(reference: IntSize, edge: Int): Double =
        1.0 + 2.0 * edge / minOf(reference.width, reference.height).coerceAtLeast(PICO_PLANAR_MIN_HEIGHT)

    companion object {
        val Default = WindowResizePolicy()
    }
}

/** Component of a requested span along its reference diagonal. Flat content has no depth. */
internal fun projectedSpanRatio(x: Double, y: Double, requestX: Double, requestY: Double,
    z: Double = 0.0, requestZ: Double = 0.0): Double =
    (requestX * x + requestY * y + requestZ * z) / (x * x + y * y + z * z)

internal fun IntSize.fitInside(width: Int, height: Int): IntSize =
    scaled(minOf(1.0, width.toDouble() / this.width, height.toDouble() / this.height))

private fun IntSize.scaled(scale: Double): IntSize =
    IntSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))

internal data class SharedLinuxSurfaceProjection(val backing: IntRect, val content: IntRect, val crop: IntRect)

/** Project a committed Linux body to the window while retaining the backing Surface pixel space. */
internal fun projectSharedLinuxSurface(
    buffer: IntSize, viewport: IntRect?, available: IntRect,
): SharedLinuxSurfaceProjection {
    val full = IntRect(0, 0, buffer.width, buffer.height)
    val crop = viewport?.intersect(full)?.takeUnless { it.isEmpty } ?: full
    val scale = minOf(available.width.toDouble() / crop.width, available.height.toDouble() / crop.height)
    val content = IntSize(crop.width, crop.height).scaled(scale)
    val left = available.left + (available.width - content.width) / 2
    val top = available.top + (available.height - content.height) / 2
    val backingLeft = left - (crop.left * scale).roundToInt()
    val backingTop = top - (crop.top * scale).roundToInt()
    val backing = buffer.scaled(scale)
    return SharedLinuxSurfaceProjection(
        IntRect(backingLeft, backingTop, backingLeft + backing.width, backingTop + backing.height),
        IntRect(left, top, left + content.width, top + content.height),
        crop,
    )
}
