package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TouchpadScrollTrackerTest {
    @Test fun speedScalesBothFingerAxesButKeepsWheelDetentsAndDirection() {
        val finger = decodePointerAxis(0f, 0f, 20f, -10f)!!
        val slowed = finger.withTouchpadSpeed(70)
        assertEquals(14f, slowed.vertical, 0.0001f)
        assertEquals(-7f, slowed.horizontal, 0.0001f)
        assertEquals(PointerAxisSource.FINGER, slowed.source)
        assertEquals(40f, finger.withTouchpadSpeed(200).vertical, 0.0001f)
        assertEquals(finger, finger.withTouchpadSpeed(0))
        val wheel = decodePointerAxis(1f, -0.5f, 0f, 0f)!!
        assertEquals(wheel, wheel.withTouchpadSpeed(70))
        val legacy = decodePointerAxis(0f, 0f, 0f, 0f, 0.1f, -0.2f, 1000f, 500f)!!.withTouchpadSpeed(50)
        assertEquals(-25f, legacy.vertical, 0.0001f)
        assertEquals(100f, legacy.horizontal, 0.0001f)
    }

    @Test fun classifiedDownWithoutAxesIsScrollAndKeepsTheOriginalTarget() {
        val tracker = TouchpadScrollTracker()
        val anchor = 730f to 851f
        assertEquals(anchor, tracker.update(7, 100, true, false, true, anchor))
        assertEquals(anchor, tracker.update(7, 100, false, false, true, 730f to 836f))
        // Terminal samples have no axes, but must never become BTN_LEFT UP/CANCEL.
        assertEquals(anchor, tracker.update(7, 100, false, true, false, 730f to 524f))
        assertNull(tracker.update(7, 100, false, false, false, 730f to 524f))
    }

    @Test fun ordinaryClickDragAndNextGestureDoNotInheritScroll() {
        val tracker = TouchpadScrollTracker()
        assertEquals(10f to 20f, tracker.update(7, 100, true, false, true, 10f to 20f))
        assertNull(tracker.update(7, 200, true, false, false, 30f to 40f))
        assertNull(tracker.update(7, 200, false, false, false, 40f to 50f))
        assertNull(tracker.update(7, 200, false, true, false, 40f to 50f))
        assertEquals(60f to 70f, tracker.update(7, 300, true, false, true, 60f to 70f))
    }

    @Test fun lateClassificationAndDifferentDevicesCannotStealTheAnchor() {
        val tracker = TouchpadScrollTracker()
        assertNull(tracker.update(7, 100, true, false, false, 10f to 20f))
        assertEquals(11f to 21f, tracker.update(7, 100, false, false, true, 11f to 21f))
        assertNull(tracker.update(8, 100, false, true, false, 50f to 60f))
        assertEquals(11f to 21f, tracker.update(7, 100, false, false, false, 12f to 22f))
        assertEquals(11f to 21f, tracker.update(7, 100, false, true, false, 12f to 22f))
    }

    @Test fun lostFocusClearsTheGesture() {
        val tracker = TouchpadScrollTracker()
        tracker.update(7, 100, true, false, true, 10f to 20f)
        tracker.reset()
        assertNull(tracker.update(7, 100, false, true, false, 10f to 20f))
    }
}
