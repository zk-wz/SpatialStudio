package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.*
import org.junit.Assert.assertEquals
import org.junit.Test

class FileSelectionPositionTest {
    @Test fun actionBarOverlapsVisibleContentBySixtyPercentAndStaysCenteredAfterResize() {
        val position = FileSelectionPosition(24)
        for ((parent, child, expected) in listOf(
            Triple(IntRect(0, 0, 1200, 1120), IntSize(424, 112), IntOffset(388, 1029)),
            Triple(IntRect(0, 0, 1600, 1280), IntSize(424, 112), IntOffset(588, 1189)),
            Triple(IntRect(0, 0, 1200, 1120), IntSize(112, 112), IntOffset(544, 1029)),
        )) {
            assertEquals(expected, position.calculatePosition(parent, IntSize(parent.width,parent.height), LayoutDirection.Ltr, child))
            assertEquals(expected, position.calculatePosition(parent, IntSize(parent.width,parent.height), LayoutDirection.Rtl, child))
            assertEquals(67, parent.bottom - 24 - expected.y)
        }
    }
}
