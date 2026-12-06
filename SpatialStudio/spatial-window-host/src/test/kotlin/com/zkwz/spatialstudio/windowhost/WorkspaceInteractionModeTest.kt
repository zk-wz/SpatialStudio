package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

/** Specifications are compiled only unless host execution is authorized. */
class WorkspaceInteractionModeTest {
    @Test fun systemMouseModeRejectsGazeAndStaleSpatialEvents() {
        val mode=WorkspaceInteractionMode.fromSystemValue(6)
        assertFalse(mode.allowsGaze)
        assertEquals(WorkspaceInputSource.POINTER,mode.inputSource(WorkspaceInputSource.SPATIAL))
    }
    @Test fun enteringEyeHandModeDoesNotNeedAPressToEnableGaze() {
        val mode=WorkspaceInteractionMode.fromSystemValue(3)
        assertTrue(mode.allowsGaze)
        assertEquals(WorkspaceInputSource.SPATIAL,mode.inputSource(WorkspaceInputSource.POINTER))
    }
    @Test fun trackedControllerHoverIsExclusiveToTheRayControllerMode() {
        assertEquals(WorkspaceInteractionMode.CONTROLLER,WorkspaceInteractionMode.fromSystemValue(4))
        for(value in listOf(-1,1,2,3,5,6,7))
            assertNotEquals(WorkspaceInteractionMode.CONTROLLER,WorkspaceInteractionMode.fromSystemValue(value))
    }
    @Test fun otherSystemModesNeverBorrowTheEyeHandPermission() {
        for(value in listOf(1,2,4,5,7)) {
            val mode=WorkspaceInteractionMode.fromSystemValue(value)
            assertFalse(mode.allowsGaze)
            assertEquals(WorkspaceInputSource.SPATIAL,mode.inputSource(WorkspaceInputSource.POINTER))
        }
    }
    @Test fun missingOrUnknownModeKeepsOrdinaryEventsButCannotEnableGaze() {
        for(value in listOf(-1,0,8,Int.MAX_VALUE)) {
            val mode=WorkspaceInteractionMode.fromSystemValue(value)
            assertFalse(mode.allowsGaze)
            assertEquals(WorkspaceInputSource.POINTER,mode.inputSource(WorkspaceInputSource.POINTER))
            assertEquals(WorkspaceInputSource.SPATIAL,mode.inputSource(WorkspaceInputSource.SPATIAL))
        }
    }
}
