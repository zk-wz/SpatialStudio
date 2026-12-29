package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Window-owned bounds survive Activity replacement and late Surface/focus callbacks. */
internal class LinuxWindowSizingState(sizing: LinuxWindowSizing) {
    private var natural = sizing.normalized()
    private var transientTarget: IntSize? = null
    /** Last logical size that really swapped a frame; null until the first real frame. */
    private var committed: IntSize? = null
    var temporaryRenderSize by mutableStateOf<IntSize?>(null)
        private set
    val committedDisplaySize get() = committed
    var renderSurfaceSize: IntSize? = null
    var pendingZoomPercent: Int? = null
    val zoom = WindowDisplayZoom()

    /** A new raster starts at the requested display size, not at the texture's pixel dimensions. */
    fun fixedDisplaySeed(pixels: IntSize, restoredPixels: IntSize?): IntSize {
        if (temporaryRenderSize != null) return pixels
        if (pixels == restoredPixels) committed?.let { return it }
        return IntSize(natural.width, natural.height)
    }

    fun displayPixels(pixels: IntSize): IntSize =
        IntSize((pixels.width * zoom.factor).roundToInt(), (pixels.height * zoom.factor).roundToInt())

    fun renderPixels(display: IntSize): IntSize =
        IntSize((display.width / zoom.factor).roundToInt(), (display.height / zoom.factor).roundToInt())

    fun displaySizing(value: LinuxWindowSizing): LinuxWindowSizing {
        if (zoom.percent == 0) return value
        fun scale(px: Int) = (px * zoom.factor).roundToInt()
        return value.copy(width = scale(value.width), height = scale(value.height),
            minWidth = scale(value.minWidth), minHeight = scale(value.minHeight),
            maxWidth = scale(value.maxWidth), maxHeight = scale(value.maxHeight))
    }

    val effective: LinuxWindowSizing
        get() = transientTarget?.let { natural.withTransientOverflow(it.width, it.height) } ?: natural

    /**
     * Cold restore uses the last really committed presentation, never a requested target or the
     * host-created Surface size. Constraints stay those currently reported by the app.
     */
    val restorable: LinuxWindowSizing
        get() = committed?.let { size ->
            natural.copy(
                width = size.width.coerceIn(natural.minWidth, natural.maxWidth),
                height = size.height.coerceIn(natural.minHeight, natural.maxHeight),
            )
        } ?: natural

    // The other space keeps its last committed size, never its temporary dialog extent.
    private var otherSpaceSize: IntSize? = null

    fun changeSpace() {
        val outgoing = committed
        committed = otherSpaceSize ?: outgoing
        otherSpaceSize = outgoing
        renderSurfaceSize = null
        if (transientTarget == null) natural = restorable
    }

    fun updateNatural(sizing: LinuxWindowSizing) {
        natural = sizing.normalized()
    }

    fun updateTemporaryRenderSize(size: IntSize?) {
        temporaryRenderSize = size
    }

    /** A real swap certified this logical target; only this updates the recovery baseline. */
    fun onPresentationCommitted(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        committed = IntSize(width, height)
    }

    fun requestResize(width: Int, height: Int, transientOverflow: Boolean) {
        val overflows = width !in natural.minWidth..natural.maxWidth ||
            height !in natural.minHeight..natural.maxHeight
        if (transientOverflow) transientTarget = if (overflows) IntSize(width, height) else null
        if (!transientOverflow || transientTarget == null) {
            natural = natural.copy(
                width = width.coerceIn(natural.minWidth, natural.maxWidth),
                height = height.coerceIn(natural.minHeight, natural.maxHeight),
            )
        }
    }

    fun onSurfaceSize(width: Int, height: Int) {
        // A stale smaller Surface is an observation, not cancellation of an explicit
        // child-containment request. Only a compositor resize restores natural bounds.
        if (transientTarget != null) return
        val w = width.coerceIn(natural.minWidth, natural.maxWidth)
        val h = height.coerceIn(natural.minHeight, natural.maxHeight)
        if (w != natural.width || h != natural.height) natural = natural.copy(width = w, height = h)
    }
}
