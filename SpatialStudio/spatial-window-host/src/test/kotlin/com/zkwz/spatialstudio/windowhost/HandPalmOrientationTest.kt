package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandPalmOrientationTest {
    private val wrist = HandMotionPoint(0f, 0f, 0f)

    @Test fun horizontalAndVerticalPalmPlanesAreDistinguished() {
        val flat = HandPalmOrientation.fromPoints(wrist, HandMotionPoint(.03f, 0f, -.08f),
            HandMotionPoint(-.03f, 0f, -.08f))
        val upright = HandPalmOrientation.fromPoints(wrist, HandMotionPoint(.03f, .08f, 0f),
            HandMotionPoint(-.03f, .08f, 0f))
        assertEquals(0f, flat.tiltDegrees!!, .001f)
        assertEquals(90f, upright.tiltDegrees!!, .001f)
    }

    @Test fun jointOrderAndGlobalPositionDoNotChangeThePalmTilt() {
        val index = HandMotionPoint(.03f, .08f, .04f)
        val little = HandMotionPoint(-.03f, .08f, .04f)
        val normal = HandPalmOrientation.fromPoints(wrist, index, little)
        val reversed = HandPalmOrientation.fromPoints(wrist, little, index)
        val translated = HandPalmOrientation.fromPoints(HandMotionPoint(1f, 1f, 1f),
            HandMotionPoint(1.03f, 1.08f, 1.04f), HandMotionPoint(.97f, 1.08f, 1.04f))
        assertEquals(normal.tiltDegrees!!, reversed.tiltDegrees!!, .001f)
        assertEquals(normal.tiltDegrees!!, translated.tiltDegrees!!, .001f)
    }

    @Test fun missingOrCollinearJointsHaveUnknownOrientation() {
        assertNull(HandPalmOrientation.fromPoints(wrist, null, wrist).tiltDegrees)
        assertNull(HandPalmOrientation.fromPoints(wrist, wrist, wrist).tiltDegrees)
        assertNull(HandPalmOrientation.fromPoints(wrist, HandMotionPoint(.02f, 0f, 0f),
            HandMotionPoint(.04f, 0f, 0f)).normal)
    }
}
