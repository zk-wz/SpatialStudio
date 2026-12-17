package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

class ShellManagedDistanceTest {
    @Test fun centralFrameUsesTheOrdinaryWindowCurveInsteadOfPurePerspective() {
        val baseline = ModelWindowPlacement.DISTANCE_M
        val ordinary = ModelDistanceScale(baseline)
        for (distance in listOf(.9f, baseline, 3.5f, 9f)) {
            val frame = DesktopPreferences(distanceM = distance).centralReference(1.6f)
            assertEquals(-distance, frame.position.z, 0f)
            assertEquals(ordinary.factor(distance), frame.scale, 1e-5f)
        }
        val far = DesktopPreferences(distanceM = 9f).centralReference(1.6f)
        // Normalized apparent width falls by only about 5%, rather than to 1.75/9 of the original.
        assertEquals(4.8666667f, far.scale, 1e-5f)
        assertTrue(far.scale * baseline / 9f in .94f..1f)
    }

    @Test fun emptyControlsAndOccupiedContainerShareExactlyOneScale() {
        val near = DesktopPreferences(distanceM = 1.75f).centralReference(1.6f)
        val far = DesktopPreferences(distanceM = 9f).centralReference(1.6f)
        val plan = desktopPlan(0, topology = tiledTopology(desktopRow(1), active = ShellWorkspaceId(1), selected = null),
            windows = emptyMap())
        val a = shellRegionPlacement(plan.copy(reference = near), .075f, .72f)
        val b = shellRegionPlacement(plan.copy(reference = far), .075f, .72f)
        assertEquals(a.bar, b.bar)
        assertEquals(a.menu, b.menu)
        val nearOffset = a.pose.compose(ShellPose(a.menu)).position - a.pose.position
        val farOffset = b.pose.compose(ShellPose(b.menu)).position - b.pose.position
        assertEquals(nearOffset.y * far.scale, farOffset.y, 1e-5f)
        assertEquals(far.scale, b.pose.scale, 0f)
    }

    @Test fun changingDistanceKeepsGuestPixelsAndLogicalGridWhileScalingRealPresentation() {
        val id = WindowId("distance-member")
        val row = desktopRow(1, desktopColumn(1, desktopSlot(id), width = 28))
        val state = tiledTopology(row, active = row.id, selected = id)
        val facts = mapOf(id to desktopFact(id))
        fun plan(distance: Float): ShellDesktopPlan {
            val prefs = DesktopPreferences(distanceM = distance)
            val input = ShellLayoutInput(state, state, 0, facts, prefs.centralReference(1.6f), prefs)
            return (ShellTilingLayout().plan(input) as ShellPlanResult.Success).plan
        }
        val near = plan(1.75f)
        val far = plan(9f)
        val first = near.windows.getValue(id)
        val second = far.windows.getValue(id)
        assertEquals(first.size, second.size)
        assertEquals(first.rect, second.rect)
        assertEquals(near.topology.rows.single().columns.single().slot.widthCells,
            far.topology.rows.single().columns.single().slot.widthCells)
        for ((layout, member) in listOf(near to first, far to second)) {
            val bodyScale = member.pose!!.scale
            assertEquals(.65f * layout.reference.scale, bodyScale, 1e-5f)
            assertEquals(bodyScale, shellDesktopEnvelopePose(layout, member)!!.scale, 1e-5f)
        }
    }

    @Test fun curvedMemberStaysAtTheRequestedWorldDistanceAfterLocalProjection() {
        for (size in DesktopTrackSize.entries) {
            val prefs = DesktopPreferences(distanceM = 9f, trackSize = size)
            val frame = prefs.centralReference(1.6f)
            val band = ShellTrackLayout.layout(1, 0, prefs.trackLayoutDistanceM).single()
            val projected = ShellCurvedViewport(prefs).project(ShellRect(0.0, 0.0, 1.12, .88),
                1.16, 0.0, frame, band)!!
            val delta = projected.pose.position - Vector3(0f, 1.6f, 0f)
            assertEquals(9f, sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z), 1e-4f)
            val arc = 9.0 * kotlin.math.atan2(delta.x.toDouble(), -delta.z.toDouble())
            assertEquals(1.16 * projected.pose.scale, arc, 1e-5)
            assertEquals(frame.scale * size.scale, projected.pose.scale, 1e-5f)
        }
    }

    @Test fun freeHandoffUsesItsOwnRememberedCurveWithoutBorrowingTheContainerScale() {
        val id = WindowId("distance-free")
        val facts = mapOf(id to desktopFact(id))
        val prefs = DesktopPreferences(distanceM = 9f)
        val memory = ShellFreeLayoutMemory(480, 160, 400f, 2f, .75f)
        val result = ShellFreeLayout.plan(listOf(id), emptySet(), facts, mapOf(id to memory),
            prefs.centralReference(1.6f), prefs, reflow = true)
        assertTrue(result.rejected.isEmpty())
        val window = result.windows.getValue(id)
        assertEquals(ModelDistanceScale(2f, .75f).factor(ModelWindowPlacement.DISTANCE_M), window.pose!!.scale, 1e-5f)
        assertEquals(ShellContentSize(480, 160), window.size)
    }
}
