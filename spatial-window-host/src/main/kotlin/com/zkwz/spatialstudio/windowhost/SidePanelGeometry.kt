package com.zkwz.spatialstudio.windowhost

/** Bounds of the compact companion subwindow and its collapsed edge handle, in dp. */
internal data class SidePanelGeometry(val width: Int, val height: Int, val handleWidth: Int, val handleHeight: Int) {
    val handleTop: Int get() = (height - handleHeight) / 2

}

internal fun sidePanelGeometry(buttonCount: Int): SidePanelGeometry {
    require(buttonCount > 0)
    return SidePanelGeometry(64, 16 + buttonCount * 48 + (buttonCount - 1) * 8, 24, 40)
}
