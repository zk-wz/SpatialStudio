package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.roundToLong

internal data class WidgetBounds(val center: Vector3, val half: Vector3)

private const val DEFAULT_LID_STROKE_NS = 740_000_000L
private const val TEAR_DURATION_NS = 1_000_000_000L

// DeskNote.bundle → BookPlayback → CoverHinge/Quat (packing can renumber the binary assets).
// Each pair is a source time (24 time codes/s) and its angular distance from closed.
// The packed one-axis quaternion track interpolates between these monotone keys.
private val hingeFrames = doubleArrayOf(0.0, 1.3, 2.2, 3.0, 3.8, 4.5, 5.2, 5.6, 5.9, 6.5, 7.0,
    7.5, 8.0, 8.5, 9.0, 9.6, 11.4, 12.0, 12.7, 13.4, 14.1, 14.9, 15.6, 16.4, 17.2,
    18.0, 18.8, 19.6, 20.4, 21.1, 21.9, 22.6, 23.3, 24.0)
private val hingeDegrees = doubleArrayOf(0.0, .130873, .634009, 1.607476, 3.266940, 5.425349,
    8.371272, 10.456078, 12.228304, 16.350341, 20.446954, 25.380253, 31.094452, 37.464949,
    44.368455, 53.179744, 80.987198, 90.000002, 99.944025, 109.243614, 117.916812, 127.085040,
    134.476291, 142.225937, 149.259679, 155.601210, 161.280003, 166.306993, 170.639632,
    173.815700, 176.690988, 178.503390, 179.619322, 180.0)

private fun hingeSeek(fraction: Double): Double {
    val angle = fraction * 180
    val key = hingeDegrees.binarySearch(angle)
    if (key >= 0) return hingeFrames[key] / 24
    val right = -key - 1
    val left = right - 1
    val u = (angle - hingeDegrees[left]) / (hingeDegrees[right] - hingeDegrees[left])
    return (hingeFrames[left] + (hingeFrames[right] - hingeFrames[left]) * u) / 24
}

/** Timing is in fractions of a full stroke; speed is a fraction of the peak before normalization. */
private object LidStroke {
    private const val PICKUP_END = .48
    private const val RAMP_END = .64
    private const val HOLD = .083
    private const val PICKUP_SPEED = .024
    private const val RISE = RAMP_END - PICKUP_END
    private const val HOLD_END = RAMP_END + HOLD
    private const val BRAKE = 1.0 - HOLD_END

    // Integrate angular speed, not clip time. Normalizing by the area preserves 180° of travel
    // when adjusting the pickup, main rise, peak hold or total wall-clock duration.
    private const val PICKUP_AREA = PICKUP_END * PICKUP_SPEED * (2.0 / 3)
    private const val RAMP_AREA = PICKUP_AREA + RISE * (PICKUP_SPEED + 1) / 2
    private const val PEAK = 1.0 / (RAMP_AREA + HOLD + BRAKE / 2)

    private fun smooth(u: Double) = u * u * (3 - 2 * u)
    private fun smoothArea(u: Double) = u * u * u * (1 - .5 * u)

    fun travel(t: Double): Double = when {
        t < PICKUP_END -> {
            val u = t / PICKUP_END
            PEAK * PICKUP_END * PICKUP_SPEED * u * u * (1 - u / 3)
        }
        t < RAMP_END -> {
            val u = (t - PICKUP_END) / RISE
            PEAK * (PICKUP_AREA + RISE * (PICKUP_SPEED * u + (1 - PICKUP_SPEED) * smoothArea(u)))
        }
        t < HOLD_END -> PEAK * (RAMP_AREA + t - RAMP_END)
        else -> 1 - PEAK * BRAKE * smoothArea((1 - t) / BRAKE)
    }

    fun speed(t: Double): Double = when {
        t < PICKUP_END -> { val u = t / PICKUP_END; PEAK * PICKUP_SPEED * u * (2 - u) }
        t < RAMP_END -> PEAK * (PICKUP_SPEED + (1 - PICKUP_SPEED) * smooth((t - PICKUP_END) / RISE))
        t < HOLD_END -> PEAK
        else -> PEAK * smooth((1 - t) / BRAKE)
    }

    fun entry(travelled: Double): Double {
        var low = 0.0; var high = 1.0
        repeat(32) {
            val mid = (low + high) * .5
            if (travel(mid) < travelled) low = mid else high = mid
        }
        return (low + high) * .5
    }
}

private class LidPlayback(private val strokeNs: Long) {
    var phase = 0.0
        private set
    private var fraction = 0.0 // Angular fraction, independent of the nonlinear source clip.
    private var speed = 0.0 // Angular fraction per full-stroke duration, including reversal tangents.
    private var opening = false
    private var entry = 0.0
    private var elapsedNs = strokeNs
    private var durationNs = strokeNs
    private var from = 0.0
    private var fromSpeed = 0.0
    private var blend = 0.0

    fun restsAt(open: Boolean) = opening == open && elapsedNs == durationNs
    fun continueStroke(dt: Long) { advance(opening, dt, false) }

    /** Returns unspent frame nanoseconds for the separately clocked one-shot. */
    fun advance(open: Boolean, dt: Long, reduced: Boolean): Long {
        val goal = if (open) 1.0 else 0.0
        if (reduced || (open != opening && fraction == goal && speed == 0.0)) {
            opening = open; elapsedNs = durationNs; fraction = goal; phase = goal; speed = 0.0
            return dt
        }
        if (open != opening) {
            val atRest = restsAt(opening)
            opening = open
            entry = if (atRest) 0.0 else LidStroke.entry(if (open) fraction else 1 - fraction)
            durationNs = (strokeNs * (1.0 - entry)).roundToLong()
            elapsedNs = 0L
            from = fraction; fromSpeed = speed
            // The first Bézier handle is from + speed * blend / 3. Shorten the
            // blend near a stop rather than clipping its pose or flipping its velocity.
            blend = minOf(1 - entry, when {
                atRest -> 0.0
                speed > 0.0 -> minOf(.14, 3 * (1 - fraction) / speed)
                speed < 0.0 -> minOf(.14, -3 * fraction / speed)
                else -> .14
            })
        }
        val remaining = durationNs - elapsedNs
        if (dt >= remaining) {
            elapsedNs = durationNs; fraction = goal; phase = goal; speed = 0.0
            return dt - remaining
        }
        elapsedNs += dt
        val age = elapsedNs.toDouble() / strokeNs
        val t = entry + age
        val travel = LidStroke.travel(t)
        val incoming = if (open) travel else 1 - travel
        val incomingSpeed = if (open) LidStroke.speed(t) else -LidStroke.speed(t)
        if (age < blend) {
            val u = age / blend
            val left = 1.0 - u
            val weight = u * u * (3 - 2 * u)
            fraction = from + (incoming - from) * weight + fromSpeed * age * left * left
            speed = (incoming - from) * 6 * u * left / blend + incomingSpeed * weight + fromSpeed * left * (1 - 3 * u)
        } else {
            fraction = incoming; speed = incomingSpeed
        }
        phase = hingeSeek(fraction)
        return 0L
    }
}

/** State belongs to a placed widget, not to one renderer (the portal mirrors sample the very same phase). */
internal class WidgetMotion(lidDurationNs: Long = DEFAULT_LID_STROKE_NS) {
    val spring = ShellPressSpring()
    private var menuOpen = false
    private var last = Long.MIN_VALUE
    private var completion: (() -> Unit)? = null
    private val lid = LidPlayback(lidDurationNs)
    private var tearNs = 0L
    var tearing = false
        private set
    var phase = 0f
        private set
    val issuing get() = completion != null
    val awake get() = spring.moving || issuing || tearing || !lid.restsAt(menuOpen)

    // Between frames only the last presented stroke is moving. A bind rolled back
    // before its first frame must not start an invisible stroke. Never rewind for a queued vsync.
    private fun elapsed(now: Long): Long {
        val before = last
        if (now <= before) return 0L
        last = now
        return if (before == Long.MIN_VALUE) 0L else now - before
    }

    fun setMenuOpen(open: Boolean, now: Long) {
        if (menuOpen == open) return
        if (!issuing && !tearing) lid.continueStroke(elapsed(now))
        menuOpen = open
    }

    fun issue(now: Long, onComplete: () -> Unit): Boolean {
        if (issuing || tearing) return false
        lid.continueStroke(elapsed(now))
        completion = onComplete
        return true
    }

    fun pause() { last = Long.MIN_VALUE }

    fun interrupt() {
        completion = null
        if (tearing) { tearing = false; phase = 1f }
        pause()
    }

    /** Only the business callback is returned; the caller writes the terminal pose before dispatching it. */
    fun step(now: Long, reduced: Boolean): (() -> Unit)? {
        val dt = elapsed(now)
        spring.step(now, reduced)
        if (tearing && !issuing) { tearing = false; phase = 1f }
        if (!tearing) {
            val opening = menuOpen || issuing
            val unused = lid.advance(opening, dt, reduced)
            phase = lid.phase.toFloat()
            if (!issuing || !lid.restsAt(true)) return null
            tearing = true
            tearNs = unused
        } else tearNs += dt
        // F1..61 at 60 fps. F43..54 fade, F55..57 invisible reset, F61 opaque at home.
        // This interval follows source time, independently of the lid's duration and reversals.
        phase = if (reduced) 1f else (tearNs.toDouble() / TEAR_DURATION_NS).coerceIn(0.0, 1.0).toFloat()
        if (reduced || tearNs >= TEAR_DURATION_NS) return completion.also { completion = null }
        return null
    }
}
