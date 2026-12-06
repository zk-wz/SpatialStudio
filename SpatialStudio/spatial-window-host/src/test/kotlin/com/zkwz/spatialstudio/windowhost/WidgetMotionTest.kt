package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class WidgetMotionTest {
    private fun ns(ms: Long) = ms * 1_000_000L

    @Test fun menuChangesWhileIdleMoveTheLidOnTheFirstFrameInBothDirections() {
        val book = WidgetMotion()
        book.setMenuOpen(true, ns(5000))
        book.step(ns(5016), false)
        assertTrue(book.phase > 0f && book.phase < 1f)
        book.step(ns(7000), false)
        assertEquals(1f, book.phase, 0f)
        assertFalse(book.awake)

        book.setMenuOpen(false, ns(15000))
        book.step(ns(14990), false) // This queued vsync predates dismissal.
        assertEquals(1f, book.phase, 0f)
        book.step(ns(15016), false)
        assertTrue(book.phase > 0f && book.phase < 1f)
        book.step(ns(17000), false)
        assertEquals(0f, book.phase, 0f)
        assertFalse(book.awake)
    }

    @Test fun openingRolledBackBeforePresentationDoesNotFlipTheLid() {
        val book = WidgetMotion()
        book.setMenuOpen(true, ns(80))
        book.setMenuOpen(false, ns(160))
        book.step(ns(176), false)
        assertEquals(0f, book.phase, 0f)
        assertFalse(book.awake)
        book.setMenuOpen(true, ns(200))
        book.step(ns(216), false)
        assertTrue(book.phase > 0f)
    }

    @Test fun detachAndRebindBetweenFramesUseTheActualMenuEventTimes() {
        val strokeMs = 740L
        val uninterrupted = WidgetMotion(ns(strokeMs))
        val busy = WidgetMotion(ns(strokeMs))
        for (book in listOf(uninterrupted, busy)) {
            book.setMenuOpen(true, ns(40))
            book.step(ns(320), false)
        }
        for (at in listOf(350L, 425L)) {
            val open = at == 425L
            uninterrupted.step(ns(at), false)
            uninterrupted.setMenuOpen(open, ns(at))
            busy.setMenuOpen(open, ns(at))
            if (!open) for (book in listOf(uninterrupted, busy)) book.step(ns(400), false)
        }
        for (at in listOf(441L, 500L, 1100L, 425L + strokeMs)) {
            uninterrupted.step(ns(at), false)
            busy.step(ns(at), false)
            assertEquals(uninterrupted.phase, busy.phase, .000001f)
        }
        assertEquals(1f, busy.phase, 0f)
        assertFalse(busy.awake)
    }

    @Test fun dismissAndReopenCarryTheVelocityOfTheMovingLidInBothDirections() {
        val book = WidgetMotion()
        fun pose(ms: Long): Float { book.step(ns(ms), false); return book.phase }
        book.setMenuOpen(true, ns(0))
        val before = pose(474)
        val leave = pose(475)
        book.setMenuOpen(false, ns(475))
        assertEquals(leave, pose(475), 0f)
        assertEquals(leave - before, pose(476) - leave, .0002f)
        val brakingOpen = pose(491)
        assertTrue(brakingOpen > leave)
        val beforeReturn = pose(554)
        val reopen = pose(555)
        assertTrue(reopen < brakingOpen)
        book.setMenuOpen(true, ns(555))
        assertEquals(reopen, pose(555), 0f)
        assertEquals(reopen - beforeReturn, pose(556) - reopen, .0003f)
        assertTrue(pose(571) < reopen)
        assertTrue(pose(655) > reopen)
        assertEquals(1f, pose(1600), 0f)
        assertFalse(book.awake)
    }

    @Test fun fullStrokesPickUpGentlyThenHoldHighAngularSpeedAndBrakeToRest() {
        // Independent integer time-code samples of /Armature/Cover/Skeleton/BookPlayback
        // relative to its closed CoverHinge quaternion (source time codes 0..24).
        val degrees = doubleArrayOf(0.0, .1007, .5222, 1.6075, 3.8836, 7.5296, 12.9153, 20.4470,
            31.0945, 44.3685, 59.3592, 74.8078, 90.0, 103.9296, 116.6778, 128.1409, 138.3511,
            147.5012, 155.6012, 162.5367, 168.4733, 173.3620, 176.9499, 179.1411, 180.0)
        fun angle(seek: Float): Double {
            val frame = seek.toDouble() * 24
            val left = frame.toInt().coerceAtMost(23)
            return degrees[left] + (degrees[left + 1] - degrees[left]) * (frame - left)
        }
        // Exercise the default wall-clock timing as well as a deliberately stretched stroke.
        for ((book, duration) in listOf(WidgetMotion() to ns(740), WidgetMotion(ns(1250)) to ns(1250))) {
            for (opening in listOf(true, false)) {
                val start = if (opening) 0L else duration
                book.setMenuOpen(opening, start)
                val travelled = DoubleArray(1001) { i ->
                    book.step(start + duration * i / 1000, false)
                    assertEquals("awake at $i/1000", i < 1000, book.awake)
                    val a = angle(book.phase)
                    if (opening) a else 180 - a
                }
                for (i in 1..1000) assertTrue("stalled or reversed at $i", travelled[i] > travelled[i - 1])
                fun sweep(at: Int, width: Int) = travelled[at + width] - travelled[at]
                assertTrue("gentle pickup", sweep(0, 20) < .02)
                val peakWindow = sweep(640, 80) / 5
                assertTrue("peak / mean angular speed", peakWindow / (180.0 * .016) > 3)
                assertTrue("short rise from pickup to peak", sweep(620, 15) > 8 * sweep(495, 15))
                // Five successive windows cover 59.2 ms at the default duration (old hold: 50.4 ms).
                // Integer source-time samples approximate the nonlinear hinge between those samples.
                for (at in 640 until 720 step 16) assertEquals(peakWindow, sweep(at, 16), .3)
                assertTrue("rapid brake", sweep(775, 15) > 5 * sweep(925, 15))
                assertEquals(180.0, travelled.last(), .00001)
                assertTrue(travelled[1000] - travelled[999] < .005)
            }
        }
    }

    @Test fun confirmingDuringReclosureCompletesTheReturnAndLinearTearBeforePublishing() {
        val book = WidgetMotion()
        fun frame(ms: Long) = book.step(1 + ms * 1_000_000, false)
        book.setMenuOpen(true, 1)
        frame(0); frame(1000)
        book.setMenuOpen(false, 1 + ns(1000))
        frame(1480)
        val closing = book.phase
        var papers = 0
        assertTrue(book.issue(1 + ns(1480)) { papers++ })
        assertNull(frame(1481))
        assertTrue(book.phase < closing)
        // The interrupted close must actually reopen before the tear can start.
        assertNull(frame(1560))
        assertFalse(book.tearing)
        val started = (1570L..2480L step 10).first { ms -> assertNull(frame(ms)); book.tearing }
        val torn = book.phase
        assertTrue(torn in 0f.. .01f)
        assertNull(frame(started + 300))
        assertEquals(torn + .3f, book.phase, .00001f)
        assertEquals(0, papers)
        assertNull(frame(started + 980))
        frame(started + 1000)!!.invoke()
        assertNull(frame(started + 1020))
        assertEquals(1, papers)
    }

    @Test fun issueWaitsForOpenAndForTheEntireTearEvenAcrossMissedFrames() {
        val book = WidgetMotion(lidDurationNs = ns(625))
        var issued = 0
        assertTrue(book.issue(1) { issued++ })
        assertFalse(book.issue(1) { issued++ })
        assertNull(book.step(250_000_001, false))
        assertFalse(book.tearing)
        assertNull(book.step(624_000_001, false))
        assertTrue(book.phase < 1f)
        assertFalse(book.tearing)
        assertNull(book.step(1_025_000_001, false))
        assertTrue(book.tearing)
        assertEquals(.4f, book.phase, .0001f)
        assertNull(book.step(1_075_000_001, false))
        assertNull(book.step(1_624_000_001, false))
        book.step(1_625_000_001, false)!!.invoke()
        assertEquals(1f, book.phase, 0f)
        assertNull(book.step(1_645_000_001, false))
        assertEquals(1, issued)
    }

    @Test fun stagePauseDoesNotSpendTimeHiddenOrLoseTheMovingPose() {
        val book = WidgetMotion()
        book.setMenuOpen(true, 1)
        book.step(1, false)
        book.step(475_000_001, false)
        val visible = book.phase
        book.pause()
        book.step(9_000_000_001, false)
        assertEquals(visible, book.phase, 0f)
        book.step(9_016_000_001, false)
        assertTrue(book.phase > visible)
        book.setMenuOpen(false, 9_016_000_001)
        book.step(9_032_000_001, true)
        assertEquals(0f, book.phase, 0f)
        assertFalse(book.awake)
    }

    @Test fun interruptNeverPublishesAndReducedMotionReachesTheSameTerminalPose() {
        val book = WidgetMotion()
        book.issue(1) { fail("interrupted") }
        book.step(1, false)
        book.step(1_300_000_001, false)
        book.interrupt()
        assertNull(book.step(2_500_000_001L, false))
        var issued = false
        book.issue(2_500_000_001L) { issued = true }
        book.step(2_520_000_001L, true)!!.invoke()
        assertTrue(issued)
        assertEquals(1f, book.phase, 0f)
    }

    @Test fun pressAndReleaseBetweenFramesStillCompressesThenOvershootsAndSleeps() {
        val spring = ShellPressSpring()
        spring.press(true, 100_000_000, false)
        spring.press(false, 101_000_000, false)
        spring.step(130_000_000, false)
        assertTrue(spring.scale < 1f)
        spring.step(260_000_000, false)
        assertTrue(spring.scale > 1f)
        spring.step(2_000_000_000, false)
        assertEquals(1f, spring.scale, 0f)
        assertFalse(spring.moving)
    }
}
