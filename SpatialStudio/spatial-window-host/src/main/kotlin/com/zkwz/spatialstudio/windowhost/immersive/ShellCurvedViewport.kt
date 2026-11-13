package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * One surface of revolution for the unbounded desktop. [u] is the unwrapped arc coordinate of a
 * column, [focusU] the row's current focus on that same arc. Every member keeps a static surface
 * pose; a focus change only applies one shared rotation, so relative positions and headings survive.
 * The visible arc is finite: members fade near its edge and are hidden once they pass the eye plane.
 */
internal class ShellCurvedViewport(preferences: DesktopPreferences) {
    data class Projection(val pose: ShellPose, val local: ShellPose, val comfortable: Boolean)
    private val distance = preferences.distanceM.toDouble()
    private val horizontal = preferences.horizontalCurvature.toDouble()
    private val vertical = preferences.verticalCurvature.toDouble()
    private val flat = horizontal == 0.0
    /** Horizontal arc radius; the flat limit is handled before any use. */
    private val radius = if (flat) Double.POSITIVE_INFINITY else distance / horizontal

    /** Bounded, flatter vertical profile; it only feeds the horizontal radius, never a pitch. */
    private fun verticalSag(y: Double): Double {
        val sag = vertical * y * y / (2 * distance)
        return distance * sag / (distance + sag)
    }

    /**
     * Static surface pose before the row transform. The horizontal section is a circle of
     * [radius]; its radius at height y is `radius - verticalSag(y)`, so the surface stays one
     * continuous revolution instead of two added depths. The heading follows the horizontal
     * tangent; at the default curvature that tangent points at the reading point.
     */
    internal fun surface(u: Double, y: Double): ShellPose {
        val sag = verticalSag(y)
        if (flat) return ShellPose(Vector3(u.toFloat(), y.toFloat(), sag.toFloat()))
        val theta = u / radius
        val rho = radius - sag
        val x = rho * sin(theta)
        val z = sag + rho * 2 * sin(theta / 2).pow(2)
        return ShellPose(Vector3(x.toFloat(), y.toFloat(), z.toFloat()),
            EulerAngles(0f, (-theta * 180 / PI).toFloat(), 0f).toQuat())
    }

    /**
     * Row transform around the surface axis. It maps `surface(u, y)` to `surface(u - focusU, y)`,
     * so the focused column lands on the forward axis with zero yaw and every other member keeps
     * its distance and relative heading. The flat limit is a pure horizontal translation.
     */
    internal fun rowTransform(focusU: Double): ShellPose {
        if (flat) return ShellPose(Vector3(-focusU.toFloat(), 0f, 0f))
        val phi = focusU / radius
        return ShellPose(Vector3((-radius * sin(phi)).toFloat(), 0f, (radius - radius * cos(phi)).toFloat()),
            EulerAngles(0f, (phi * 180 / PI).toFloat(), 0f).toQuat())
    }

    /**
     * One point on a folded row. The row's local [localY] is measured in the same centred
     * coordinates as [ShellRect.y]; the maximum row height maps it to the segment from the lower
     * boundary. Fold pitch positions the row but never tilts the window, and horizontal focus
     * translates the row along one shared cylinder without yaw. Every panel therefore keeps world
     * up and faces forward: equal-width columns at the same u share x/z across rows, and all
     * horizontal/vertical edges stay parallel.
     */
    internal fun foldPoint(u: Double, localY: Double, focusU: Double, fold: ShellRowFold): ShellPose {
        val v = localY + fold.height / 2
        val y = fold.lowerY + v * cos(fold.pitch)
        val z = fold.lowerZ + v * sin(fold.pitch)
        val theta = if (flat) 0.0 else u / radius
        val focusTheta = if (flat) 0.0 else focusU / radius
        // The horizontal cylinder is shared by every row. Focus is a rigid translation along the
        // curve, not a rotation: subtracting the focused point's x/z keeps the target column at
        // x=0 while preserving every relative edge gap and every panel's upright orientation.
        val x = if (flat) u - focusU else radius * (sin(theta) - sin(focusTheta))
        val worldZ = if (flat) z else z + radius * ((1 - cos(theta)) - (1 - cos(focusTheta)))
        return ShellPose(Vector3(x.toFloat(), y.toFloat(), worldZ.toFloat()))
    }

    fun project(rect: ShellRect, u: Double, focusU: Double, reference: ShellPose,
        fold: ShellRowFold): Projection? {
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.width.isFinite() || !rect.height.isFinite() || rect.width <= 0 || rect.height <= 0)
            return null
        if (!u.isFinite() || !focusU.isFinite() || !fold.lowerY.isFinite() ||
            !fold.lowerZ.isFinite() || !fold.pitch.isFinite() || !fold.height.isFinite()) return null
        val local = foldPoint(u, rect.y, focusU, fold)
        val pose = reference.compose(local)
        var comfortable = true
        for (sx in 0..1) for (sy in 0..1) {
            val p = local.position + local.rotation.rotateVector(Vector3(
                ((sx * 2 - 1) * rect.width / 2).toFloat(), ((sy * 2 - 1) * rect.height / 2).toFloat(), 0f))
            val d = distance - p.z
            if (d <= .1) { comfortable = false; continue }
            val yaw = atan2(p.x.toDouble(), d)
            val pitch = atan2(p.y.toDouble(), hypot(p.x.toDouble(), d))
            if (abs(yaw) > COMFORT_YAW || abs(pitch) > COMFORT_PITCH) comfortable = false
        }
        return Projection(pose, local, comfortable)
    }

    /** A complete comfortable target never scrolls. Otherwise find the nearest legal focus. */
    fun navigate(rect: ShellRect, u: Double, currentFocus: Double, reference: ShellPose,
        fold: ShellRowFold): Double? {
        if (project(rect, u, currentFocus, reference, fold)?.comfortable == true) return currentFocus
        if (project(rect, u, u, reference, fold)?.comfortable != true) return u
        var outside = currentFocus
        var inside = u
        repeat(48) {
            val middle = outside + (inside - outside) / 2
            if (project(rect, u, middle, reference, fold)?.comfortable == true) inside = middle else outside = middle
        }
        return inside
    }

    /** True when the two thick oriented envelopes actually intersect. */
    fun intersects(a: Projection, aRect: ShellRect, b: Projection, bRect: ShellRect): Boolean {
        val first = obb(a, aRect)
        val second = obb(b, bRect)
        val delta = second.center - first.center
        val axes = ArrayList<Vector3>(15)
        for (axis in first.axes) axes += axis
        for (axis in second.axes) axes += axis
        for (x in first.axes) for (y in second.axes) cross(x, y)?.let { axes += it }
        for (axis in axes) {
            val length = sqrt(dot(axis, axis))
            if (length < 1e-6) continue
            val unit = axis * (1f / length)
            val distance = abs(dot(delta, unit))
            var radius = 0f
            for (i in 0 until 3) radius += abs(dot(first.axes[i], unit)) * first.half[i]
            for (i in 0 until 3) radius += abs(dot(second.axes[i], unit)) * second.half[i]
            if (distance > radius + 1e-4f) return false
        }
        return true
    }

    private class Obb(val center: Vector3, val axes: Array<Vector3>, val half: FloatArray)

    private fun obb(projection: Projection, rect: ShellRect): Obb {
        val rotation: Quat = projection.local.rotation
        return Obb(projection.local.position, arrayOf(
            rotation.rotateVector(Vector3(1f, 0f, 0f)),
            rotation.rotateVector(Vector3(0f, 1f, 0f)),
            rotation.rotateVector(Vector3(0f, 0f, 1f)),
        ), floatArrayOf((rect.width / 2).toFloat(), (rect.height / 2).toFloat(), .01f))
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3): Vector3? {
        val x = a.y * b.z - a.z * b.y
        val y = a.z * b.x - a.x * b.z
        val z = a.x * b.y - a.y * b.x
        return if (x * x + y * y + z * z < 1e-12f) null else Vector3(x, y, z)
    }

    private companion object {
        private val COMFORT_YAW = 32.0 * PI / 180
        private val COMFORT_PITCH = 22.0 * PI / 180
    }
}
