package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The navigation band maps real wheel/touchpad axes to the same commands as visible controls. */
class ShellRegionScrollTest {
    private fun delta(vertical: Float = 0f, horizontal: Float = 0f) =
        PointerAxisDelta(vertical, horizontal, PointerAxisSource.FINGER)

    @Test fun horizontalAxisStepsWindowsInItsSignDirection() {
        assertEquals(DesktopAction.NEXT_WINDOW, shellRegionScrollAction(delta(horizontal = 12f)))
        assertEquals(DesktopAction.PREVIOUS_WINDOW, shellRegionScrollAction(delta(horizontal = -12f)))
    }

    @Test fun verticalAxisStepsContextsInItsSignDirection() {
        assertEquals(DesktopAction.NEXT_CONTEXT, shellRegionScrollAction(delta(vertical = 40f)))
        assertEquals(DesktopAction.PREVIOUS_CONTEXT, shellRegionScrollAction(delta(vertical = -40f)))
    }

    @Test fun dominantAxisWinsOnDiagonalInput() {
        assertEquals(DesktopAction.NEXT_WINDOW, shellRegionScrollAction(delta(vertical = 8f, horizontal = 20f)))
        assertEquals(DesktopAction.NEXT_CONTEXT, shellRegionScrollAction(delta(vertical = 50f, horizontal = 6f)))
    }

    /** Only the real nav band of an active region routes; zero axes and the body stay untouched. */
    @Test fun routingNeedsAnActiveRegionAndTheRecordedBand() {
        assertTrue(shellRegionScrollAccepted(active = true, inBand = true, delta = delta(vertical = 40f)))
        assertFalse(shellRegionScrollAccepted(active = false, inBand = true, delta = delta(vertical = 40f)))
        assertFalse(shellRegionScrollAccepted(active = true, inBand = false, delta = delta(vertical = 40f)))
        assertFalse(shellRegionScrollAccepted(active = true, inBand = true, delta = delta()))
    }

    /** Finger samples below the bounded distance are accepted but emit no step at all. */
    @Test fun fingerScrollingWaitsForTheCommittedDistance() {
        val accumulator = ShellRegionScrollAccumulator()
        val threshold = 100f
        assertEquals(0, accumulator.add(delta(vertical = 30f), threshold))
        assertEquals(0, accumulator.add(delta(vertical = 30f), threshold))
        assertEquals(0, accumulator.add(delta(vertical = 30f), threshold))
        assertEquals(90f, accumulator.remaining, 1e-4f)
        assertEquals(-1, accumulator.add(delta(vertical = -200f), threshold))
        assertEquals(-10f, accumulator.remaining, 1e-4f)
    }

    /** The first non-zero sample locks the gesture axis; later cross-axis noise cannot switch it. */
    @Test fun fingerScrollingLocksTheFirstAxisForTheWholeGesture() {
        val accumulator = ShellRegionScrollAccumulator()
        val threshold = 100f
        assertEquals(0, accumulator.add(delta(vertical = 20f, horizontal = 2f), threshold))
        assertEquals(false, accumulator.axisHorizontal)
        assertEquals(0, accumulator.add(delta(vertical = 20f, horizontal = 400f), threshold))
        assertEquals(false, accumulator.axisHorizontal)
        assertEquals(40f, accumulator.remaining, 1e-4f)
    }

    /** One call commits at most one step and keeps everything beyond exactly one threshold. */
    @Test fun fingerScrollingCommitsOneStepAndKeepsTheRemainder() {
        val accumulator = ShellRegionScrollAccumulator()
        assertEquals(1, accumulator.add(delta(vertical = 450f), threshold = 100f))
        assertEquals(350f, accumulator.remaining, 1e-4f)
        accumulator.reset()
        assertEquals(0f, accumulator.remaining, 0f)
        assertNull(accumulator.axisHorizontal)
        assertEquals(1, accumulator.add(delta(horizontal = 120f), threshold = 100f))
        assertEquals(20f, accumulator.remaining, 1e-4f)
        assertEquals(0, accumulator.add(delta(horizontal = 70f), threshold = 100f))
        assertEquals(0, accumulator.add(delta(horizontal = 5f, vertical = 90f), threshold = 100f))
        assertEquals(true, accumulator.axisHorizontal)
        assertEquals(95f, accumulator.remaining, 1e-4f)
    }
}
