package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellResidencyTest {
    private val a = WindowId("resident-a")
    private val b = WindowId("resident-b")
    private val c = WindowId("resident-c")
    private val d = WindowId("resident-d")

    /** Models the real Host side: a physical present end-point set plus the window's hidden state. */
    private class HostEndpoints : ShellResidencyPort {
        val endpoints = LinkedHashSet<WindowId>()
        val hiddenIds = HashSet<WindowId>()
        val protection = HashMap<WindowId, Int>()
        override fun hidden(id: WindowId): Boolean = id in hiddenIds
        override fun protections(id: WindowId): Int = protection[id] ?: 0
        override fun restore(id: WindowId): Boolean { endpoints += id; return true }
        override fun park(id: WindowId): Boolean = endpoints.remove(id)
    }

    /** The next plan no longer names earlier minimized windows, exactly like a viewport-only plan. */
    private fun only(id: WindowId) = desktopPlan(1, topology = ShellDesktopSnapshot(),
        windows = mapOf(id to plannedWindow(id, pose = null, interactive = false)))

    private fun openAll(residency: ShellResidency, port: HostEndpoints, ids: List<WindowId>) {
        for (id in ids) { residency.opened(id); port.endpoints += id }
    }

    @Test fun aMovingFrameDoesNoParkingAndIdleFramesSpendAtMostOneSlot() {
        val port = HostEndpoints()
        val residency = ShellResidency(port)
        val ids = listOf(a, b, c, d)
        openAll(residency, port, ids)
        port.hiddenIds += ids
        residency.target(only(d))
        residency.tick(parkBudget = 0)
        assertEquals(ids.toSet(), port.endpoints)
        residency.tick(parkBudget = 1)
        assertEquals(setOf(b, c, d), port.endpoints)
        // The next queued endpoint becomes visible again before its cleanup slot is spent.
        port.hiddenIds.remove(b)
        residency.tick(parkBudget = 1)
        assertEquals(setOf(b, c, d), port.endpoints)
        assertEquals(ShellResidencyState.VISIBLE, residency.state(b))
    }

    @Test fun earlierMinimizationsAreParkedInsteadOfAccumulatingWarmEndpoints() {
        val port = HostEndpoints()
        val residency = ShellResidency(port)
        val ids = listOf(a, b, c, d)
        openAll(residency, port, ids)
        for (id in ids) {
            port.hiddenIds += id
            // Only the just-minimized window is in the new plan; a/b/c stop being named once passed.
            residency.target(only(id))
            residency.tick()
            val warm = residency.snapshot().filterValues { it.first == ShellResidencyState.WARM }.keys
            assertTrue("at most two ordinary hidden endpoints stay warm, not ${warm.size}", warm.size <= 2)
            for (hidden in port.hiddenIds) {
                assertNotEquals("a hidden endpoint never reports itself visible", ShellResidencyState.VISIBLE,
                    residency.state(hidden))
            }
        }
        // Only the two most recent minimizations keep a physical end-point; earlier ones really parked.
        assertEquals(setOf(c, d), port.endpoints)
        assertEquals(2, residency.residentCount)
        assertEquals(ShellResidencyState.PARKED, residency.state(a))
        assertEquals(ShellResidencyState.PARKED, residency.state(b))
        assertEquals(ShellResidencyState.WARM, residency.state(c))
        assertEquals(ShellResidencyState.WARM, residency.state(d))
        assertFalse(a in port.endpoints)
        assertFalse(b in port.endpoints)
    }

    @Test fun aProtectedHiddenEndpointParksOnlyAfterItsProtectionEnds() {
        val port = HostEndpoints()
        val residency = ShellResidency(port)
        val ids = listOf(a, b, c)
        openAll(residency, port, ids)
        port.hiddenIds += ids
        port.protection[a] = 1
        residency.target(only(c))
        residency.tick()
        // An active capture keeps its own end-point; it is warm, not parked and not closed.
        assertTrue(a in port.endpoints)
        assertEquals(ShellResidencyState.WARM, residency.state(a))
        assertEquals(1, residency.protection(a))
        assertEquals(setOf(a, b, c), port.endpoints)
        // The capture ends. No new plan and no business close arrives; the next frame may park it.
        port.protection.remove(a)
        residency.tick()
        assertFalse(a in port.endpoints)
        assertEquals(ShellResidencyState.PARKED, residency.state(a))
        assertEquals(0, residency.protection(a))
        assertEquals(setOf(b, c), port.endpoints)
        assertEquals(2, residency.residentCount)
    }
}
