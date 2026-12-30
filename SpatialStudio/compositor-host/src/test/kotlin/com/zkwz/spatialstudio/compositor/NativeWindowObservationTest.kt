package com.zkwz.spatialstudio.compositor

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class NativeWindowObservationTest {
    @Test fun aLateReceiptCannotReplaceTheCurrentSurfaceEvenWithinOneRevision() {
        val current = SurfaceEndpoint(17, generation = 3, revision = 5)
        assertFalse(current.matches(surfaceHandle = 16, presentationRevision = 5))
        assertFalse(current.matches(surfaceHandle = 17, presentationRevision = 4))
        assertTrue(current.matches(surfaceHandle = 17, presentationRevision = 5))
    }

    @Test fun onlyConfirmedZeroIsEmpty() {
        for (count in listOf(Int.MIN_VALUE, -1)) assertEquals(NativeWindowObservation.UNKNOWN, nativeWindowObservation(count))
        assertEquals(NativeWindowObservation.EMPTY, nativeWindowObservation(0))
        for (count in listOf(1, 10, Int.MAX_VALUE)) assertEquals(NativeWindowObservation.PRESENT, nativeWindowObservation(count))
    }
}
