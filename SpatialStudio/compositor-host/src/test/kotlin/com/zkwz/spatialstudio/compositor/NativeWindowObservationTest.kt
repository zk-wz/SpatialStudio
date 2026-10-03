package com.zkwz.spatialstudio.compositor

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeWindowObservationTest {
    @Test fun onlyConfirmedZeroIsEmpty() {
        for (count in listOf(Int.MIN_VALUE, -1)) assertEquals(NativeWindowObservation.UNKNOWN, nativeWindowObservation(count))
        assertEquals(NativeWindowObservation.EMPTY, nativeWindowObservation(0))
        for (count in listOf(1, 10, Int.MAX_VALUE)) assertEquals(NativeWindowObservation.PRESENT, nativeWindowObservation(count))
    }
}
