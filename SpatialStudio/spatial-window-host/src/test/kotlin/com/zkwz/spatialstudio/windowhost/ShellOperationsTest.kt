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

}
