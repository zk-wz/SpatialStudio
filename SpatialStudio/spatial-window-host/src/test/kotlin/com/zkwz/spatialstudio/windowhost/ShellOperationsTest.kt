package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

/** Compile-only behavior contracts: operation controls do not own member manipulation. */
class ShellOperationsTest {
    @Test fun fourDirectionsFollowTrackMotionRatherThanTheOppositeMemberOrWorkspaceIndex() {
        assertEquals(DesktopAction.NEXT_CONTEXT,ShellOperation.MOVE_UP.action)
        assertEquals(DesktopAction.PREVIOUS_CONTEXT,ShellOperation.MOVE_DOWN.action)
        assertEquals(DesktopAction.NEXT_WINDOW,ShellOperation.ROTATE_LEFT.action)
        assertEquals(DesktopAction.PREVIOUS_WINDOW,ShellOperation.ROTATE_RIGHT.action)
        assertEquals(4,ShellOperation.entries.size)
    }

    @Test fun aManagedWindowShowsOnlyTheMouseCornerBeingApproached() {
        for(corner in ShellFrameLayout.cornerControls) {
            for(other in ShellFrameLayout.cornerControls) assertEquals(corner==other,
                shellFrameAffordanceVisible(true,other,WorkspaceInputSource.POINTER,corner,false))
            assertFalse(shellFrameAffordanceVisible(true,corner,WorkspaceInputSource.POINTER,null,false))
            assertFalse(shellFrameAffordanceVisible(true,corner,WorkspaceInputSource.SPATIAL,corner,false))
            assertTrue(shellFrameAffordanceVisible(true,corner,WorkspaceInputSource.SPATIAL,null,true))
        }
        for(edge in listOf(ModelControl.MOVE_TOP,ModelControl.MOVE_BOTTOM,ModelControl.MOVE_LEFT,ModelControl.MOVE_RIGHT))
            assertFalse(shellFrameAffordanceVisible(true,edge,WorkspaceInputSource.POINTER,null,false))
        assertTrue(shellFrameAffordanceVisible(true,ModelControl.DRAG,WorkspaceInputSource.POINTER,null,false))
    }

    @Test fun freeWindowDiscoveryKeepsItsExistingAffordances() {
        for(control in ShellFrameLayout.cornerControls+listOf(ModelControl.MOVE_TOP,ModelControl.DRAG))
            assertTrue(shellFrameAffordanceVisible(false,control,WorkspaceInputSource.SPATIAL,null,false))
    }
}
