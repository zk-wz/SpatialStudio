package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ShellDistanceScaleTest {
    @Test fun grabbingAfterLayoutKeepsItsVisualScaleAtTheSameDistance() {
        val curve = ModelDistanceScale(1.75f)
        curve.adopt(2f,.82f)
        assertEquals(.82f,curve.factor(2f),.00001f)
        assertEquals(.82f * (2.4f+.1f)/(1.6f+.1f),curve.factor(3f),.00001f)
        val restored = ModelDistanceScale(curve.referenceDistance,curve.baseScale)
        assertEquals(curve.factor(3f),restored.factor(3f),.00001f)
        curve.reset(1.75f)
        assertEquals(1f,curve.factor(1.75f),.00001f)
    }

    @Test fun settledFreeHandoffAdoptsThePresentedValueInsteadOfTheStaleCurve() {
        // The stored curve still starts at 1.6m while the free presentation now sits at 2.4m with .55.
        val curve = ModelDistanceScale(1.6f,.8f)
        assertTrue(abs(curve.factor(2.4f)-.55f)>.01f)
        // The settled handoff (or the first gesture that pre-empts it) adopts exactly once.
        curve.adopt(2.4f,.55f)
        assertEquals(.55f,curve.factor(2.4f),.00001f)
        // The next sample stays on the curve that starts at the presented value, so no jump follows.
        val next = .55f * (0.8f * 2.9f + .1f) / (0.8f * 2.4f + .1f)
        assertEquals(next,curve.factor(2.9f),.00001f)
        // The stored reference/base keep that continuity across a restore.
        val restored = ModelDistanceScale(curve.referenceDistance,curve.baseScale)
        assertEquals(curve.factor(2.9f),restored.factor(2.9f),.00001f)
    }
}
