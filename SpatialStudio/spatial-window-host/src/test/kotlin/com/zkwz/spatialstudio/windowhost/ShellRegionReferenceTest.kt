package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compile-only specifications; runtime validation is handed to the user. */
class ShellRegionReferenceTest {
    @Test fun rowSwitchResizeEmptyStateAndBendKeepTheSameControlAnchors() {
        val first = WindowId("first")
        val second = WindowId("second")
        val row = desktopRow(1, desktopColumn(1, desktopSlot(first)))
        val other = desktopRow(2, desktopColumn(2, desktopSlot(second)))
        val reference = ShellPose(Vector3(.2f, 1.6f, -9f), EulerAngles(4f, 12f, 0f).toQuat(), 4f)
        val plan = desktopPlan(0, topology = tiledTopology(row, other, active = row.id, selected = first),
            windows = mapOf(first to plannedWindow(first, reference), second to plannedWindow(second, reference)))
            .copy(reference = reference)
        val placement = shellRegionPlacement(plan, .075f, .72f)
        val switched = plan.copy(topology = plan.topology.copy(activeRow = other.id, selected = second),
            windows = mapOf(second to plannedWindow(second, ShellPose(Vector3(2f, 3f, -7f)),
                rect = ShellRect(.56, .28, 1.12, .32))),
            preferences = plan.preferences.copy(verticalBendDegrees = 20f))
        val empty = plan.copy(topology = tiledTopology(desktopRow(3), active = ShellWorkspaceId(3), selected = null),
            windows = emptyMap())
        assertEquals(placement, shellRegionPlacement(switched, .075f, .72f))
        assertEquals(placement, shellRegionPlacement(empty, .075f, .72f))
        assertEquals(reference, placement.pose)
        assertEquals(0f, placement.bar.x, 0f)
        assertEquals(DesktopTrackSize.SMALL, plan.preferences.trackSize)
        assertEquals(-.3945f, placement.bar.y, 1e-5f)
        assertTrue(placement.menu.y < placement.bar.y)
    }

    @Test fun explicitReferenceChangesMoveTheWholeRegionWithoutChangingLocalControls() {
        val plan = desktopPlan(0, topology = tiledTopology(desktopRow(1), active = ShellWorkspaceId(1), selected = null),
            windows = emptyMap())
        val reference = ShellPose(Vector3(0f, 1.6f, -15f), scale = 6f)
        val before = shellRegionPlacement(plan, .075f, .72f)
        val after = shellRegionPlacement(plan.copy(reference = reference), .075f, .72f)
        assertEquals(reference, after.pose)
        assertEquals(before.bar, after.bar)
        assertEquals(before.menu, after.menu)
    }

    @Test fun focusTaskChangesAndEmptyStateAlsoKeepTheModeAnchorFixed() {
        val id = WindowId("task-member")
        val task = desktopTask(1, desktopTaskMember(id))
        val plan = desktopPlan(0, topology = focusTopology(task, active = task.id, selected = id),
            windows = mapOf(id to plannedWindow(id, ShellPose(Vector3(1f, -2f, -9f)),
                rect = ShellRect(.2, -2.0, .8, .9))))
        val empty = plan.copy(windows = emptyMap())
        assertEquals(shellRegionPlacement(plan, .075f, .72f), shellRegionPlacement(empty, .075f, .72f))
    }
}
