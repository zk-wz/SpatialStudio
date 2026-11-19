package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

internal data class ShellSnapProjection(val u: Double, val v: Double, val t: Double)
internal data class ShellSnapSection(val y: Double, val radial: Double, val v: Double)

/** t=0 is the viewer and t=1 is the sampled point on the window. */
internal class ShellSnapRay(eye: Vector3, x: Double, y: Double, z: Double,
    private val radius: Double, frontReach: Double) {
    private val eyeX = eye.x.toDouble()
    private val eyeY = eye.y.toDouble()
    private val eyeZ = eye.z - radius
    private val dx = x - eyeX
    private val dy = y - eyeY
    private val dz = z - eye.z
    private val horizontalSpeedSquared = dx * dx + dz * dz
    private val horizontalDot = eyeX * dx + eyeZ * dz
    private val originRadiusSquared = eyeX * eyeX + eyeZ * eyeZ
    val limit = 1.0 + frontReach / sqrt(horizontalSpeedSquared + dy * dy)

    private fun radialSquaredAt(t: Double): Double {
        val x = eyeX + dx * t
        val z = eyeZ + dz * t
        return x * x + z * z
    }

    /** Exclude parts of the meridian outside both the ray's height and radial range. */
    fun overlapsBand(bottom: Double, top: Double, minRadiusSquared: Double,
        maxRadiusSquared: Double, end: Double): Boolean {
        var first = 0.0
        var last = end
        if (dy == 0.0) {
            if (eyeY < bottom || eyeY > top) return false
        } else {
            val a = (bottom - eyeY) / dy
            val b = (top - eyeY) / dy
            first = maxOf(first, minOf(a, b))
            last = minOf(last, maxOf(a, b))
            if (last < first) return false
        }
        if (horizontalSpeedSquared == 0.0)
            return originRadiusSquared in minRadiusSquared..maxRadiusSquared
        val closest = (-horizontalDot / horizontalSpeedSquared).coerceIn(first, last)
        return radialSquaredAt(closest) <= maxRadiusSquared &&
            maxOf(radialSquaredAt(first), radialSquaredAt(last)) >= minRadiusSquared
    }

    /** A straight meridian segment revolves into a cone, cylinder, or horizontal annulus. */
    fun intersect(from: ShellSnapSection, to: ShellSnapSection, halfAngle: Double,
        end: Double = limit): ShellSnapProjection? {
        val height = to.y - from.y
        val radialSpan = to.radial - from.radial
        fun hit(t: Double, fraction: Double): ShellSnapProjection? {
            if (!(t > 0.0 && t <= end && fraction >= -1e-9 && fraction <= 1.0 + 1e-9)) return null
            val angle = atan2(eyeX + dx * t, -(eyeZ + dz * t))
            if (abs(angle) > halfAngle) return null
            return ShellSnapProjection(angle * radius, from.v + (to.v - from.v) * fraction.coerceIn(0.0, 1.0), t)
        }
        if (height == 0.0) {
            if (dy == 0.0 || radialSpan == 0.0) return null
            val t = (from.y - eyeY) / dy
            return hit(t, (sqrt(radialSquaredAt(t)) - from.radial) / radialSpan)
        }
        fun hitAt(t: Double) = hit(t, (eyeY + dy * t - from.y) / height)
        val slope = radialSpan / height
        val radialAtEye = from.radial + (eyeY - from.y) * slope
        val radialSpeed = dy * slope
        val a = horizontalSpeedSquared - radialSpeed * radialSpeed
        val b = horizontalDot - radialAtEye * radialSpeed
        val c = originRadiusSquared - radialAtEye * radialAtEye
        if (a == 0.0) return if (b == 0.0) null else hitAt(-c / (2 * b))
        val discriminant = b * b - a * c
        if (discriminant < 0.0) return null
        // Compute the two roots without subtracting nearly equal magnitudes.
        val q = -b - Math.copySign(sqrt(discriminant), b)
        if (q == 0.0) return hitAt(-b / a)
        val first = q / a
        val second = c / q
        return hitAt(minOf(first, second)) ?: hitAt(maxOf(first, second))
    }
}
