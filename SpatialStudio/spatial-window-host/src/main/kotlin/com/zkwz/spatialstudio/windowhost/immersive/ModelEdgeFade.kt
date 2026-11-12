package com.zkwz.spatialstudio.windowhost

/**
 * One window-level outer-edge fade in content coordinates: [left] picks the edge and
 * [fraction] is the faded share of the width.
 *
 * Every surface that presents a window texture applies it at its final blit, never inside
 * application content: Compose-produced surfaces through [ModelMaskShader], Linux bodies
 * through the native `rounded_blit` pass. Both read the same value from [ModelWindow].
 */
internal data class ModelEdgeFade(val left: Boolean, val fraction: Float)
