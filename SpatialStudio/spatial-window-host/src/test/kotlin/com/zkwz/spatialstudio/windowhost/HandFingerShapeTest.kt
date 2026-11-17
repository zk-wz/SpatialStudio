package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandFingerShapeTest {
    @Test fun straightFingersHaveUnitExtensionRegardlessOfSize() {
        val points = (1..3).flatMap { size -> (0..3).map { HandMotionPoint(it * size * .01f, 0f, 0f) } }
        assertEquals(1f, HandFingerShape.extension(points)!!, .00001f)
    }

    @Test fun curledFingersHaveShorterChordsThanTheirJointPaths() {
        val finger = listOf(HandMotionPoint(0f, 0f, 0f), HandMotionPoint(.01f, 0f, 0f),
            HandMotionPoint(.01f, .01f, 0f), HandMotionPoint(0f, .01f, 0f))
        assertEquals(1f / 3f, HandFingerShape.extension(finger + finger + finger)!!, .00001f)
    }

    @Test fun missingFingerEvidenceIsNotAnOpenHand() {
        assertNull(HandFingerShape.extension(List(12) { null }))
    }
}
