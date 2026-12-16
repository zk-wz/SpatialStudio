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

    @Test fun buttonsAndKeyboardArrowsSelectTheAdjacentWindowOrTrack() {
        val mode = ShellDesktopMode.TILED
        assertEquals(DesktopAction.PREVIOUS_WINDOW, ShellOperation.ROTATE_LEFT.targetAction(mode))
        assertEquals(DesktopAction.NEXT_WINDOW, ShellOperation.ROTATE_RIGHT.targetAction(mode))
        assertEquals(DesktopAction.PREVIOUS_CONTEXT, ShellOperation.MOVE_UP.targetAction(mode))
        assertEquals(DesktopAction.NEXT_CONTEXT, ShellOperation.MOVE_DOWN.targetAction(mode))
        assertNull(ShellOperation.MOVE_UP.targetAction(ShellDesktopMode.CANOPY))
        assertNull(ShellOperation.MOVE_DOWN.targetAction(ShellDesktopMode.CANOPY))
    }

    @Test fun regionUsesOneThreeEntryToolbarAndModeSpecificDirectionSet() {
        assertEquals(listOf(ShellRegionPage.ADD, ShellRegionPage.SETTINGS, ShellRegionPage.OPERATIONS), ShellRegionPage.entries)
        assertEquals(ShellOperation.entries, shellRegionOperations(ShellDesktopMode.TILED))
        assertEquals(listOf(ShellOperation.ROTATE_LEFT, ShellOperation.ROTATE_RIGHT), shellRegionOperations(ShellDesktopMode.CANOPY))
    }

    @Test fun faceHeightUsesActualRasterRatherThanTheEnvelope() {
        assertEquals(.72f, shellRegionFaceHeight(.60f, null, .72f), .00001f)
        assertEquals(.24f, shellRegionFaceHeight(.60f, ModelGeometry(600, 240, 1), .72f), .00001f)
        assertEquals(.48f, shellRegionFaceHeight(.60f, ModelGeometry(600, 480, 1), .72f), .00001f)
    }
}
