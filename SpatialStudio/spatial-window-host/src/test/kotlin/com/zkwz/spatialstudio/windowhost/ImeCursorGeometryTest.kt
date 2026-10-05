package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ImeCursorGeometryTest {
    @Test fun resizeScalesBothAxesWithoutAddingTheTransparentFrameTwice() {
        val geometry = ImeCursorGeometry(120, 90, 2, 24, 1920, 1080)
        assertArrayEquals(floatArrayOf(60f, 45f, 61f, 57f), geometry.inView(960, 540), 0.001f)
        assertArrayEquals(floatArrayOf(120f, 90f, 122f, 114f), geometry.inView(1920, 1080), 0.001f)
    }
    @Test fun preservesOffscreenPositionsInsteadOfInventingAnAnchor() {
        assertArrayEquals(floatArrayOf(-5f, 10f, -5f, 20f), ImeCursorGeometry(-10, 20, 0, 20, 200, 100).inView(100, 50), 0.001f)
    }
    @Test fun zeroSurfaceAndMalformedDimensionsAreRejected() {
        assertNull(ImeCursorGeometry(0, 0, 1, 1, 0, 1080).inView(960, 540))
        assertNull(ImeCursorGeometry(0, 0, -1, 1, 1920, 1080).inView(960, 540))
        assertNull(ImeCursorGeometry(0, 0, 1, 1, 1920, 1080).inView(0, 540))
    }
    @Test fun rectangleArithmeticDoesNotOverflowIntCoordinates() {
        val bounds = ImeCursorGeometry(Int.MAX_VALUE, 0, 100, 1, 1920, 1080).inView(960, 540)!!
        assertTrue(bounds[2] > 0)
    }
    @Test fun compositionCursorHonorsAndroidSelectionAndUtf8Boundaries() {
        val sample = "a中😀b"
        assertEquals(1, preeditByteOffset(sample, 1))
        assertEquals(4, preeditByteOffset(sample, 2))
        assertEquals(4, preeditByteOffset(sample, 3)) // split surrogate is rounded down
        assertEquals(8, preeditByteOffset(sample, 4))
        assertEquals(0, preeditByteOffset(sample, -1))
        assertEquals(9, preeditByteOffset(sample, 100))
    }
}
