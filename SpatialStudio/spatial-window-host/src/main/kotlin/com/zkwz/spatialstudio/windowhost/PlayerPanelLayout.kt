package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider

internal val PLAYER_PANEL_WIDTH = 360.dp
internal val PLAYER_PANEL_HEIGHT = 400.dp
internal val PLAYER_PANEL_OUTSET = 24.dp
internal val PLAYER_PANEL_GAP = 12.dp
internal val PLAYER_CHROME_MARGIN = 12.dp

/** Physical right edge stays fixed; a short window lets the fixed panel extend above it. */
internal class PlayerPanelPositionProvider(
    private val outsetPx: Int,
    private val bottomClearancePx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset = IntOffset(
        anchorBounds.right + outsetPx - popupContentSize.width,
        anchorBounds.bottom - bottomClearancePx - popupContentSize.height,
    )
}
