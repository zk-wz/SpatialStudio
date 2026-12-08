package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class AudioOrbMotionTest {
    @Test fun silentLightHasVisibleTravelAndTurnsWithoutScaling() {
        val orb = AudioOrbMotion()
        val rest = orb.lightRotation
        val restGain = orb.flareGain
        assertTrue(restGain > .3f)
        orb.step(0, false, 0f)
        var highest = 0f; var lowest = 0f
        for (i in 1..150) {
            orb.step(i * 16_000_000L, false, 0f)
            highest = maxOf(highest, orb.lift); lowest = minOf(lowest, orb.lift)
            assertEquals(restGain, orb.flareGain, 0f)
            assertEquals(1f, orb.flareScale, 0f)
        }
        assertTrue(highest-lowest > .023f)
        assertNotEquals(rest, orb.lightRotation)
        assertEquals(1f, orb.coreScale, 0f)
        assertEquals(1f, orb.rayScale, 0f)
    }

    @Test fun attackBrightensAndExpandsBeyondTheQuietEnvelopeButASecondFaceCannotAdvanceTime() {
        val idle = AudioOrbMotion()
        val playing = AudioOrbMotion()
        idle.step(0, false, 0f); playing.step(0, false, 0f)
        for (i in 1..5) {
            val time = i * 16_000_000L
            idle.step(time, false, 0f)
            playing.step(time, false, 1f)
        }
        assertTrue(playing.lift > idle.lift + .02f)
        assertTrue(playing.rayScale > 1.27f)
        assertTrue(playing.coreScale < 1.08f)
        assertTrue(playing.flareScale > 1.30f)
        assertTrue(playing.flareGain > 1.9f * idle.flareGain)
        assertTrue(playing.pulse > idle.pulse + .55f)
        assertTrue(playing.sparkPhase > idle.sparkPhase)
        val revision = playing.revision
        val attackGain = playing.flareGain
        playing.step(80_000_000L, false, 0f)
        assertEquals(revision, playing.revision)
        for (i in 6..240) playing.step(i * 16_000_000L, false, 0f)
        assertTrue(playing.flareGain < attackGain)
        assertEquals(idle.flareGain, playing.flareGain, .0001f)
        assertEquals(idle.flareScale, playing.flareScale, .0001f)
        assertEquals(1f, playing.rayScale, .0001f)
    }

    @Test fun strongNotesJumpFromTheQuietPlayingHeightAndSettleBack() {
        val orb = AudioOrbMotion()
        for (i in 0..240) orb.step(i * 16_000_000L, false, .2f)
        val quiet = orb.lift
        var peak = quiet
        for (i in 241..253) {
            orb.step(i * 16_000_000L, false, .95f)
            peak = maxOf(peak, orb.lift)
        }
        assertTrue(peak - quiet > .060f)
        for (i in 254..380) orb.step(i * 16_000_000L, false, .2f)
        assertEquals(quiet, orb.lift, .0001f)
    }

    @Test fun aHeldSoundStopsIdleBobbingThenSilenceRestoresIt() {
        val orb = AudioOrbMotion()
        val restGain = orb.flareGain
        orb.step(0, false, 0f)
        for (i in 1..5) orb.step(i * 16_000_000L, false, .7f)
        val earlyPeak = orb.flareGain
        for (i in 6..320) orb.step(i * 16_000_000L, false, .7f)
        val steady = orb.lift
        assertTrue(steady > .012f)
        val steadyGain = orb.flareGain
        val steadyScale = orb.flareScale
        assertTrue(steadyGain > restGain && earlyPeak > steadyGain + .10f)
        assertTrue(steadyScale > 1f)
        for (i in 321..480) {
            orb.step(i * 16_000_000L, false, .7f)
            assertEquals(steady, orb.lift, .0001f)
            assertEquals(steadyGain, orb.flareGain, .0001f)
            assertEquals(steadyScale, orb.flareScale, .0001f)
        }
        var movingDown = 0f
        for (i in 481..720) {
            orb.step(i * 16_000_000L, false, 0f)
            movingDown = minOf(movingDown, orb.lift)
        }
        assertTrue(movingDown < -.011f)
    }

    @Test fun reducedMotionAndVisibilityPauseDoNotAccumulateWallClockMotion() {
        val orb = AudioOrbMotion()
        val restGain = orb.flareGain
        orb.step(0, false, 1f)
        orb.step(20_000_000L, false, 1f)
        orb.step(50_000_000L, true, 1f)
        val frozen = orb.lightRotation
        orb.step(500_000_000L, true, 1f)
        assertEquals(frozen, orb.lightRotation)
        assertEquals(0f, orb.lift, 0f)
        assertEquals(1f, orb.rayScale, 0f)
        assertEquals(restGain, orb.flareGain, 0f)
        assertEquals(1f, orb.flareScale, 0f)
        assertEquals(0f, orb.sparkPhase, 0f)
        orb.step(1_000_000_000L, false, 0f)
        assertEquals(frozen, orb.lightRotation)
        orb.step(1_016_000_000L, false, 0f)
        assertNotEquals(frozen, orb.lightRotation)
        orb.sleep()
        orb.step(30_000_000_000L, false, 1f)
        assertEquals(frozen, orb.lightRotation)
        assertEquals(0f, orb.lift, 0f)
    }

    @Test fun localLightInkKeepsPeakAndSpikesDistinctFromItsSoftBlackEdgedHalo() {
        val pixels = AudioOrbInk.pixels()
        val size = AudioOrbInk.SIZE
        fun green(pixel: Int) = pixels[pixel] ushr 8 and 0xff
        val center = green(size / 2 * (size + 1))
        var dark = 255
        var bright = 0
        for (i in 0 until 360) {
            val angle = i * PI / 180
            val x = ((1 + .72 * cos(angle)) * (size - 1) / 2).roundToInt()
            val y = ((1 + .72 * sin(angle)) * (size - 1) / 2).roundToInt()
            val v = green(y * size + x)
            dark = minOf(dark, v)
            bright = maxOf(bright, v)
        }
        assertTrue(dark > 0 && bright > 2 * dark && center > bright)
        for (i in 0 until size) {
            assertEquals(0xff000000.toInt(), pixels[i])
            assertEquals(0xff000000.toInt(), pixels[(size - 1) * size + i])
            assertEquals(0xff000000.toInt(), pixels[i * size])
            assertEquals(0xff000000.toInt(), pixels[i * size + size - 1])
        }
    }
}
