package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerPanelLayoutTest {
    @Test fun resizeKeepsTheSameRightOutsetAndLeavesTheMeasuredControlsClear() {
        val provider = PlayerPanelPositionProvider(outsetPx = 48, bottomClearancePx = 240)
        val panel = IntSize(720, 800)
        for (main in listOf(IntRect(0, 0, 1968, 1128), IntRect(100, 200, 788, 608))) {
            val p = provider.calculatePosition(main, IntSize(main.right, main.bottom), LayoutDirection.Ltr, panel)
            assertEquals(48, p.x + panel.width - main.right)
            assertEquals(240, main.bottom - p.y - panel.height)
        }
    }

    @Test fun theRequestedPhysicalRightSideDoesNotFlipWithTextDirection() {
        val provider = PlayerPanelPositionProvider(48, 240)
        val main = IntRect(0, 0, 688, 408)
        val panel = IntSize(720, 800)
        assertEquals(provider.calculatePosition(main, main.size, LayoutDirection.Ltr, panel),
            provider.calculatePosition(main, main.size, LayoutDirection.Rtl, panel))
    }
}
