package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellTiledDragTargetTest {
    private val a = WindowId("drag-a")
    private val b = WindowId("drag-b")
    private val c = WindowId("drag-c")

    private fun planFor(vararg columns: ShellColumn): ShellDesktopPlan {
        val ids = columns.flatMap { column -> column.members.map { it.id } }
        val facts = ids.associateWith { desktopFact(it) }
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED)
            .withTopology(rows = listOf(ShellDesktopRow(ShellWorkspaceId(1), columns.toList())))
            .copy(activeRow = ShellWorkspaceId(1))
        val result = ShellTilingLayout().plan(ShellLayoutInput(snapshot, snapshot, 0, facts,
            ShellPose(Vector3.ZERO), DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f)))
        return (result as ShellPlanResult.Success).plan
    }

    private fun arcOf(plan: ShellDesktopPlan, id: WindowId): Double {
        val row = plan.topology.rows.single()
        val geometry = plan.tiledGeometry!!.rows.getValue(row.id)
        return geometry.arcs[geometry.positions.getValue(id)]
    }

    private fun drop(plan: ShellDesktopPlan, dragged: WindowId, arc: Double,
        previous: ShellTiledDrop? = null, canStack: Boolean = true) =
        ShellTiledDragTarget.destination(plan.topology.rows.single(), plan, dragged, arc,
            previous) { canStack }

    @Test fun closeApproachOffersAStackPreviewWhenTheHeightsFit() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val leftArc = arcOf(plan, a)
        val rightArc = arcOf(plan, b)
        // The dragged left window is close to the right window but has not crossed its centre.
        val destination = drop(plan, a, rightArc - .05)
        assertEquals(ShellTiledDrop.Move(ShellDestination.Workspace(ShellWorkspaceId(1), ShellColumnId(2), 1)), destination)
        assertNull(drop(plan, a, rightArc - .05, canStack = false))
    }

    @Test fun crossingTheTargetCentreExchangesSingleColumns() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)), drop(plan, a, arcOf(plan, b)))
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(1)), drop(plan, b, arcOf(plan, a)))
    }

    @Test fun outwardDragHasNoTargetAndNeverChangesTheFlatY() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        assertNull(drop(plan, a, arcOf(plan, a) - .8))
        assertNull(drop(plan, b, arcOf(plan, b) + .8))
        // A horizontal approach remains an exchange regardless of the unrelated Y value.
        val destination = ShellTiledDragTarget.destination(plan.topology.rows.single(), plan, a,
            arcOf(plan, b), null) { true }
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)), destination)
    }

    @Test fun previousStackPreviewKeepsTheBoundaryStable() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val stack = ShellTiledDrop.Move(ShellDestination.Workspace(ShellWorkspaceId(1), ShellColumnId(2), 1))
        assertEquals(stack, drop(plan, a, arcOf(plan, b) - .01, stack))
    }
}
