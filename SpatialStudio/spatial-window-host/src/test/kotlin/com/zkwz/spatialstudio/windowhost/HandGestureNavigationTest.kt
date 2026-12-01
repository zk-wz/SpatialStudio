package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class HandGestureNavigationTest {
    @Test fun rightHandDirectionsUseTheExistingContentMotionCommands() {
        assertEquals(ShellOperation.ROTATE_LEFT.action, GestureDirection.LEFT.navigationAction(ShellDesktopMode.TILED))
        assertEquals(ShellOperation.ROTATE_RIGHT.action, GestureDirection.RIGHT.navigationAction(ShellDesktopMode.TILED))
        assertEquals(ShellOperation.MOVE_UP.action, GestureDirection.UP.navigationAction(ShellDesktopMode.TILED))
        assertEquals(ShellOperation.MOVE_DOWN.action, GestureDirection.DOWN.navigationAction(ShellDesktopMode.TILED))
    }
    @Test fun directionsDoNotNavigateOtherWorkspaceModes() {
        for (mode in listOf(ShellDesktopMode.FREEFORM, ShellDesktopMode.FOCUS))
            for (direction in GestureDirection.entries) assertNull(direction.navigationAction(mode))
    }

    @Test fun canopyOnlyUsesHorizontalGesturesForWholeWorkspaceSwitches() {
        assertEquals(DesktopAction.NEXT_CONTEXT,GestureDirection.LEFT.navigationAction(ShellDesktopMode.CANOPY))
        assertEquals(DesktopAction.PREVIOUS_CONTEXT,GestureDirection.RIGHT.navigationAction(ShellDesktopMode.CANOPY))
        assertNull(GestureDirection.UP.navigationAction(ShellDesktopMode.CANOPY))
        assertNull(GestureDirection.DOWN.navigationAction(ShellDesktopMode.CANOPY))
    }

    @Test fun openingDebugActivatesRecognitionEvenWithShortcutsDisabled() {
        for (mode in ShellDesktopMode.entries) {
            assertEquals(HandGestureActivation.DEBUG, HandGestureActivation.resolve(mode, false, true))
            assertEquals(HandGestureActivation.INACTIVE, HandGestureActivation.resolve(mode, false, false))
        }
    }

    @Test fun defaultOnActivatesNavigationInBothLargeContainerModes() {
        assertTrue(GestureProfileState().enabled)
        for (mode in ShellDesktopMode.entries) {
            val tiled = mode == ShellDesktopMode.TILED || mode == ShellDesktopMode.CANOPY
            assertEquals(if (tiled) HandGestureActivation.NAVIGATION else HandGestureActivation.INACTIVE,
                HandGestureActivation.resolve(mode, true, false))
            assertEquals(if (tiled) HandGestureActivation.NAVIGATION else HandGestureActivation.DEBUG,
                HandGestureActivation.resolve(mode, true, true))
        }
    }
}
