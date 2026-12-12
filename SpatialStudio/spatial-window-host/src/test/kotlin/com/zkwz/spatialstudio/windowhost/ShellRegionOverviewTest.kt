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

    @Test fun trackOverviewNumbersStayFixedWhileTheActiveTrackChanges() {
        val top=ShellWorkspaceId(1)
        val center=ShellWorkspaceId(2)
        val bottom=ShellWorkspaceId(3)
        val state=tiledTopology(desktopRow(1,desktopColumn(1,desktopSlot(id))),desktopRow(2),desktopRow(3),
            active=center,selected=null)
        val rows=shellOverviewRows(state,state.topology)
        val destinations=listOf(top,center,bottom).map {ShellDestination.Workspace(it)}
        assertEquals(destinations,rows.map {it.destination})
        assertEquals(listOf(1,2,3),rows.map {it.labelNumber})
        assertEquals(listOf(false,true,false),rows.map {it.active})
        assertEquals(listOf(false,false,true),shellOverviewRows(state.copy(activeRow=bottom),state.topology).map {it.active})
        val drag=ShellOverviewCardDrag(id,ShellDestination.Workspace(top),Offset(40f,25f),Offset.Zero,IntSize(64,48))
        val hit=mapOf<ShellDestination,Rect>(destinations[0] to Rect(0f,0f,400f,50f),destinations[2] to Rect(0f,55f,400f,105f))
        assertTrue(rows.last().members.isEmpty())
        assertEquals(destinations[2],drag.follow(Offset(100f,80f)).destination(hit))
        assertNull(drag.follow(Offset(100f,110f)).destination(hit))
    }
}
