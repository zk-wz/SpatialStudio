package com.zkwz.spatialstudio.windowhost

internal enum class ModelHorizontalEdge { LEFT, RIGHT }
internal enum class ModelVerticalEdge { TOP, BOTTOM }

/**
 * One window-level outer-edge fade in content coordinates. Horizontal and vertical edges can be
 * active together (a second column on a neighbouring row); [fraction] is the faded share of the
 * relevant axis. Every surface that presents a window texture applies the same value at its final
 * blit: Compose bodies through [ModelMaskShader], Linux bodies through the native `rounded_blit`.
 */
internal data class ModelEdgeFade(
    val horizontal: ModelHorizontalEdge? = null,
    val vertical: ModelVerticalEdge? = null,
    val fraction: Float = .5f,
)
