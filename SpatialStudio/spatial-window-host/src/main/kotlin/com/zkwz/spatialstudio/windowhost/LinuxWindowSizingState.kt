package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize

/** Window-owned bounds survive Activity replacement and late Surface/focus callbacks. */
internal class LinuxWindowSizingState(sizing: LinuxWindowSizing) {
    private var natural = sizing.normalized()
    private var transientTarget: IntSize? = null

    val effective: LinuxWindowSizing
        get() = transientTarget?.let { natural.withTransientOverflow(it.width, it.height) } ?: natural

    fun updateNatural(sizing: LinuxWindowSizing) {
        natural = sizing.normalized()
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
        if (transientTarget == null) natural = natural.copy(
            width = width.coerceIn(natural.minWidth, natural.maxWidth),
            height = height.coerceIn(natural.minHeight, natural.maxHeight),
        )
    }
}
