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

    @Test fun droppingOnTheRightHalfOfANeighbourInsertsAfterIt() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)),
        )
        val row = plan.topology.rows.single()
        val target = plan.windows.getValue(b).rect
        val destination = ShellTiledDragTarget.destination(row, plan, a,
            target.x, target.y - .1, null)
        assertEquals(ShellDestination.Workspace(row.id, ShellColumnId(2), 1), destination)
    }

    @Test fun droppingBeyondTheLastColumnAppendsANewColumn() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)),
        )
        val row = plan.topology.rows.single()
        val right = plan.windows.getValue(c).rect.right
        // The dragged column is removed before insertion, so the reduced row has two columns.
        assertEquals(ShellDestination.Workspace(row.id, null, 2),
            ShellTiledDragTarget.destination(row, plan, a, right + 1.0, 0.0, null))
    }

    @Test fun droppingBeforeTheFirstColumnPrependsANewColumn() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val row = plan.topology.rows.single()
        val left = plan.windows.getValue(a).rect.left
        assertEquals(ShellDestination.Workspace(row.id, null, 0),
            ShellTiledDragTarget.destination(row, plan, b, left - 1.0, 0.0, null))
    }

    @Test fun previousColumnBoundaryKeepsTheTargetStable() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
            desktopColumn(3, desktopSlot(c)),
        )
        val row = plan.topology.rows.single()
        val target = plan.windows.getValue(b).rect
        val previous = ShellDestination.Workspace(row.id, ShellColumnId(2), 1)
        assertEquals(previous, ShellTiledDragTarget.destination(row, plan, a,
            target.right + .01, target.y - .1, previous))
    }

    @Test fun stayingInTheOriginalSingleMemberColumnIsANoOp() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a)),
            desktopColumn(2, desktopSlot(b)),
        )
        val row = plan.topology.rows.single()
        val original = plan.windows.getValue(a).rect
        assertNull(ShellTiledDragTarget.destination(row, plan, a, original.x, original.y, null))
    }

    @Test fun stayingAtTheSameIndexInsideAStackIsANoOp() {
        val plan = planFor(
            desktopColumn(1, desktopSlot(a, height = 10), desktopSlot(b, height = 10)),
        )
        val row = plan.topology.rows.single()
        val original = plan.windows.getValue(a).rect
        assertNull(ShellTiledDragTarget.destination(row, plan, a, original.x, original.y, null))
    }
}
