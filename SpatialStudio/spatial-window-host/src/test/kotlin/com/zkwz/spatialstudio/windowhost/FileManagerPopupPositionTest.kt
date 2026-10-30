package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.*
import org.junit.Assert.assertEquals
import org.junit.Test

class FileManagerPopupPositionTest {
    @Test fun videoPickerKeepsSizeAndButtonOffsetAcrossResize() {
        val size = IntSize(720, 800)
        val button = IntRect(1712, 868, 1792, 948)
        val movedButton = IntRect(912, 468, 992, 548)
        fun position(anchor: IntRect, window: IntSize) = FileManagerPopupPosition(anchor, 192, 24)
            .calculatePosition(IntRect.Zero, window, LayoutDirection.Ltr, size)
        val first = position(button, IntSize(1920, 1080))
        val second = position(movedButton, IntSize(1120, 680))
        assertEquals(IntOffset(1264, 44), first)
        assertEquals(IntOffset(first.x - 800, first.y - 400), second)
        assertEquals(-356, second.y) // Small parents must not move or shrink the child to fit.
    }
    @Test fun screenshotSaveFollowsActualToolbarButtonAndCanExtendBeyondParent() {
        val button = IntRect(700, 520, 800, 600)
        val actual = FileManagerPopupPosition(button, gapPx = 16, extendRight = true)
            .calculatePosition(IntRect(0, 0, 1200, 1120), IntSize(1200, 1120), LayoutDirection.Ltr, IntSize(720, 960))
        assertEquals(IntOffset(800, -456), actual)
    }
    @Test fun explicitPhysicalAnchorDoesNotMirrorWithUiLanguage() {
        val provider = FileManagerPopupPosition(IntRect(700, 520, 800, 600), 48, 24)
        val size = IntSize(720, 800)
        assertEquals(provider.calculatePosition(IntRect.Zero, size, LayoutDirection.Ltr, size),
            provider.calculatePosition(IntRect.Zero, size, LayoutDirection.Rtl, size))
    }
    @Test fun contextMenuUsesThePressPointRatherThanRowOrWindowEdges() {
        val provider = FileMenuPointPosition(IntOffset(685,377))
        assertEquals(IntOffset(685,377),provider.calculatePosition(IntRect(48,312,1152,392),IntSize(1200,1120),LayoutDirection.Ltr,IntSize(480,496)))
        assertEquals(IntOffset(685,377),provider.calculatePosition(IntRect.Zero,IntSize(800,600),LayoutDirection.Rtl,IntSize(480,496)))
    }

}
