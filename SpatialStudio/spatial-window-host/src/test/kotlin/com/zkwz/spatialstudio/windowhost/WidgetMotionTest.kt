package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class WidgetMotionTest {
    @Test fun scanningAcrossBooksDoesNotFlipLidsOrChargeDwellFromOneTrackingSample() {
        val a = WidgetMotion(1f)
        val b = WidgetMotion(1f)
        val dwell = WidgetHoverDwell<WidgetMotion> { book, open -> book.hovered = open }
        fun aim(book: WidgetMotion?, ms: Long, sampleMs: Long = ms) =
            dwell.sample(book, sampleMs * 1_000_000L, ms * 1_000_000L)
        aim(a, 0); aim(a, 80); aim(a, 140); aim(b, 150)
        assertFalse(a.hovered)
        aim(b, 210, 150); aim(b, 400, 150); aim(b, 660, 150)
        assertFalse(b.hovered)
        // Editing is an immediate operation even before automatic opening qualifies.
        b.editing = true
        b.step(320_000_000L, true)
        assertEquals(1f, b.phase, 0f)
        b.editing = false
        aim(a, 700); aim(a, 880); aim(a, 1050); aim(a, 1199)
        assertFalse(a.hovered)
        aim(a, 1200)
        assertTrue(a.hovered)
        aim(null, 1220); aim(a, 1260)
        assertTrue(a.hovered)
        aim(b, 1300); aim(null, 1350); aim(b, 1400); aim(null, 1470)
        assertFalse(a.hovered)
        assertFalse(b.hovered)
    }

    @Test fun movingCoverUsesBothMeshFacesButNotEmptyBoundsOrAHitBehindAnOccluder() {
        // A single face in the USD mesh bind frame: the other half of its box is empty.
        val lid = DeskNoteCoverTriangles(floatArrayOf(-.5f, 0f, -.23f, .5f, 0f, -.23f, -.5f, 2f, -.23f), intArrayOf(0, 1, 2))
        val toward = Vector3(1f, 0f, 0f)
        val eye = Vector3(-1f, -.25f, -.5f)
        assertEquals(.8514315f, lid.nearest(eye, toward, 2f), .00001f)
        assertEquals(1.1485685f, lid.nearest(Vector3(1f, eye.y, eye.z), -toward, 2f), .00001f)
        assertEquals(2f, lid.nearest(Vector3(-1f, .55f, -.3f), toward, 2f), 0f)
        assertEquals(.6f, lid.nearest(eye, toward, .6f), 0f)
    }

    @Test fun hoverReversesFromVisiblePhaseAndTheEditorHoldsItOpen() {
        val book = WidgetMotion(1f)
        book.hovered = true
        book.step(1, false)
        book.step(400_000_001, false)
        assertEquals(.4f, book.phase, .0001f)
        book.hovered = false
        book.step(510_000_001, false)
        assertEquals(.29f, book.phase, .0001f)
        book.editing = true
        book.step(1_510_000_001, false)
        assertEquals(1f, book.phase, 0f)
        assertFalse(book.awake)
    }

    @Test fun issueWaitsForOpenAndForTheEntireTearEvenAcrossMissedFrames() {
        val book = WidgetMotion(.5f)
        var issued = 0
        assertTrue(book.issue { issued++ })
        assertFalse(book.issue { issued++ })
        book.step(1, false)
        assertNull(book.step(250_000_001, false))
        assertFalse(book.tearing)
        assertNull(book.step(900_000_001, false))
        assertTrue(book.tearing)
        assertEquals(.4f, book.phase, .0001f)
        assertNull(book.step(1_450_000_001, false))
        book.step(2_000_000_001, false)!!.invoke()
        assertEquals(1f, book.phase, 0f)
        assertNull(book.step(2_020_000_001, false))
        assertEquals(1, issued)
    }

    @Test fun interruptNeverPublishesAndReducedMotionReachesTheSameTerminalPose() {
        val book = WidgetMotion(1f)
        book.issue { fail("interrupted") }
        book.step(1, false)
        book.step(1_300_000_001, false)
        book.interrupt()
        assertNull(book.step(2_500_000_001L, false))
        var issued = false
        book.issue { issued = true }
        book.step(2_520_000_001L, true)!!.invoke()
        assertTrue(issued)
        assertEquals(1f, book.phase, 0f)
    }

    @Test fun pressAndReleaseBetweenFramesStillCompressesThenOvershootsAndSleeps() {
        val spring = WidgetPressSpring()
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
