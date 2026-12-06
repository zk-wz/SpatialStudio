package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import kotlin.math.PI
import kotlin.math.atan2

/** The model's +Y normal tips slightly toward its logical +Z front, independently of group yaw. */
internal val discTopTilt = EulerAngles(16f, 0f, 0f).toQuat()

/** Yaw the group (including its menu), never pitch the platter toward the eyes. */
internal fun discFacing(center: Vector3, viewer: Vector3, previous: Quat): Quat {
    val x = viewer.x - center.x
    val z = viewer.z - center.z
    val yaw = if (x == 0f && z == 0f) previous.toEulerAngles().yaw else atan2(x, z) * (180f / PI.toFloat())
    return EulerAngles(yaw = yaw).toQuat()
}

/** One source envelope and one display clock for every copy, including portal mirrors. */
internal class AudioDiscMotion(style: AudioDiscStyle = AudioDiscStyle()) {
    // Keep the original bands and a fixed 320 ms delay line. Density changes can immediately
    // re-sample the wave already travelling towards the rim, without restarting the reader.
    private val history = Array(TRAVEL_SAMPLES + 2) { FloatArray(GuestSpectrum.BANDS) }
    private var rings = Array(style.rings) { FloatArray(style.segments) }
    val ringCount get() = rings.size
    var turn = 0f; private set
    var revision = 0L; private set
    private val latest = FloatArray(GuestSpectrum.BANDS)
    private val peaks = FloatArray(GuestSpectrum.BANDS)
    private val target = FloatArray(GuestSpectrum.BANDS)
    private val transient = FloatArray(GuestSpectrum.BANDS)
    private var phase = 0f
    private var slot = 0
    private var samplesUntilSilent = 0
    private var sampleEnd = 0L
    private var lastFrame = Long.MIN_VALUE
    private var dirty = false
    private var reducedMode = false

    /** Borrowed until the next step or density change. */
    fun levels(ring: Int): FloatArray = rings[ring]

    fun resize(count: Int, segments: Int) {
        if (count == rings.size && segments == rings[0].size) return
        rings = Array(count) { FloatArray(segments) }
        if (reducedMode) presentReduced() else present()
        revision++
    }

    fun clear() {
        latest.fill(0f); peaks.fill(0f)
        clearTravel()
        turn = 0f; dirty = false; revision++
    }

    private fun clearTravel() {
        history.forEach { it.fill(0f) }; rings.forEach { it.fill(0f) }
        transient.fill(0f); target.fill(0f)
        phase = 0f
        samplesUntilSilent = 0; lastFrame = Long.MIN_VALUE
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
        if (!dirty && samplesUntilSilent == 0) return false
        if (reduced) {
            presentReduced()
            peaks.fill(0f); dirty = false; revision++
            return false
        }
        // A second face can observe the frame, but it must not consume an intervening audio callback.
        if (now == lastFrame) return true
        val elapsed = if (samplesUntilSilent == 0) {
            sampleEnd = now - SAMPLE_NS / 2
            SAMPLE_NS / 2
        } else now - lastFrame
        lastFrame = now
        if (now >= sampleEnd) {
            val due = (now - sampleEnd) / SAMPLE_NS + 1
            sampleEnd += due * SAMPLE_NS
            // After a stall, settle the old signal and fill the delay line. Never backdate new audio
            // through all of the skipped frames; only the most recent display interval can contain it.
            val fresh = if (dirty) minOf(2L, due).toInt() else 0
            repeat(minOf(due - fresh, history.size + 128L).toInt()) { sample() }
            if (dirty) {
                latest.copyInto(target)
                for (i in peaks.indices) transient[i] = maxOf(transient[i], peaks[i])
                peaks.fill(0f); dirty = false
                repeat(fresh) { sample() }
            }
        }
        phase = 1f - (sampleEnd - now).toFloat() / SAMPLE_NS
        val peak = present()
        turn = (turn + minOf(elapsed, TRAVEL_NS) / 1_000_000_000f * (3f + 3f * peak) * minOf(1f, peak * 10f)) % 360f
        revision++
        return samplesUntilSilent > 0 || dirty
    }

    private fun sample() {
        val previous = history[slot]
        slot = (slot + 1) % history.size
        val live = history[slot]
        var audible = false
        for (i in live.indices) {
            val drive = maxOf(target[i], transient[i])
            val goal = if (drive < .002f) 0f else drive
            // A coalesced peak still excites the attack, but cannot teleport the visible line to its apex.
            transient[i] = if (transient[i] < .002f) 0f else transient[i] * .72f
            val v = previous[i] + (goal - previous[i]) * if (goal > previous[i]) .36f else .12f
            live[i] = if (goal == 0f && v < .00015f) 0f else v
            if (live[i] > 0f) audible = true
        }
        samplesUntilSilent = if (audible) history.size else maxOf(0, samplesUntilSilent - 1)
    }

    private fun present(): Float {
        var peak = 0f
        for (r in rings.indices) {
            // Display time minus fractional radial delay. The outside always sees the same
            // 320 ms trail whether there are eight, twelve, or sixteen physical rings.
            val delay = r * TRAVEL_SAMPLES
            var index = (slot + history.size - delay / rings.lastIndex) % history.size
            var t = phase - (delay % rings.lastIndex).toFloat() / rings.lastIndex
            if (t < 0f) {
                index = if (index == 0) history.lastIndex else index - 1
                t += 1f
            }
            val after = history[index]
            val before = history[if (index == 0) history.lastIndex else index - 1]
            val out = rings[r]
            val group = GuestSpectrum.BANDS / out.size
            var band = 0
            for (i in out.indices) {
                var level = 0f
                repeat(group) {
                    level = maxOf(level, before[band] + (after[band] - before[band]) * t)
                    band++
                }
                out[i] = level
                peak = maxOf(peak, level)
            }
        }
        return peak
    }

    private fun presentReduced() {
        val live = rings[0]
        val group = GuestSpectrum.BANDS / live.size
        var band = 0
        for (i in live.indices) {
            var level = 0f
            repeat(group) { level = maxOf(level, latest[band++]) }
            live[i] = .45f * level
        }
    }

    companion object {
        private const val SAMPLE_NS = 10_000_000L
        private const val TRAVEL_SAMPLES = 32
        private const val TRAVEL_NS = TRAVEL_SAMPLES * SAMPLE_NS
    }
}
