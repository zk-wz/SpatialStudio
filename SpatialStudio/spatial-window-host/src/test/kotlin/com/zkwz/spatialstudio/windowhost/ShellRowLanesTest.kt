package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRowLanesTest {
    @Test fun lanePolicyIsAsymmetricAroundTheActiveRow() {
        assertEquals(2, ShellRowLanes.lane(2, 2)!!.index)
        assertFalse(ShellRowLanes.lane(2, 2)!!.faded)
        assertFalse(ShellRowLanes.lane(1, 2)!!.faded)
        assertTrue(ShellRowLanes.lane(0, 2)!!.faded)
        assertTrue(ShellRowLanes.lane(3, 2)!!.faded)
        assertNull(ShellRowLanes.lane(4, 2))
        assertNull(ShellRowLanes.lane(-1, 2))
    }

    @Test fun visibleRowsStayInsideTheTopologyBounds() {
        assertEquals(listOf(0, 1), ShellRowLanes.visibleRows(5, 0).map { it.index })
        assertEquals(listOf(0, 1, 2, 3), ShellRowLanes.visibleRows(5, 2).map { it.index })
        assertEquals(listOf(2, 3, 4), ShellRowLanes.visibleRows(5, 4).map { it.index })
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
        val moved = after.copy(topology = after.topology.copy(activeRow = null))
        assertNull(shellRowFocusChange(before, moved))
    }

    @Test fun aSingleRowIsTheOnlyLane() {
        val lanes = ShellRowLanes.visibleRows(1, 0)
        assertEquals(1, lanes.size)
        assertEquals(0, lanes.single().index)
        assertFalse(lanes.single().faded)
    }
}
