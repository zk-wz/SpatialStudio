package com.zkwz.spatialstudio.windowhost

/** Three non-pinching fingers, each ordered MCP/PIP/DIP/tip. Missing joints remain unknown. */
internal object HandFingerShape {
    fun extension(fingers: GestureFingerExtensions): Float? = if (
        fingers.middle < 0f || fingers.ring < 0f || fingers.little < 0f
    ) null else (fingers.middle + fingers.ring + fingers.little) / 3f

    fun extension(points: List<HandMotionPoint?>): Float? {
        if (points.any { it == null }) return null
        var total = 0f
        for (finger in 0..2) {
            val i = finger * 4
            val a = points[i]!!; val b = points[i + 1]!!; val c = points[i + 2]!!; val d = points[i + 3]!!
            val length = a.distance(b) + b.distance(c) + c.distance(d)
            if (length == 0f) return null
            total += a.distance(d) / length
        }
        return total / 3f
    }
}
