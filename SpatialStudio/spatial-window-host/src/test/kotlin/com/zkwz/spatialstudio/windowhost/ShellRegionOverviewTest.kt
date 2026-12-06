package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellRegionOverviewTest {
    private val id = WindowId("window")
    private val rows = mapOf<ShellDestination,Rect>(
        ShellDestination.Canopy(workspace=ShellCanopyWorkspace.FIRST) to Rect(0f,0f,400f,50f),
        ShellDestination.Canopy(workspace=ShellCanopyWorkspace.SECOND) to Rect(0f,55f,400f,105f),
        ShellDestination.Canopy(workspace=ShellCanopyWorkspace.THIRD) to Rect(0f,110f,400f,160f))

    @Test fun liftedCardKeepsTheGrabOffsetAndFollowsEveryPointerPosition() {
        val drag = ShellOverviewCardDrag(id,ShellDestination.Canopy(workspace=ShellCanopyWorkspace.FIRST),
            Offset(90f,15f),Offset(12f,10f),IntSize(64,48))
        assertEquals(Offset(102f,25f),drag.center)
        val moved = drag.follow(Offset(220f,79f))
        assertEquals(Offset(232f,89f),moved.center)
        assertEquals(drag.size,moved.size)
        assertEquals(ShellDestination.Canopy(workspace=ShellCanopyWorkspace.SECOND),moved.destination(rows))
        val movedAgain = moved.follow(Offset(221f,80f))
        assertEquals(Offset(233f,90f),movedAgain.center)
        assertEquals(ShellDestination.Canopy(workspace=ShellCanopyWorkspace.SECOND),movedAgain.destination(rows))
    }

    @Test fun overviewUsesOnlyTheAcceptedPlanUntilRealMembershipCommits() {
        val member=ShellCanopyMember(id,0.0,0.0,1.0,1.0,ShellCanopyWorkspace.FIRST)
        val source=ShellDesktopTopology(canopy=listOf(member))
        val target=ShellDesktopTopology(canopy=listOf(member.copy(workspace=ShellCanopyWorkspace.SECOND)))
        assertSame(target,overviewTopology(source,target,17L,17L))
        // Commit takes over without a source flash; failure or unrelated transactions do not.
        assertSame(target,overviewTopology(target,null,17L,17L))
        assertSame(source,overviewTopology(source,null,17L,17L))
        assertSame(source,overviewTopology(source,target,17L,18L))
        assertSame(source,overviewTopology(source,target,null,18L))
    }

    @Test fun onlyPointerOverAnotherRealDesktopRowIsADrop() {
        val drag = ShellOverviewCardDrag(id,ShellDestination.Canopy(workspace=ShellCanopyWorkspace.SECOND),
            Offset(60f,70f),Offset(0f,30f),IntSize(64,48))
        assertNull(drag.destination(rows))
        assertNull(drag.follow(Offset(60f,107f)).destination(rows))
        assertNull(drag.follow(Offset(401f,140f)).destination(rows))
        assertEquals(ShellDestination.Canopy(workspace=ShellCanopyWorkspace.THIRD),drag.follow(Offset(60f,111f)).destination(rows))
        assertEquals(ShellDestination.Canopy(workspace=ShellCanopyWorkspace.FIRST),drag.follow(Offset(60f,45f)).destination(rows))
    }

    @Test fun trackOverviewIncludesOneEmptyBoundaryOnEachSideAndMarksCenter() {
        val top=ShellWorkspaceId(12); val center=ShellWorkspaceId(13)
        val a=ShellDesktopRow(top,listOf(ShellColumn(ShellColumnId(1),ShellSlot(id,5))))
        val b=ShellDesktopRow(center,listOf(ShellColumn(ShellColumnId(2),ShellSlot(WindowId("second"),5))))
        val topology=ShellDesktopTopology(rows=listOf(a,b))
        val state=ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,topology=topology,activeRow=center)
        val rows=shellOverviewRows(state,topology)
        assertEquals(listOf(ShellDestination.WorkspaceEdge(top,true),ShellDestination.Workspace(top),
            ShellDestination.Workspace(center),ShellDestination.WorkspaceEdge(center,false)),rows.map {it.destination})
        assertEquals(listOf(2,1,0,-1),rows.map {it.labelNumber})
        assertEquals(listOf(false,false,true,false),rows.map {it.active})
        assertTrue(rows.first().members.isEmpty()); assertTrue(rows.last().members.isEmpty())
        val drag=ShellOverviewCardDrag(id,ShellDestination.Workspace(top),Offset(40f,25f),Offset.Zero,IntSize(64,48))
        val edge=ShellDestination.WorkspaceEdge(center,false)
        val hit=mapOf<ShellDestination,Rect>(ShellDestination.Workspace(top) to Rect(0f,0f,400f,50f),edge to Rect(0f,55f,400f,105f))
        assertEquals(edge,drag.follow(Offset(100f,80f)).destination(hit))
    }

    @Test fun existingEmptyBoundaryIsNotDuplicatedAndEmptyContainerHasOneRealTrack() {
        val top=ShellWorkspaceId(1); val bottom=ShellWorkspaceId(2)
        val real=ShellDesktopRow(top,listOf(ShellColumn(ShellColumnId(1),ShellSlot(id,5))))
        val empty=ShellDesktopRow(bottom,emptyList())
        val topology=ShellDesktopTopology(rows=listOf(real,empty))
        val state=ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,topology=topology,activeRow=bottom)
        val rows=shellOverviewRows(state,topology)
        assertEquals(listOf(ShellDestination.WorkspaceEdge(top,true),ShellDestination.Workspace(top),ShellDestination.Workspace(bottom)),
            rows.map {it.destination})
        assertTrue(rows.last().active)
        assertEquals(listOf(ShellDestination.Workspace(bottom)),shellOverviewRows(state,ShellDesktopTopology(rows=listOf(empty))).map {it.destination})
    }
}
