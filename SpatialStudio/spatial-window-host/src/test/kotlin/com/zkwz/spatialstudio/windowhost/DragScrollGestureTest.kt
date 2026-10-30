package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class DragScrollGestureTest {
    private val touch = DragScrollGesture.Stream(1, DragScrollGesture.Channel.TOUCH, 100)
    private val button = DragScrollGesture.Stream(1, DragScrollGesture.Channel.BUTTON, 100)

    @Test fun tapIsDeferredAndJitterDoesNotSelectText() {
        val gesture = DragScrollGesture()
        assertTrue(gesture.begin(touch, 100f, 100f, 8f).isEmpty())
        assertTrue(gesture.move(touch, 103f, 104f).isEmpty())
        assertEquals(listOf(DragScrollGesture.Output.Click(100f, 100f)), gesture.end(touch, 101f, 102f))
        assertTrue(gesture.end(touch, 101f, 102f).isEmpty())
    }

    @Test fun dragUsesNaturalDirectionAndAnUnmovingScrollTarget() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        assertEquals(listOf(DragScrollGesture.Output.Scroll(100f, 100f, 30f, -10f)), gesture.move(touch, 110f, 70f))
        assertEquals(listOf(DragScrollGesture.Output.Scroll(100f, 100f, 20f, -5f)), gesture.move(touch, 115f, 50f))
        assertEquals(listOf(DragScrollGesture.Output.Stop), gesture.end(touch, 115f, 50f))
    }

    @Test fun coalescedReleaseStillScrollsWithoutClicking() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        assertEquals(listOf(DragScrollGesture.Output.Scroll(100f, 100f, -60f, 0f), DragScrollGesture.Output.Stop),
            gesture.end(touch, 100f, 160f))
    }

    @Test fun mirroredAndroidChannelsDeliverOneGesture() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        gesture.begin(button, 100f, 100f, 8f)
        assertEquals(1, gesture.move(touch, 100f, 60f).size)
        assertTrue(gesture.move(button, 100f, 60f).isEmpty())
        assertEquals(listOf(DragScrollGesture.Output.Stop), gesture.end(button, 100f, 60f))
        assertTrue(gesture.end(touch, 100f, 60f).isEmpty())
    }

    @Test fun cancellationConsumesLateReleasesWithoutClicking() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        assertTrue(gesture.cancel().isEmpty())
        assertTrue(gesture.owns(touch))
        assertTrue(gesture.end(touch, 100f, 100f).isEmpty())
        val next = touch.copy(downTime = 200)
        gesture.begin(next, 50f, 50f, 8f)
        gesture.end(touch, 100f, 100f)
        assertEquals(listOf(DragScrollGesture.Output.Click(50f, 50f)), gesture.end(next, 50f, 50f))
    }

    @Test fun scrollCancellationStopsExactlyOnce() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        gesture.move(touch, 100f, 50f)
        assertEquals(listOf(DragScrollGesture.Output.Stop), gesture.cancel())
        assertTrue(gesture.cancel().isEmpty())
        assertTrue(gesture.end(touch, 100f, 50f).isEmpty())
    }

    @Test fun replacingAContactEndsItsScrollAndRejectsItsRelease() {
        val gesture = DragScrollGesture()
        gesture.begin(touch, 100f, 100f, 8f)
        gesture.move(touch, 100f, 50f)
        val next = touch.copy(downTime = 200)
        assertEquals(listOf(DragScrollGesture.Output.Stop), gesture.begin(next, 20f, 20f, 8f))
        assertTrue(gesture.end(touch, 100f, 50f).isEmpty())
        assertEquals(listOf(DragScrollGesture.Output.Click(20f, 20f)), gesture.end(next, 20f, 20f))
    }

    @Test fun canceledNormalPointerContactIsNeverReplayed() {
        val gesture = DragScrollGesture()
        gesture.discard(touch)
        assertTrue(gesture.owns(touch))
        assertTrue(gesture.end(touch, 100f, 100f).isEmpty())
    }

    @Test fun gazeControllersAndMouseAreEligibleButFingerContactAloneIsNot() {
        for (kind in listOf("GAZE_PINCH_INTERACTOR_LEFT", "HAND_RAY_SELECT_INTERACTOR_RIGHT", "HANDLE_RAY_INTERACTOR_LEFT", "GAZE_HANDLE_INTERACTOR_RIGHT")) {
            assertTrue(kind, isDragScrollSource(kind, false, false))
        }
        for (kind in listOf("POINTER_SELECT_INTERACTOR", "POINTER_SCROLL_INTERACTOR", "NEW_DEVICE")) {
            assertFalse(kind, isDragScrollSource(kind, true, true))
        }
        assertFalse(isDragScrollSource("NONE", false, false))
        assertTrue(isDragScrollSource("NONE", true, false))
        assertTrue(isDragScrollSource(null, false, true))
        assertTrue(isDragScrollSource("POINTER_SELECT_INTERACTOR", false, false, mouse = true))
        assertTrue(isDragScrollSource(null, false, false, mouse = true))
        assertFalse(isDragScrollSource("NONE", false, false, mouse = false))
    }

    @Test fun sideControlsRemainCenteredForAllVisibleCombinations() {
        assertEquals(emptyList<Float>(), sideControlOffsets(emptyList()))
        assertEquals(listOf(0f), sideControlOffsets(listOf(48f)))
        assertEquals(listOf(-30f, 30f), sideControlOffsets(listOf(48f, 48f)))
        assertEquals(listOf(-60f, 0f, 60f), sideControlOffsets(listOf(48f, 48f, 48f)))
        assertEquals(listOf(-41f, 19f, 60f), sideControlOffsets(listOf(48f, 48f, 10f)))
    }
}
