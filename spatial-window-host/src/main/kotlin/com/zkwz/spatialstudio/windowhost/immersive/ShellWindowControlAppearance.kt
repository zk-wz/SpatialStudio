package com.zkwz.spatialstudio.windowhost

/** Common palette and dimensions for Full Space window controls. */
internal object ShellWindowControlAppearance {
    const val plateRimScale = .62f
    const val plateShade = .08f
    const val cornerRadius = .018f
    const val cornerLeg = .017f
    const val cornerHalfStroke = .0011f
    const val clickedCornerAlpha = .58f
    val selectedColor get() = WorkspacePanelMaterial.clearGlassSelected
    val contentColor get() = WorkspacePanelMaterial.clearGlassRimLight.copy(alpha = 1f)
}
