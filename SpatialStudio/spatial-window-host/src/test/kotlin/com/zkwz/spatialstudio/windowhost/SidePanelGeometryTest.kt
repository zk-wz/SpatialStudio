package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class SidePanelGeometryTest {
    @Test fun collapsedHandleAndAllEnabledButtonsFitInOneCompactPanel() {
        val expectedHeights = listOf(64, 120, 176, 232, 288, 344)
        for ((index, height) in expectedHeights.withIndex()) {
            val count = index + 1
            val geometry = sidePanelGeometry(count)
            assertEquals(64, geometry.width)
            assertEquals(height, geometry.height)
            assertEquals(40, geometry.handleHeight)
            assertEquals(24, geometry.handleWidth)
            assertEquals(geometry.height, geometry.handleTop * 2 + geometry.handleHeight)
        }
    }
    @Test(expected = IllegalArgumentException::class)
    fun emptySidePanelIsStillInvalid() {
        sidePanelGeometry(0)
    }
}
