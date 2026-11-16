package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRowLanesTest {
    @Test fun lanePolicyIsAsymmetricAroundTheActiveRow() {
        assertEquals(2, ShellRowLanes.lane(2, 2)!!.index)
        assertEquals(1, ShellRowLanes.lane(1, 2)!!.index)
        assertNull(ShellRowLanes.lane(0, 2))
        assertNull(ShellRowLanes.lane(3, 2))
        assertNull(ShellRowLanes.lane(4, 2))
        assertNull(ShellRowLanes.lane(-1, 2))
    }

    @Test fun visibleRowsStayInsideTheTopologyBounds() {
        assertEquals(listOf(0), ShellRowLanes.visibleRows(5, 0).map { it.index })
        assertEquals(listOf(1, 2), ShellRowLanes.visibleRows(5, 2).map { it.index })
        assertEquals(listOf(3, 4), ShellRowLanes.visibleRows(5, 4).map { it.index })
        assertTrue(ShellRowLanes.visibleRows(0, 0).isEmpty())
        assertTrue(ShellRowLanes.visibleRows(3, -1).isEmpty())
        assertTrue(ShellRowLanes.visibleRows(3, 3).isEmpty())
    }

    @Test fun onlyOneRowFocusChangeQualifiesForARigidRowMotion() {
        val row = desktopRow(1, desktopColumn(1, desktopSlot(com.zkwz.spatialstudio.runtime.api.WindowId("row-focus"))))
        val before = desktopPlan(0, topology = tiledTopology(row, active = row.id, selected = null), windows = emptyMap())
        val after = before.copy(topology = before.topology.withViewports(
            listOf(row.copy(focusU = .7))))
        assertEquals(ShellRowFocusChange(row.id, 0.0, .7), shellRowFocusChange(before, after))
        assertNull("an applied drag already owns the presented trajectories",shellRowFocusChange(before,after,continuingPreview=true))
        val moved = after.copy(topology = after.topology.copy(activeRow = null))
        assertNull(shellRowFocusChange(before, moved))
    }

    @Test fun aSingleRowIsTheOnlyLane() {
        val lanes = ShellRowLanes.visibleRows(1, 0)
        assertEquals(1, lanes.size)
        assertEquals(0, lanes.single().index)
    }
}
