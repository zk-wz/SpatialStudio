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

    private fun drop(plan: ShellDesktopPlan, dragged: WindowId, x: Double, y: Double,
        axis: ShellTiledDragAxis = ShellTiledDragAxis.HORIZONTAL,
        previous: ShellTiledDrop? = null) =
        ShellTiledDragTarget.destination(plan.topology.rows.single(), plan, dragged, x, y, previous, axis)

    @Test fun droppingOnTheRightHalfOfANeighbourSwapsSingleColumns() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)),
        )
        val target = plan.windows.getValue(b).rect
        val destination = drop(plan, a, target.x, target.y - .1)
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)), destination)
    }

    @Test fun draggingOutOfTheRowHasNoInsertionTarget() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val right = plan.windows.getValue(b).rect.right
        assertNull(drop(plan, a, right + 1.0, 0.0))
        assertNull(drop(plan, b, plan.windows.getValue(a).rect.left - 1.0, 0.0, ShellTiledDragAxis.HORIZONTAL))
    }

    @Test fun horizontalDropDoesNotStackAtAVerticalBoundary() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val target = plan.windows.getValue(b).rect
        // Even at the extreme vertical edge, a horizontal drag remains a column exchange.
        val destination = drop(plan, a, target.x, target.bottom + .2)
        assertEquals(ShellTiledDrop.Swap(ShellColumnId(2)), destination)
    }

    @Test fun verticalDropInsideAColumnReordersMembers() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a), desktopSlot(b)),
            desktopColumn(2, desktopSlot(c)),
        )
        val first = plan.windows.getValue(a).rect
        val second = plan.windows.getValue(b).rect
        val destination = drop(plan, a, first.x, second.bottom - .02, ShellTiledDragAxis.VERTICAL)
        assertEquals(ShellTiledDrop.Move(ShellDestination.Workspace(ShellWorkspaceId(1), ShellColumnId(1), 1)), destination)
    }

    @Test fun previousSwapTargetKeepsBoundaryStable() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val target = plan.windows.getValue(b).rect
        val previous = ShellTiledDrop.Swap(ShellColumnId(2))
        assertEquals(previous, drop(plan, a, target.right - .01, 0.0, previous = previous))
    }

    @Test fun stayingInTheOriginalSingleMemberColumnIsANoOp() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val original = plan.windows.getValue(a).rect
        assertNull(drop(plan, a, original.x, original.y))
    }
}
