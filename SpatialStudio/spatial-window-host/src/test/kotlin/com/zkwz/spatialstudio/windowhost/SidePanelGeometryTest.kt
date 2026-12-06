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
    @Test fun sideStatusDwellTracksButtonsRatherThanPaddingAndResetsOnTargetChange() {
        val items=listOf(SideControlHintItem("keyboard",1,false),SideControlHintItem("snap",2,true))
        assertNull(sideHintTarget("panel",items,3f,32f))
        assertNull(sideHintTarget("panel",items,32f,58f))
        val keyboard=checkNotNull(sideHintTarget("panel",items,32f,32f))
        val snap=checkNotNull(sideHintTarget("panel",items,32f,88f))
        val dwell=SideControlHintDwell()
        assertNull(dwell.update(keyboard,0L))
        assertNull(dwell.update(keyboard,1_499_000_000L))
        assertEquals(keyboard,dwell.update(keyboard,1_500_000_000L))
        val enabledKeyboard=keyboard.copy(item=keyboard.item.copy(active=true))
        assertEquals(enabledKeyboard,dwell.update(enabledKeyboard,1_600_000_000L))
        assertNull(dwell.update(snap,1_700_000_000L))
        assertEquals(snap,dwell.update(snap,3_200_000_000L))
        assertNull(dwell.update(null,3_300_000_000L))
        assertNull(dwell.update(snap,3_400_000_000L))
    }
}
