package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class HandInputPolicyTest {
    @Test fun controllerSourcesIncludingGazeAssistedRemainUsable() {
        for (side in listOf("LEFT", "RIGHT")) {
            for (kind in listOf("GAZE_HANDLE_INTERACTOR_", "HANDLE_DIRECT_INTERACTOR_", "HANDLE_DIRECT_POKE_INTERACTOR_",
                "HANDLE_INTERACTOR_", "HANDLE_SCROLL_INTERACTOR_", "HANDLE_DIRECT_SCROLL_INTERACTOR_",
                "HANDLE_DIRECT_COLLISION_INTERACTOR_", "HANDLE_RAY_INTERACTOR_")) {
                assertFalse(kind + side, HandInputPolicy.isHandRaw(kind + side))
            }
        }
        listOf("POINTER_SELECT_INTERACTOR", "POINTER_SCROLL_INTERACTOR", "POINTER_HOVER_INTERACTOR").forEach {
            assertFalse(it, HandInputPolicy.isHandRaw(it))
        }
    }
    @Test fun os62HandRayKindsAreBlockedEvenThoughOlderSdkEnumDoesNotContainThem() {
        for (side in listOf("LEFT", "RIGHT")) {
            for (kind in listOf("GAZE_PINCH_INTERACTOR_", "HAND_DIRECT_INTERACTOR_", "HAND_DIRECT_POKE_INTERACTOR_",
                "HAND_PINCH_HOVER_INTERACTOR_", "HAND_POKE_HOVER_INTERACTOR_", "HAND_POINTER_HOVER_INTERACTOR_",
                "HAND_RAY_HOVER_INTERACTOR_", "HAND_RAY_SELECT_INTERACTOR_", "HMD_PINCH_INTERACTOR_",
                "HMD_POINTER_SELECT_INTERACTOR_")) assertTrue(kind + side, HandInputPolicy.isHandRaw(kind + side))
        }
        listOf("GAZE_INTERACTOR", "HEAD_CENTER_INTERACTOR", "HMD_INPUT_INTERACTOR").forEach {
            assertTrue(it, HandInputPolicy.isHandRaw(it))
        }
    }
    @Test fun unknownSourcesDoNotBecomeHandInput() {
        listOf(null, "NONE", "RESERVED_43", "NEW_DEVICE", "HANDLE_NEW_INTERACTOR_LEFT").forEach {
            assertFalse(HandInputPolicy.isHandRaw(it))
        }
    }
}
