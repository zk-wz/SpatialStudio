package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import kotlin.math.PI
import kotlin.math.atan2

/** Upright +Z points along the horizontal line from a spatial center toward the viewer. */
internal fun uprightFacing(center: Vector3, viewer: Vector3, previous: Quat): Quat {
    val x = viewer.x - center.x
    val z = viewer.z - center.z
    val yaw = if (x == 0f && z == 0f) previous.toEulerAngles().yaw else atan2(x, z) * (180f / PI.toFloat())
    return EulerAngles(yaw = yaw).toQuat()
}

/** One source envelope and one display clock for every copy, including portal mirrors. */
internal class AudioDiscMotion(style: AudioDiscStyle = AudioDiscStyle()) {
    private class Wave(segments: Int) {
        val birthBands = FloatArray(GuestSpectrum.BANDS)
        var levels = FloatArray(segments)
        var bornAt = EMPTY
        var progress = -1f
    }

    private var waves = Array(style.rings) { Wave(style.segments) }
    var liveLevels = FloatArray(style.segments); private set
    val ringCount get() = waves.size
    var turn = 0f; private set
    var idlePhase = 0f; private set
    var idleLight = 0f; private set
    var revision = 0L; private set
    private val latest = FloatArray(GuestSpectrum.BANDS)
    private val peaks = FloatArray(GuestSpectrum.BANDS)
    private val target = FloatArray(GuestSpectrum.BANDS)
    private val transient = FloatArray(GuestSpectrum.BANDS)
    private val envelope = FloatArray(GuestSpectrum.BANDS)
    private var livePeak = 0f
    val orbDrive get() = livePeak
    var flareOnset = 0f; private set
    private var lastBirth = EMPTY
    private var nextSample = 0L
    private var lastFrame = EMPTY
    private var running = false
    private var dirty = false
    private var reducedMode = false

    /** Borrowed until the next step or density change. Negative progress is an empty slot. */
    fun levels(ring: Int): FloatArray = waves[ring].levels
    fun progress(ring: Int): Float = waves[ring].progress

    fun resize(count: Int, segments: Int) {
        if (count != ringCount) {
            val kept = waves.filter { it.bornAt != EMPTY }.sortedByDescending { it.bornAt }
            waves = Array(count) { kept.getOrNull(it) ?: Wave(segments) }
        }
        if (segments != liveLevels.size) {
            liveLevels = FloatArray(segments)
            if (reducedMode) group(latest, liveLevels, .45f) else group(envelope, liveLevels)
            for (wave in waves) {
                wave.levels = FloatArray(segments)
                if (wave.bornAt != EMPTY) group(wave.birthBands, wave.levels)
            }
        }
        revision++
    }

    fun clear() {
        latest.fill(0f); peaks.fill(0f)
        clearTravel()
        turn = 0f; idlePhase = 0f; idleLight = 0f; dirty = false; revision++
    }

    private fun clearTravel() {
        for (wave in waves) {
            wave.bornAt = EMPTY
            wave.progress = -1f
        }
        liveLevels.fill(0f); envelope.fill(0f); transient.fill(0f); target.fill(0f)
        livePeak = 0f; flareOnset = 0f; lastBirth = EMPTY; lastFrame = EMPTY; running = false
    }

    fun input(levels: FloatArray, peaks: FloatArray = levels) {
        levels.copyInto(latest)
        for (i in peaks.indices) this.peaks[i] = maxOf(this.peaks[i], peaks[i])
        dirty = true
    }

    fun step(now: Long, reduced: Boolean): Boolean {
        if (reduced != reducedMode) {
            reducedMode = reduced; dirty = true; clearTravel()
        }
        if (reduced) {
            if (!dirty && !running) return false
            idleLight = 0f
            group(latest, liveLevels, .45f)
            peaks.fill(0f); dirty = false; revision++
            return false
        }
        // Portal draws share this clock; the second draw must not consume a new input.
        if (now == lastFrame) return true
        val elapsed = if (lastFrame == EMPTY) 0L else now - lastFrame
        if (!running) nextSample = now
        lastFrame = now
        if (dirty || running) {
            // Only work through the time that can still affect a surviving wave or envelope.
            val skipped = (now - nextSample) / SAMPLE_NS - CATCH_UP_SAMPLES
            if (skipped > 0) nextSample += skipped * SAMPLE_NS
            if (nextSample <= now) {
                do {
                    val at = nextSample
                    nextSample += SAMPLE_NS
                    sample(at, dirty && nextSample > now)
                } while (nextSample <= now)
                group(envelope, liveLevels)
            }
            var travelling = false
            for (wave in waves) {
                if (wave.bornAt == EMPTY) continue
                val age = now - wave.bornAt
                if (age >= TRAVEL_NS) {
                    wave.bornAt = EMPTY
                    wave.progress = -1f
                } else {
                    wave.progress = age.toFloat() / TRAVEL_NS
                    travelling = true
                }
            }
            running = travelling || livePeak > 0f || dirty
        }
        val active = minOf(1f, livePeak * 10f)
        val dt = minOf(elapsed, MAX_TURN_STEP_NS) / 1_000_000_000f
        turn = (turn + dt * (1.8f + (1.2f + 3f * livePeak) * active)) % 360f
        idleLight = 1f - active
        // Same frame clock; meter ink updates at 25 Hz, never a second audio or timer stream.
        idlePhase = ((now / 40_000_000L) % 150L) * (2f * PI.toFloat() / 150f)
        revision++
        return true
    }

    private fun sample(at: Long, fresh: Boolean) {
        if (fresh) latest.copyInto(target)
        var audible = false
        livePeak = 0f
        var onset = 0f
        for (i in envelope.indices) {
            val peak = if (fresh) peaks[i] else 0f
            // A short peak coalesced with a silent sample can still start a wave. Envelope
            // decay alone cannot: a silent interval just lets already-started waves finish.
            if (maxOf(target[i], peak) >= SOUND_FLOOR) audible = true
            val drive = maxOf(target[i], transient[i], peak)
            val goal = if (drive < SOUND_FLOOR) 0f else drive
            val previous = envelope[i]
            if (fresh) onset = maxOf(onset, goal - previous)
            val v = previous + (goal - previous) * if (goal > previous) .36f else .12f
            envelope[i] = if (goal == 0f && v < .00015f) 0f else v
            transient[i] = if (goal > 0f) maxOf(transient[i], peak) * .72f else 0f
            livePeak = maxOf(livePeak, envelope[i])
        }
        // A new band can have a sharp attack even when another band holds the overall peak steady.
        flareOnset = maxOf(onset, flareOnset * .88f)
        if (fresh) { peaks.fill(0f); dirty = false }
        if (!audible) return
        val due = if (lastBirth == EMPTY) at else lastBirth + TRAVEL_NS / ringCount
        if (at < due) return
        val wave = waves.firstOrNull { it.bornAt == EMPTY || at - it.bornAt >= TRAVEL_NS } ?: return
        val scheduled = if (at - due < SAMPLE_NS) due else at
        // Integer division can put the nominal birth a few nanoseconds before the slot expires.
        val birth = if (wave.bornAt == EMPTY) scheduled else maxOf(scheduled, wave.bornAt + TRAVEL_NS)
        envelope.copyInto(wave.birthBands)
        group(wave.birthBands, wave.levels)
        wave.bornAt = birth
        lastBirth = birth
    }

    private fun group(bands: FloatArray, out: FloatArray, gain: Float = 1f) {
        val group = GuestSpectrum.BANDS / out.size
        var band = 0
        for (i in out.indices) {
            var level = 0f
            repeat(group) {
                val measured = bands[band]
                val weight = DISPLAY_BALANCE[band++]
                val shown = measured / (measured + (1f-measured)*weight)
                level = maxOf(level, shown)
            }
            out[i] = level * gain
        }
    }

    private companion object {
        const val EMPTY = Long.MIN_VALUE
        const val SAMPLE_NS = 10_000_000L
        const val TRAVEL_NS = 1_360_000_000L
        const val MAX_TURN_STEP_NS = 1_440_000_000L
        const val CATCH_UP_SAMPLES = TRAVEL_NS / SAMPLE_NS + 128
        const val SOUND_FLOOR = .002f

        // Smooth, bounded display-only curve from the median of 15 recordings' band P90s.
        // Leave real silence and full scale where they are; retain the last AAC-edge band untreated.
        val DISPLAY_BALANCE = floatArrayOf(
            1.6933517f, 1.7956845f, 1.7014484f, 1.6255761f, 1.4258815f, 1.2555290f, 1.1597687f, 1.1257840f,
            1.1322687f, 1.1296984f, 1.1203700f, 1.1092994f, 1.1263984f, 1.1325243f, 1.0710088f, 1.0119351f,
            .9958214f, .9932956f, .9698671f, .9457021f, .9379095f, .9270927f, .9149999f, .8875143f,
            .8354897f, .7874975f, .7470882f, .7001207f, .6970754f, .7372487f, .7514877f, 1f,
        )
    }
}
