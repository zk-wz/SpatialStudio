package com.zkwz.spatialstudio.windowhost

/** Parent-window pixels; the panel can extend beyond any parent edge. */
internal data class ScreenshotPanelPlacement(val left: Int, val top: Int, val width: Int, val height: Int)

internal object ScreenshotToolbarSize {
    const val BUTTON_DP = 36
    const val ROW_DP = 40
    const val WIDTH_DP = 492
    const val OVERHANG_DP = 48
}

internal fun screenshotSizeBadgePlacement(crop: ScreenshotCrop, originX: Int, originY: Int,
    density: Float, width: Int, height: Int): ScreenshotPanelPlacement =
    ScreenshotPanelPlacement(originX + crop.left, originY + crop.top - height - (16 * density).toInt(), width, height)

internal fun screenshotTooltipPlacement(button: ScreenshotPanelPlacement, density: Float,
    width: Int, height: Int): ScreenshotPanelPlacement = ScreenshotPanelPlacement(
    button.left + (button.width-width)/2, button.top-height-(4*density).toInt(), width, height)

internal fun screenshotPanelPlacement(crop: ScreenshotCrop, originX: Int, originY: Int,
    density: Float, drawing: Boolean): ScreenshotPanelPlacement {
    require(density.isFinite() && density > 0)
    fun px(dp: Int) = (dp * density).toInt()
    val width = px(ScreenshotToolbarSize.WIDTH_DP)
    val left = originX + crop.left - px(ScreenshotToolbarSize.OVERHANG_DP)
    return ScreenshotPanelPlacement(left, originY + crop.bottom + px(8), width,
        px(8 + ScreenshotToolbarSize.ROW_DP * (if (drawing) 2 else 1)))
}
