package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider

/** The anchor is in the parent window's pixels. Size and offsets remain fixed during parent resize. */
class FileManagerPopupPosition(
    private val anchor: IntRect,
    private val rightOutsetPx: Int = 0,
    private val gapPx: Int = 0,
    private val extendRight: Boolean = false,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize) = IntOffset(
        if (extendRight) anchor.right + rightOutsetPx else anchor.right + rightOutsetPx - popupContentSize.width,
        anchor.top - gapPx - popupContentSize.height,
    )
}
