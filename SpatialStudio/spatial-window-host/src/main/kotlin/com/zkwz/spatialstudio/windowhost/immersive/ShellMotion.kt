package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Analytic critical damping. Every sample is evaluated from its epoch, independent of frame steps. */
internal class ShellMotion(initial: ShellPose) {
    private val start = DoubleArray(8)
    private val velocity = DoubleArray(8)
    private val goal = DoubleArray(8)
    private val sample = DoubleArray(8)
    private val speed = DoubleArray(8)
    private var startedAt = 0L
    private var sampledAt = 0L
    private var pausedAt: Long? = null
    private var current = initial
    private var targetPose = initial
    var running = false; private set
    val presented get() = current
    val linearVelocity get() = Vector3(speed[0].toFloat(), speed[1].toFloat(), speed[2].toFloat())
    init { snap(initial) }

    private fun encode(pose: ShellPose, values: DoubleArray) {
        values[0] = pose.position.x.toDouble(); values[1] = pose.position.y.toDouble(); values[2] = pose.position.z.toDouble()
        values[3] = pose.scale.toDouble()
        values[4] = pose.rotation.x.toDouble(); values[5] = pose.rotation.y.toDouble()
        values[6] = pose.rotation.z.toDouble(); values[7] = pose.rotation.w.toDouble()
    }

    fun target(value: ShellPose, nowNanos: Long, reduced: Boolean = false) {
        if (reduced) { snap(value); return }
        if (value == targetPose) return
        tick(nowNanos)
        encode(current, start)
        for (i in velocity.indices) velocity[i] = speed[i]
        encode(value, goal)
        var dot = 0.0
        for (i in 4..7) dot += start[i] * goal[i]
        if (dot < 0) for (i in 4..7) goal[i] = -goal[i]
        targetPose = value
        startedAt = pausedAt ?: nowNanos
        sampledAt = startedAt
        running = true
    }

    fun tick(nowNanos: Long): Boolean {
        if (!running || pausedAt != null || nowNanos <= sampledAt) return false
        val t = (nowNanos - startedAt).coerceAtLeast(0) / 1_000_000_000.0
        val decay = exp(-OMEGA * t)
        var settled = true
        for (i in sample.indices) {
            val delta = start[i] - goal[i]
            val c = velocity[i] + OMEGA * delta
            sample[i] = goal[i] + (delta + c * t) * decay
            speed[i] = (velocity[i] - OMEGA * c * t) * decay
            if (abs(sample[i] - goal[i]) > .00001 || abs(speed[i]) > .0001) settled = false
        }
        // Normalize on S3 and project derivative into its tangent plane. Redirection retains C1 velocity.
        var norm = 0.0; var radial = 0.0
        for (i in 4..7) norm += sample[i] * sample[i]
        norm = sqrt(norm)
        val previous = current
        if (norm < .000001) {
            current = targetPose; sampledAt = nowNanos; running = false; speed.fill(0.0)
            return previous != current
        }
        for (i in 4..7) { sample[i] /= norm; radial += sample[i] * speed[i] }
        for (i in 4..7) speed[i] = (speed[i] - sample[i] * radial) / norm
        current = if (settled) targetPose else ShellPose(Vector3(sample[0].toFloat(), sample[1].toFloat(), sample[2].toFloat()),
            Quat(sample[4].toFloat(), sample[5].toFloat(), sample[6].toFloat(), sample[7].toFloat()), sample[3].toFloat())
        sampledAt = nowNanos
        if (settled) { running = false; speed.fill(0.0) }
        return previous != current
    }

    fun pause(nowNanos: Long) { if (pausedAt == null) { tick(nowNanos); pausedAt = nowNanos } }
    fun resume(nowNanos: Long) {
        val paused = pausedAt ?: return
        val shift = (nowNanos - paused).coerceAtLeast(0)
        startedAt += shift; sampledAt += shift; pausedAt = null
    }
    fun interrupt(): ShellPose { snap(current); return current }
    /** Completes the track this motion already owns; no new epoch and no copied pose. */
    fun finish() { snap(targetPose) }
    fun snap(value: ShellPose) {
        current = value; targetPose = value; encode(value, start); encode(value, goal)
        velocity.fill(0.0); speed.fill(0.0); running = false
    }
    companion object { const val OMEGA = 16.0 }
}

internal class ShellScalarMotion(initial: Float) {
    var value = initial; private set
    private var start = initial.toDouble()
    private var velocity = 0.0
    private var speed = 0.0
    private var goal = initial.toDouble()
    private var response = ShellMotion.OMEGA
    private var epoch = 0L
    private var pausedAt: Long? = null
    var running = false; private set
    fun target(target: Float, now: Long, reduced: Boolean = false, response: Double = ShellMotion.OMEGA) {
        // Reduced motion is a real state change even towards the goal an unfinished track already holds.
        if (reduced) { this.response=response;snap(target); return }
        if (target.toDouble() == goal && response==this.response) return
        tick(now); start = value.toDouble(); velocity = speed; goal = target.toDouble(); epoch = now
        this.response=response
        running = start!=goal || speed!=0.0
    }
    /** Completes the track this scalar already owns; no new epoch and no copied goal. */
    fun finish() { snap(goal.toFloat()) }
    private fun snap(target: Float) {
        value = target; start = target.toDouble(); goal = target.toDouble()
        velocity = 0.0; speed = 0.0; running = false
    }
    fun tick(now: Long) {
        if (!running || pausedAt != null || now < epoch) return
        val t = (now - epoch) / 1_000_000_000.0
        val d = start - goal; val c = velocity + response * d; val decay = exp(-response * t)
        value = (goal + (d + c * t) * decay).toFloat()
        speed = (velocity - response * c * t) * decay
        if (abs(value - goal) < .00001 && abs(speed) < .0001) { value = goal.toFloat(); speed = 0.0; running = false }
    }
    fun pause(now: Long) { if (pausedAt == null) { tick(now); pausedAt = now } }
    fun resume(now: Long) { val paused = pausedAt ?: return; epoch += (now - paused).coerceAtLeast(0); pausedAt = null }
}

/** One-shot model entrance. Start on the first actual presentation frame, not during asset loading. */
internal class ShellObjectEntrance(private val initialScale: Float = INITIAL_SCALE) {
    private var shown = false
    private var epoch: Long? = null
    var scale = 1f
        private set
    var running = false
        private set

    fun show(reduced: Boolean) {
        if (shown) return
        shown = true
        if (reduced) return
        scale = initialScale
        running = true
    }

    fun step(now: Long, reduced: Boolean) {
        if (!running) return
        if (reduced) { finish(); return }
        val start = epoch ?: now.also { epoch = it }
        val progress = ((now - start) / DURATION_NS.toFloat()).coerceIn(0f,1f)
        if (progress >= 1f) { finish(); return }
        val remaining = 1f - progress
        scale = 1f - (1f - initialScale) * remaining * remaining * remaining
    }

    fun finish() {
        running = false
        epoch = null
        scale = 1f
    }

    companion object {
        const val DURATION_NS = 280_000_000L
        const val INITIAL_SCALE = .12f
    }
}

/** Visual compression only. A down/up pair between frames still leaves a continuous release impulse. */
internal class ShellPressSpring {
    var scale = 1f
        private set
    private var velocity = 0f
    private var target = 1f
    private var last = 0L
    val moving get() = scale != target || velocity != 0f
    val compression get() = ((1f - scale) / (1f - HELD_SCALE)).coerceIn(0f, 1f)

    fun press(down: Boolean, now: Long, reduced: Boolean) {
        step(now, reduced)
        target = if (down && !reduced) HELD_SCALE else 1f
        if (down && !reduced && velocity == 0f) velocity = -.5f
        last = now
    }

    fun step(now: Long, reduced: Boolean) {
        if (reduced) { scale = 1f; target = 1f; velocity = 0f; return }
        if (!moving || now <= last) return
        val t = (now - last) / 1_000_000_000f
        last = now
        val x = scale - target
        val v = velocity
        val c = cos(27f * t)
        val s = sin(27f * t)
        val decay = exp(-15f * t)
        scale = target + decay * (x * c + (v + 15f * x) / 27f * s)
        velocity = decay * (v * c - (15f * v + (15f * 15f + 27f * 27f) * x) / 27f * s)
        if (abs(scale - target) < .0001f && abs(velocity) < .002f) { scale = target; velocity = 0f }
    }

    private companion object { const val HELD_SCALE = .88f }
}
