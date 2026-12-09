package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** Ease only the discontinuity of a contact change. The live resolved target still follows input. */
internal class ShellSnapMotion {
    private var offset: ShellPose? = null
    private var started = 0L
    val running get() = offset != null

    fun begin(from: ShellPose, target: ShellPose, now: Long) {
        offset = if (from == target) null else target.relative(from)
        started = now
    }

    fun clear() { offset = null }

    fun sample(target: ShellPose, now: Long, reduced: Boolean): ShellPose {
        val delta = offset ?: return target
        val progress = ((now - started) / DURATION_NS.toFloat()).coerceIn(0f, 1f)
        if (reduced || progress >= 1f) { clear(); return target }
        // Cubic ease-out with a finite endpoint and no overshoot.
        val left = (1f - progress).let { it * it * it }
        val q = delta.rotation
        val sign = if (q.w < 0f) -1f else 1f
        val rotation = Quat(q.x * sign * left, q.y * sign * left, q.z * sign * left,
            1f + (q.w * sign - 1f) * left).normalize()
        return target.compose(ShellPose(delta.position * left, rotation, 1f + (delta.scale - 1f) * left))
    }

    companion object { const val DURATION_NS = 200_000_000L }
}
