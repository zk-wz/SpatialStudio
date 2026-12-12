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

    @Test fun aColdDiscHasIdleLightAndOnlyPinsThatRespondLocally() {
        for (segments in listOf(8, 16, 32)) {
            val style = AudioDiscStyle(segments = segments)
            val shape = AudioDiscShape(style)
            val motion = AudioDiscMotion(style)
            fun footprint() = (shape.pins until shape.vertexCount).flatMap { i ->
                val at = i*5
                if ((i-shape.pins)%2 == 0) listOf(shape.vertices[at], shape.vertices[at+1], shape.vertices[at+2])
                else listOf(shape.vertices[at], shape.vertices[at+2])
            }
            val anchors = footprint()
            val rest = shape.pinTip(0)
            assertTrue(rest > 0f)
            shape.assertNoWaveGeometry()
            motion.input(silence)
            assertTrue(motion.step(0, false))
            val restInk = motion.idlePhase
            motion.step(80 * ms, false)
            assertTrue(motion.turn > 0f && motion.idlePhase != restInk && motion.idleLight == 1f)
            shape.update(motion, style.amplitude)
            shape.assertNoWaveGeometry()
            motion.input(band(0, 1f))
            for (frame in 1..20) motion.step((80+frame*10)*ms, false)
            shape.update(motion, style.amplitude)
            assertTrue(shape.pinTip(0) > rest)
            for (band in 1 until segments) assertEquals(rest, shape.pinTip(band), 0f)
            assertEquals(anchors, footprint())
            motion.clear()
            shape.update(motion, style.amplitude)
            shape.assertNoWaveGeometry()
            assertEquals(rest, shape.pinTip(0), 0f)
        }
    }

    private fun AudioDiscShape.pinTip(band: Int) = vertices[(pins + band*8 + 1)*5 + 1]

    @Test fun anIsolatedCrestReachesItsTrueHeightAndRollsIntoAdjacentValleys() {
        for (segments in listOf(8, 16, 32)) {
            val style = AudioDiscStyle(segments = segments)
            val disc = AudioDiscMotion(style)
            val shape = AudioDiscShape(style)
            disc.input(silence, band(0, 1f))
            disc.step(0, false)
            disc.step(60 * ms, false)
            shape.update(disc, style.amplitude)
            val wave = disc.active().single()
            val stationCount = shape.pins / (style.rings * 8)
            val stationPerBand = stationCount / segments
            fun height(station: Int) = shape.vertices[((wave*stationCount+station)*8)*5 + 1]
            val valley = height(stationPerBand)
            assertEquals(.005f, valley, 1e-6f)
            val crest = height(0) - valley
            assertEquals(.059f * style.amplitude * disc.levels(wave)[0], crest, 1e-6f)
            assertTrue((height(stationPerBand / 3) - valley) / crest in .54f.. .56f)
            assertTrue((height(stationPerBand * 2 / 3) - valley) / crest in .06f.. .08f)
            for (s in 1..stationPerBand) {
                assertTrue(height(s) < height(s-1))
                assertEquals(height(s), height(stationCount-s), 1e-6f)
            }
            for (s in stationPerBand until stationCount-stationPerBand) {
                assertEquals(valley, height(s), 1e-6f)
            }
        }
    }

    @Test fun aHighNeighbourStillDropsBelowTheCrestInsteadOfKeepingABroadShoulder() {
        val style = AudioDiscStyle()
        val disc = AudioDiscMotion(style)
        val shape = AudioDiscShape(style)
        disc.input(silence, band(0, 1f).also { it[1] = .7f })
        disc.step(0, false)
        disc.step(60 * ms, false)
        shape.update(disc, style.amplitude)
        val wave = disc.active().single()
        val stations = shape.pins / (style.rings * 8)
        fun rise(station: Int) = shape.vertices[((wave*stations+station)*8)*5 + 1] - .005f
        val gain = .059f*style.amplitude
        assertEquals(gain*disc.levels(wave)[0], rise(0), 1e-6f)
        assertTrue(rise(stations/style.segments) in .001f..(.85f*gain*disc.levels(wave)[1]))
    }

    @Test fun aFlatFullSpectrumUsesTheAmplitudeSliderAndFitsTheMeshAtMaximum() {
        val style = AudioDiscStyle(amplitude = .6f)
        val disc = AudioDiscMotion(style)
        val shape = AudioDiscShape(style)
        disc.input(FloatArray(GuestSpectrum.BANDS) { 1f })
        disc.step(0, false)
        disc.step(1320 * ms, false)
        val wave = disc.active().filter { disc.progress(it) > 0f }.minBy(disc::progress)
        val stride = shape.pins / style.rings * 5
        val base = wave * stride
        shape.update(disc, style.amplitude)
        val lowCrest = shape.vertices[base+1]
        val lowTip = shape.pinTip(0)
        shape.update(disc, 1.8f)

        val crest = shape.vertices[base+1]
        assertEquals(.1112f, crest, 1e-6f)
        assertEquals((lowCrest - .005f) * 3f, crest - .005f, 1e-6f)
        for (i in base+1 until base+stride step 8*5) assertEquals(crest, shape.vertices[i], 1e-6f)
        val tip = shape.pinTip(0)
        assertEquals(.1272f, tip, 1e-6f)
        assertEquals((lowTip - AudioDiscShape.meterRestTopM) * 3f, tip - AudioDiscShape.meterRestTopM, 1e-6f)
        for (band in 0 until style.segments) assertEquals(tip, shape.pinTip(band), 1e-6f)
        val bounds = AudioDiscShape.bounds
        val min = bounds.center - bounds.halfExtent
        val max = bounds.center + bounds.halfExtent
        for (i in shape.vertices.indices step 5) {
            assertTrue(shape.vertices[i] in min.x..max.x)
            assertTrue(shape.vertices[i+1] in min.y..max.y)
            assertTrue(shape.vertices[i+2] in min.z..max.z)
        }
    }

    private fun AudioDiscShape.assertNoWaveGeometry() {
        for (i in 0 until pins*5 step 5) {
            for (axis in 0..2) assertEquals(0f, vertices[i+axis], 0f)
        }
        assertNoWaveInk()
    }

    private fun AudioDiscShape.assertNoWaveInk() {
        for (i in 0 until pins step 8) for (k in 0 until 4) {
            assertEquals(0, ink[i+k] ushr 24)
            assertEquals(0, ink[i+k+4] and 0xffffff)
        }
    }

    @Test fun aWaveKeepsItsBirthProfileWhileItsCoreThinsAndTheEntireRingFades() {
        val style = AudioDiscStyle(rings = 8)
        val disc = AudioDiscMotion(style)
        val shape = AudioDiscShape(style)
        disc.input(silence, band(0, 1f)) // Preserve a transient coalesced with silence.
        fun frame(at: Long) { disc.step(at * ms, false); shape.update(disc, style.amplitude) }
        frame(0)
        val wave = disc.active().single()
        val stride = shape.pins / style.rings * 5
        val base = wave * stride
        fun radius() = (shape.vertices[base+2]+shape.vertices[base+12])*.5f
        fun width() = shape.vertices[base+2]-shape.vertices[base+12]
        fun heights() = (base+1 until base+stride step 8*5).map { shape.vertices[it] }
        fun ink() = (base+4 until base+stride step 8*5).map { shape.vertices[it] }
        fun haloHeight() = shape.vertices[base+36]-shape.vertices[base+31]
        fun contribution(): Float {
            val first = base/5
            val alpha = shape.ink[first] ushr 24
            for (s in first until first + stride/5 step 8) for (k in 0 until 4) {
                val core = shape.ink[s+k]
                val glow = shape.ink[s+k+4]
                assertEquals((alpha shl 24) or 0xffffff, core)
                assertEquals(255, glow ushr 24) // ADD fades radiance without relying on alpha.
                assertEquals(alpha * 0x010101, glow and 0xffffff)
            }
            return alpha / 255f
        }
        assertEquals(0f, contribution(), 0f)
        assertEquals(.00156f * 1.45f, width(), 1e-6f)
        frame(56)
        val profile = heights()
        val colors = ink()
        assertTrue(profile.max() > .015f && profile.min() < .006f)
        assertTrue(colors.max() > colors.min())
        assertEquals(.043f + .102f * (56f/1360f), radius(), 1e-6f)
        val innerWidth = width()
        assertEquals(.00156f * 1.45f, innerWidth, 1e-6f)
        assertEquals(1f, contribution(), 0f)
        val initialHaloHeight = haloHeight()
        disc.input(band(10, .85f))
        frame(170)
        val new = disc.active().single { it != wave }
        assertTrue(disc.levels(new)[10] > 0f && disc.liveLevels[10] > 0f)
        assertEquals(0f, disc.levels(wave)[10], 0f)
        disc.input(silence)
        frame(290)
        assertEquals(1f, contribution(), 0f)
        frame(340)
        assertEquals(1f, contribution(), 0f) // Six spacings from the rim at an eight-ring density.
        val earlyWidth = width()
        frame(680)
        val middleWidth = width()
        assertEquals(.094f, radius(), 1e-6f)
        val middle = contribution()
        assertTrue(middle in .65f.. .74f)
        shape.update(disc, .6f)
        assertEquals(profile.first() - .005f, (heights().first() - .005f)*2f, 1e-6f)
        assertEquals(middle, contribution(), 0f)
        shape.update(disc, style.amplitude)
        assertEquals(profile, heights())
        assertEquals(colors, ink())
        frame(1020)
        val lateWidth = width()
        assertTrue(innerWidth > earlyWidth && lateWidth < middleWidth)
        assertTrue(earlyWidth - middleWidth > 1.5f * (middleWidth - lateWidth))
        assertTrue(contribution() in .22f.. .27f)
        assertEquals(profile, heights())
        assertEquals(colors, ink())
        frame(1190)
        assertTrue(contribution() in .14f.. .15f)
        frame(1275)
        val rimWidth = width()
        assertEquals(.00156f * .60f, rimWidth, 1e-6f)
        assertTrue(contribution() in .07f.. .08f)
        frame(1359)
        assertEquals(.043f + .102f * (1359f/1360f), radius(), 1e-6f)
        assertEquals(rimWidth, width(), 1e-6f)
        assertEquals(initialHaloHeight, haloHeight(), 1e-6f)
        assertTrue(contribution() < .02f)
        frame(1360)
        assertFalse(wave in disc.active())
        assertEquals(0f, width(), 1e-7f)
        assertEquals(0f, contribution(), 0f)
    }

    @Test fun anOuterRingFadesByDistanceEvenWhenItIsTheOnlySurvivor() {
        for (count in listOf(8, 12, 16)) {
            val style = AudioDiscStyle(rings = count)
            val disc = AudioDiscMotion(style)
            val shape = AudioDiscShape(style)
            disc.input(silence, band(3, .8f))
            disc.step(0, false)
            val slot = disc.active().single()
            val first = slot * shape.pins/count
            val strideNs = 1_360_000_000L/count
            fun inkAt(fromRim: Double): Int {
                disc.step(1_360_000_000L - (fromRim*strideNs).toLong(), false)
                shape.update(disc, style.amplitude)
                return shape.ink[first] ushr 24
            }
            assertEquals(255, inkAt(6.0))
            assertTrue(inkAt(5.0) < 255)
            assertEquals(38, inkAt(1.0))
            assertEquals(slot, disc.active().single())
            assertTrue(inkAt(.5) in 18..20)
            assertEquals(0, inkAt(0.0))
        }
    }

    private fun AudioDiscMotion.active() = (0 until ringCount).filter { progress(it) >= 0f }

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
        assertTrue(disc.liveLevels[16] > 0f)
    }

    @Test fun motionKeepsItsCadenceAcrossDisplayStallsAndSilenceDoesNotBackfillTheRim() {
        for ((count, interval) in listOf(8 to 170_000_000L, 12 to 113_333_333L, 16 to 85_000_000L)) {
            val disc = AudioDiscMotion(AudioDiscStyle(rings = count))
            disc.input(band(5, .6f))
            disc.step(0, false)
            val observation = interval * 2 + 30 * ms
            disc.step(observation, false)
            val ages = disc.active().map(disc::progress).sorted()
            assertEquals(3, ages.size)
            for (i in ages.indices) assertEquals((i*interval+30*ms)/1_360_000_000f, ages[i], 1e-6f)
            disc.input(silence)
            disc.step(observation + 10 * ms, false)
            disc.step(interval * 4, false)
            assertEquals(3, disc.active().size) // No new waves from the release envelope.
            assertTrue(disc.step(interval * 4 + 1360 * ms, false))
            assertTrue(disc.active().isEmpty())
        }
        val disc = AudioDiscMotion()
        disc.input(silence, band(5, .6f))
        disc.step(0, false)
        val captured = disc.levels(disc.active().single())[5]
        assertTrue(captured > 0f)
        disc.input(band(11, .7f))
        disc.step(328 * ms, false)
        val oldest = disc.active().maxBy(disc::progress)
        assertEquals(captured, disc.levels(oldest)[5], 0f)
        assertEquals(0f, disc.levels(oldest)[11], 0f)
        val fresh = disc.active().minBy(disc::progress)
        assertTrue(disc.levels(fresh)[11] > 0f && disc.progress(fresh) < .01f)
    }

    @Test fun sustainedSoundReusesTheExpiringSlotAtTheDefaultDensity() {
        val disc = AudioDiscMotion()
        disc.input(band(5, .6f))
        disc.step(0, false)
        disc.step(1359 * ms, false)
        assertEquals(12, disc.active().size)
        disc.step(1360 * ms, false)
        val ages = disc.active().map(disc::progress).sorted()
        assertEquals(12, ages.size)
        for (i in ages.indices) assertEquals(i/12f, ages[i], 1e-6f)
    }

    @Test fun changingDensityPreservesPhysicalProgressAndTheStoredHighBand() {
        val disc = AudioDiscMotion()
        val high = silence.lastIndex
        disc.input(silence, band(high, .8f))
        disc.step(0, false)
        disc.step(900 * ms, false)
        val first = disc.active().single()
        val peak = disc.levels(first)[high]
        val progress = disc.progress(first)
        for ((count, segments) in listOf(12 to 8, 8 to 8, 16 to 16, 12 to 32)) {
            disc.resize(count, segments)
            val only = disc.active().single()
            assertEquals(progress, disc.progress(only), 0f)
            assertEquals(peak, disc.levels(only).last(), 0f)
            assertTrue(disc.levels(only).dropLast(1).all { it == 0f })
        }
    }

    @Test fun reducedReadoutGroupsEverySourceBandAtAllThreeDensities() {
        for (segments in listOf(8, 16, 32)) {
            val disc = AudioDiscMotion(AudioDiscStyle(segments = segments))
            for (source in silence.indices) {
                disc.input(band(source, .8f))
                disc.step((500 + source) * ms, true)
                val levels = disc.liveLevels
                for (i in 0 until segments) {
                    if (i == source * segments / silence.size) assertTrue(levels[i] in .30f.. .41f)
                    else assertEquals(0f, levels[i], 0f)
                }
            }
        }
    }

    @Test fun calibrationBalancesThePictureNotTheSignalDrivingTheLight() {
        val bass = AudioDiscMotion()
        val treble = AudioDiscMotion()
        bass.input(band(1, .7f)); treble.input(band(27, .7f))
        bass.step(0, false); treble.step(0, false)
        assertEquals(bass.orbDrive, treble.orbDrive, 0f)
        assertTrue(treble.liveLevels[27] > 1.5f*bass.liveLevels[1])

        val ceiling = AudioDiscMotion()
        ceiling.input(FloatArray(GuestSpectrum.BANDS) { 1f })
        ceiling.step(0, true)
        for (value in ceiling.liveLevels) assertEquals(.45f, value, 0f)
    }

    @Test fun aNewFrequencyBurstsEvenWithTheSameOverallLevel() {
        val disc = AudioDiscMotion()
        val light = AudioOrbMotion()
        val bass = band(1, .9f)
        disc.input(bass)
        for (frame in 0..300) {
            val time = frame * 10 * ms
            disc.step(time, false)
            light.step(time, false, disc.orbDrive, disc.flareOnset)
        }
        val drive = disc.orbDrive
        val heldGain = light.flareGain
        val heldLift = light.lift
        disc.input(bass.copyOf().also { it[20] = .7f })
        disc.step(3010 * ms, false)
        light.step(3010 * ms, false, disc.orbDrive, disc.flareOnset)
        assertEquals(drive, disc.orbDrive, 1e-6f)
        assertEquals(heldLift, light.lift, .0001f)
        assertTrue(light.flareGain > heldGain + .16f)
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

    @Test fun anIsolatedQuietPulseStopsEmittingButItsWaveFinishesAndLeavesNoOuterGeometry() {
        val style = AudioDiscStyle()
        val disc = AudioDiscMotion(style)
        val shape = AudioDiscShape(style)
        disc.input(silence, band(7, .0026f))
        assertTrue(disc.step(0, false))
        val wave = disc.active().single()
        assertTrue(disc.step(680 * ms, false))
        shape.update(disc, style.amplitude)
        assertEquals(wave, disc.active().single())
        assertEquals(0f, disc.liveLevels[7], 0f)
        assertTrue(disc.levels(wave)[7] > 0f)
        assertTrue(disc.step(1360 * ms, false))
        shape.update(disc, style.amplitude)
        assertTrue(disc.active().isEmpty())
        shape.assertNoWaveGeometry()
        val angle = disc.turn
        assertTrue(disc.step(2000 * ms, false))
        assertTrue(disc.turn != angle && disc.idleLight == 1f)
        disc.input(band(2, .8f))
        disc.step(2100 * ms, false)
        assertEquals(0f, disc.progress(disc.active().single()), 0f)
        shape.update(disc, style.amplitude)
        shape.assertNoWaveInk() // A recycled slot is invisible on its exact birth frame.
    }

    @Test fun reducedMotionLeavesALiveReadoutWithoutSpinningOrReplayingDeferredWaves() {
        val disc = AudioDiscMotion()
        disc.input(band(1, .9f))
        assertTrue(disc.step(0, false))
        val angle = disc.turn
        assertFalse(disc.step(16 * ms, true))
        assertTrue(disc.liveLevels[1] > 0f && disc.liveLevels[1] < .9f)
        assertTrue(disc.active().isEmpty())
        disc.input(silence)
        assertFalse(disc.step(32 * ms, true))
        assertEquals(angle, disc.turn, 0f)
        for (i in 3..20) assertTrue(disc.step(i * 16 * ms, false))
        assertTrue(disc.turn != angle)
        assertTrue(disc.active().isEmpty())
    }

    @Test fun liftingTheDiscAboveTheEyesExposesItsUndersideInsteadOfTiltingTheGroup() {
        val viewer = Vector3.ZERO
        val previous = EulerAngles(yaw = -25f).toQuat()
        val up = Vector3(0f, 1f, 0f)
        for (elevation in listOf(-1f, 1f)) {
            val center = Vector3(-.3f, elevation, -.35f)
            val facing = uprightFacing(center, viewer, previous)
            assertEquals(1f, facing.rotateVector(up).y, .00001f)
            val normal = facing.rotateVector(up)
            assertEquals(1f,normal.y,.00001f)
            assertEquals(elevation < 0f, Vector3.dot(normal, viewer - center) > 0f)
        }
    }
}
