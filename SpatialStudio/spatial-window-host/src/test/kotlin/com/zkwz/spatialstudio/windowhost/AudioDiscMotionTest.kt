package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDiscMotionTest {
    private val silence = FloatArray(GuestSpectrum.BANDS)
    private val ms = 1_000_000L
    private fun band(index: Int, level: Float) = silence.copyOf().also { it[index] = level }

    @Test fun renderedCollarAndPinsStraddleTheRestingWireAndTrackItsLocalCrest() {
        for (segments in listOf(8, 16, 32)) {
            val style = AudioDiscStyle(segments = segments)
            val shape = AudioDiscShape(style)
            val motion = AudioDiscMotion(style)
            // Sample the actual interleaved mesh at the driven azimuth (+Z) and the opposite one.
            fun profile(sign: Int): FloatArray {
                val v = shape.vertices
                var wire = Float.NaN
                var collarLow = Float.POSITIVE_INFINITY; var collarHigh = Float.NEGATIVE_INFINITY
                var pinsLow = Float.POSITIVE_INFINITY; var pinsHigh = Float.NEGATIVE_INFINITY
                for (i in v.indices step 5) {
                    val halfWidth = if (i >= shape.pins*5) .0016f else .00001f
                    if (kotlin.math.abs(v[i]) > halfWidth) continue
                    val y = v[i+1]
                    when (v[i+2] * sign) {
                        in .0239f.. .0271f -> { collarLow = minOf(collarLow, y); collarHigh = maxOf(collarHigh, y) }
                        in .032f.. .036f -> { pinsLow = minOf(pinsLow, y); pinsHigh = maxOf(pinsHigh, y) }
                        in .04377f.. .04379f -> wire = y // Outer core vertex lies on the wire's centre plane.
                    }
                }
                return floatArrayOf(wire, collarLow, collarHigh, pinsLow, pinsHigh)
            }
            assertEquals(8 * segments, shape.vertexCount - shape.pins) // Two four-corner faces per bar.
            val rest = profile(1)
            for (foot in listOf(1, 3)) {
                assertTrue(rest[foot+1] > rest[foot])
                assertEquals(rest[0], (rest[foot]+rest[foot+1])*.5f, 1e-6f)
            }
            motion.input(band(0, 1f))
            for (frame in 0..16) motion.step(frame*10*ms, false)
            for (gain in listOf(.6f, style.amplitude, 1.8f)) {
                shape.update(motion, gain)
                val driven = profile(1)
                val quiet = profile(-1)
                assertTrue(driven[0] > rest[0] + .01f)
                assertTrue(driven[2] > driven[0] && driven[2]-driven[0] < rest[2]-rest[0])
                assertTrue(driven[4]-driven[2] > .2f*(driven[0]-rest[0]))
                for (foot in listOf(1, 3)) {
                    assertEquals(rest[foot], driven[foot], 1e-6f)
                    assertEquals(rest[foot+1], quiet[foot+1], 1e-6f)
                }
            }
            motion.clear()
            shape.update(motion, style.amplitude)
            org.junit.Assert.assertArrayEquals(rest, profile(1), 1e-6f)
        }
    }

    @Test fun independentClicksFollowTheSameSmoothedTraceOutToTheRimIn320ms() {
        val disc = AudioDiscMotion()
        val treble = silence.lastIndex
        val mid = 10
        val highTrace = FloatArray(64)
        val midTrace = FloatArray(64)
        // The latest buffer was already silent before display. Neither the peak nor its angle is lost.
        disc.input(silence, band(treble, 1f))
        for (frame in highTrace.indices) {
            if (frame == 9) disc.input(silence, band(mid, .65f))
            assertTrue(disc.step(frame * 8 * ms, false))
            highTrace[frame] = disc.levels(0)[treble]
            midTrace[frame] = disc.levels(0)[mid]
            val past = frame - 40 // 40 × 8 ms to the outside, independent of physical ring density
            val rim = disc.levels(disc.ringCount - 1)
            assertEquals(if (past >= 0) highTrace[past] else 0f, rim[treble], .00001f)
            assertEquals(if (past >= 0) midTrace[past] else 0f, rim[mid], .00001f)
            assertEquals(0f, rim[0], 0f)
        }
        assertTrue(highTrace[0] > 0f && highTrace[0] < highTrace[1] && highTrace[1] < highTrace[2])
        assertEquals(0f, midTrace[8], 0f)
        assertTrue(midTrace[12] > .1f && midTrace[20] < midTrace[12])
    }

    @Test fun sharedFacesSeeOneFrameAndDoNotConsumeANewInputOnTheSameTimestamp() {
        val disc = AudioDiscMotion()
        disc.input(band(1, .8f))
        disc.step(0, false)
        val revision = disc.revision
        val angle = disc.turn
        disc.input(silence, band(16, .7f))
        assertTrue(disc.step(0, false))
        assertEquals(revision, disc.revision)
        assertEquals(angle, disc.turn, 0f)
        assertTrue(disc.step(16 * ms, false))
        assertTrue(disc.levels(0)[16] > 0f)
    }

    @Test fun skippedDisplayCallbacksPreserveWaveTimingWithoutPreloadingAFreshHitIntoTheRim() {
        val regular = AudioDiscMotion()
        val skipped = AudioDiscMotion()
        for (disc in listOf(regular, skipped)) {
            disc.input(silence, band(5, .6f))
            disc.step(0, false)
        }
        for (i in 1..41) regular.step(i * 8 * ms, false)
        skipped.input(silence, band(11, .7f))
        skipped.step(328 * ms, false)
        for (ring in 0 until regular.ringCount) {
            assertEquals(regular.levels(ring)[5], skipped.levels(ring)[5], .00001f)
        }
        assertTrue(skipped.levels(skipped.ringCount - 1)[5] > .1f)
        assertTrue(skipped.levels(0)[11] > 0f)
        assertEquals(0f, skipped.levels(skipped.ringCount - 1)[11], 0f)
    }

    @Test fun changingDensityPreservesTheTravellingTrebleWaveAtTheRim() {
        val disc = AudioDiscMotion()
        val high = silence.lastIndex
        disc.input(silence, band(high, .8f))
        for (i in 0..41) disc.step(i * 8 * ms, false)
        val rim = disc.levels(disc.ringCount - 1)[high]
        assertTrue(rim > .1f)
        for ((count, segments) in listOf(8 to 8, 16 to 16, 12 to 32)) {
            disc.resize(count, segments)
            val outer = disc.levels(count-1)
            assertEquals(rim, outer.last(), .00001f)
            assertTrue(outer.dropLast(1).all { it == 0f })
        }
    }

    @Test fun reducedReadoutGroupsEverySourceBandAtAllThreeDensities() {
        for (segments in listOf(8, 16, 32)) {
            val disc = AudioDiscMotion(AudioDiscStyle(segments = segments))
            for (source in silence.indices) {
                disc.input(band(source, .8f))
                disc.step((500 + source) * ms, true)
                val levels = disc.levels(0)
                for (i in 0 until segments) {
                    assertEquals(if (i == source * segments / silence.size) .36f else 0f, levels[i], .00001f)
                }
            }
        }
    }

    @Test fun angularInkHasSelectiveHotCoresAndNoWrapSeam() {
        val first = 0xff130bea.toInt()
        val last = 0xffff7400.toInt()
        val ink = AudioDiscPalette.pixels(first, last)
        fun sample(station: Int, row: Int = AudioDiscPalette.HEIGHT / 2): Int {
            val x = (AudioDiscPalette.u(station, 96) * AudioDiscPalette.WIDTH).toInt()
            return ink[row * AudioDiscPalette.WIDTH + x]
        }
        val firstCore = sample(0)
        val lastCore = sample(48)
        assertTrue((firstCore and 255) > (firstCore ushr 16 and 255))
        assertTrue((lastCore ushr 16 and 255) == 255 && (lastCore and 255) in 1..127)
        assertEquals(firstCore, sample(96))
        val shoulder = sample(48, AudioDiscPalette.HEIGHT / 3)
        assertTrue((shoulder ushr 16 and 255) in 1..200 && (shoulder and 255) < 8)
        for (i in 1..47) assertEquals(sample(i), sample(96-i))
        assertEquals(0xff000000.toInt(), sample(24, 0))
    }

    @Test fun angularGradientTakesTheShortHueArcAndKeepsComplementaryInkChromatic() {
        fun middle(a: Int, b: Int): DiscHsv {
            val ink = AudioDiscPalette.pixels(a, b)
            val index = AudioDiscPalette.WIDTH * (AudioDiscPalette.HEIGHT / 2) + AudioDiscPalette.WIDTH / 2
            return DiscHsv.fromArgb(ink[index])
        }
        val red = middle(0xffff002b.toInt(), 0xffff2b00.toInt()) // 350° → 10° through red
        assertTrue((red.hue < 2f || red.hue > 358f) && red.saturation > .6f)
        val complementary = middle(0xffff0000.toInt(), 0xff00ffff.toInt())
        assertTrue(complementary.value > .98f && complementary.saturation > .6f)
        assertEquals(240f, middle(0xff808080.toInt(), 0xff0000ff.toInt()).hue, 1f)
    }

    @Test fun nearBlackInkHasNoWhitePedestalOrBrightHalo() {
        val black = 0xff000000.toInt()
        val dim = 0xff302010.toInt()
        val ink = AudioDiscPalette.pixels(black, dim)
        for (y in 0 until AudioDiscPalette.HEIGHT) {
            assertEquals(black, ink[y * AudioDiscPalette.WIDTH])
            val edge = ink[(y+1) * AudioDiscPalette.WIDTH - 1]
            assertTrue((edge ushr 16 and 255) <= 48 && (edge and 255) <= 16)
        }
        assertEquals(dim, ink[(AudioDiscPalette.HEIGHT / 2 + 1) * AudioDiscPalette.WIDTH - 1])
    }

    @Test fun equalEndpointInkLightsOnlyAtTheDrivenBandAndAfterTravelToTheRim() {
        val red = 0xffff0000.toInt()
        val ink = AudioDiscPalette.pixels(red, red)
        val disc = AudioDiscMotion()
        fun color(ring: Int, band: Int): Int {
            val e = AudioDiscPalette.excitation(.04f * disc.levels(ring)[band])
            val y = (AudioDiscPalette.ridgeV(e) * AudioDiscPalette.HEIGHT).toInt()
            return ink[y * AudioDiscPalette.WIDTH]
        }
        val quiet = color(0, 5)
        assertTrue((quiet ushr 16 and 255) in 1..65 && (quiet and 255) == 0)
        disc.input(band(5, 1f))
        for (i in 0..10) disc.step(i * 10 * ms, false)
        val peak = color(0, 5)
        assertTrue((peak ushr 16 and 255) == 255 && (peak and 255) > 0)
        assertEquals(quiet, color(0, 6))
        assertEquals(quiet, color(disc.ringCount-1, 5))
        for (i in 11..42) disc.step(i * 10 * ms, false)
        assertEquals(peak, color(disc.ringCount-1, 5))
        assertEquals(quiet, color(disc.ringCount-1, 6))
        disc.clear()
        assertEquals(quiet, color(0, 5))
        assertEquals(quiet, color(disc.ringCount-1, 5))
    }

    @Test fun brighterAtHigherCrestsWithoutChangingHueOrLiftingTheGaps() {
        val ink = AudioDiscPalette.pixels(0xff10ccff.toInt(), 0xff10ccff.toInt())
        fun at(v: Float) = DiscHsv.fromArgb(ink[(v * AudioDiscPalette.HEIGHT).toInt() * AudioDiscPalette.WIDTH])
        fun crest(metres: Float) = at(AudioDiscPalette.ridgeV(AudioDiscPalette.excitation(metres)))
        val low = crest(.003f)
        val high = crest(.019f)
        assertTrue(high.value > low.value * 1.7f)
        assertEquals(low.hue, high.hue, 2f)
        assertEquals(low.saturation, high.saturation, .10f)
        assertTrue(at(.16f).value < at(.32f).value && at(.32f).value < at(.5f).value)
        assertEquals(0f, at(0f).value, 0f)
    }

    @Test fun aQuietImpulseDoesNotSleepUntilItsLastDelayedCrestHasPassed() {
        val disc = AudioDiscMotion()
        disc.input(silence, band(7, .0026f))
        for (i in 0..40) assertTrue(disc.step(i * 8 * ms, false))
        assertEquals(0f, disc.levels(0)[7], 0f)
        assertTrue(disc.levels(disc.ringCount - 1)[7] > 0f)
    }

    @Test fun isolatedBassAndOneSilentFrameSettleTheSpinAndEveryEcho() {
        val disc = AudioDiscMotion()
        disc.input(band(2, .8f))
        assertTrue(disc.step(0, false))
        val turn = disc.turn
        disc.input(silence)
        for (i in 1..120) disc.step(i * 16 * ms, false)
        assertTrue((0 until disc.ringCount).all { ring -> disc.levels(ring).all { it == 0f } })
        val settled = disc.turn
        assertTrue(settled > turn)
        val revision = disc.revision
        assertFalse(disc.step(3_000 * ms, false))
        assertEquals(revision, disc.revision)
        assertEquals(settled, disc.turn, 0f)
    }

    @Test fun reducedMotionLeavesALiveReadoutWithoutSpinningOrReplayingDeferredWaves() {
        val disc = AudioDiscMotion()
        disc.input(band(1, .9f))
        assertTrue(disc.step(0, false))
        val angle = disc.turn
        assertFalse(disc.step(16 * ms, true))
        assertTrue(disc.levels(0)[1] > 0f && disc.levels(0)[1] < .9f)
        disc.input(silence)
        assertFalse(disc.step(32 * ms, true))
        for (i in 3..20) assertFalse(disc.step(i * 16 * ms, false))
        assertEquals(angle, disc.turn, 0f)
        assertTrue((1 until disc.ringCount).all { ring -> disc.levels(ring).all { it == 0f } })
    }

    @Test fun liftingTheDiscAboveTheEyesExposesItsUndersideInsteadOfTiltingTheGroup() {
        val viewer = Vector3.ZERO
        val previous = EulerAngles(yaw = -25f).toQuat()
        val up = Vector3(0f, 1f, 0f)
        for (elevation in listOf(-1f, 1f)) {
            val center = Vector3(-.3f, elevation, -.35f)
            val facing = discFacing(center, viewer, previous)
            assertEquals(1f, facing.rotateVector(up).y, .00001f)
            val normal = facing.times(discTopTilt).rotateVector(up)
            assertTrue(normal.y > .90f)
            assertEquals(elevation < 0f, Vector3.dot(normal, viewer - center) > 0f)
        }
    }
}
