package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandGestureNavigationTest {
    @Test fun bothHandsPreserveTheExistingButtonsContentMotionDirection() {
        // The public left-motion button advances the internal index; names alone are misleading.
        assertEquals(DesktopAction.NEXT_WINDOW, ShellOperation.ROTATE_LEFT.action)
        assertEquals(DesktopAction.PREVIOUS_WINDOW, ShellOperation.ROTATE_RIGHT.action)
        for (gesture in listOf(HandGesture.RIGHT_LEFT, HandGesture.LEFT_LEFT))
            assertEquals(ShellOperation.ROTATE_LEFT.action, gesture.navigationAction(ShellDesktopMode.TILED))
        for (gesture in listOf(HandGesture.RIGHT_RIGHT, HandGesture.LEFT_RIGHT))
            assertEquals(ShellOperation.ROTATE_RIGHT.action, gesture.navigationAction(ShellDesktopMode.TILED))
    }

    @Test fun swipesCannotFallThroughIntoFocusTaskOrFreeWindowNavigation() {
        for (mode in listOf(ShellDesktopMode.FOCUS, ShellDesktopMode.FREEFORM)) {
            for (gesture in HandGesture.entries) assertNull(gesture.navigationAction(mode))
        }
    }

    @Test fun bothHandsUseTheExistingUpDownButtonsContentMotionDirection() {
        assertEquals(DesktopAction.NEXT_CONTEXT, ShellOperation.MOVE_UP.action)
        assertEquals(DesktopAction.PREVIOUS_CONTEXT, ShellOperation.MOVE_DOWN.action)
        for (gesture in listOf(HandGesture.RIGHT_UP, HandGesture.LEFT_UP))
            assertEquals(ShellOperation.MOVE_UP.action, gesture.navigationAction(ShellDesktopMode.TILED))
        for (gesture in listOf(HandGesture.RIGHT_DOWN, HandGesture.LEFT_DOWN))
            assertEquals(ShellOperation.MOVE_DOWN.action, gesture.navigationAction(ShellDesktopMode.TILED))
    }
}
