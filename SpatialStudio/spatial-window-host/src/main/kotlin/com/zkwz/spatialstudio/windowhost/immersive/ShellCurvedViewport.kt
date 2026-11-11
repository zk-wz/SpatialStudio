package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * Double logical coordinates are rebased before conversion to Stage floats. The horizontal profile
 * is the circle of the working distance around the reading point, so a visible row keeps one
 * distance; past the readable arc a bounded tail keeps distant columns ordered and in front of the
 * head. Comfort guides explicit navigation, not body visibility. Complete envelopes still certify
 * layout.
 */
internal class ShellCurvedViewport(
    preferences: DesktopPreferences,
    /**
     * A tiled row stays upright: zero pitch for every member. Its own y still feeds the flatter
     * vertical profile, so stacking changes depth without tilting the panel.
     */
    private val uprightRow: Boolean = false,
) {
    data class Projection(val pose: ShellPose, val local: ShellPose, val comfortable: Boolean)
    private val distance = preferences.distanceM.toDouble()
    private val horizontal = preferences.horizontalCurvature.toDouble()
    private val vertical = preferences.verticalCurvature.toDouble()
    /** Past this angle a member is edge-on; the tail only has to keep it ordered and in front. */
    private val arcLimit = PI / 3
    private val arcEdge = distance * sin(arcLimit)

    /**
     * The exact circle of radius [distance] keeps every visible member at one distance. [horizontal]
     * scales its sag (1 is the true circle, 0 a flat row). Beyond [arcLimit] a C1 hyperbolic tail
     * approaches the head plane without crossing it, so wide rows never wrap behind the viewer.
     */
    private fun horizontalDepth(x: Double): Double {
        if (horizontal == 0.0) return 0.0
        val ax = abs(x)
        if (ax <= arcEdge) return horizontal * (distance - sqrt(distance * distance - ax * ax))
        val edgeZ = horizontal * (distance - distance * cos(arcLimit))
        val slope = horizontal * tan(arcLimit)
        val length = (distance - edgeZ) / slope
        return edgeZ + (distance - edgeZ) * (ax - arcEdge) / (length + ax - arcEdge)
    }

    /** Vertical stays flatter and bounded; a row never pitches, it only gains depth with height. */
    private fun verticalDepth(y: Double): Double {
        val sag = vertical * y * y / (2 * distance)
        return distance * sag / (distance + sag)
    }

    private fun depth(x: Double, y: Double) = horizontalDepth(x) + verticalDepth(y)

    fun project(rect: ShellRect, originX: Double, originY: Double, reference: ShellPose): Projection? {
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.width.isFinite() || !rect.height.isFinite() || rect.width <= 0 || rect.height <= 0)
            return null
        val x = rect.x - originX
        val y = rect.y - originY
        if (!x.isFinite() || !y.isFinite()) return null
        val px = x
        val py = y
        val z = depth(px, py)
        if (!z.isFinite()) return null
        val depth = distance - z
        val yaw = atan2(-px, depth)
        // A tiled row keeps the panel normal horizontal; vertical curvature only moves its depth.
        val pitch = if (uprightRow) 0.0 else atan2(py, hypot(px, depth))
        val local = ShellPose(Vector3(px.toFloat(), py.toFloat(), z.toFloat()),
            EulerAngles((pitch * 180 / PI).toFloat(), (yaw * 180 / PI).toFloat(), 0f).toQuat())
        val pose = reference.compose(local)
        for (sx in 0..1) for (sy in 0..1) {
            val p = local.position + local.rotation.rotateVector(Vector3(
                ((sx * 2 - 1) * rect.width / 2).toFloat(), ((sy * 2 - 1) * rect.height / 2).toFloat(), 0f))
            val d = distance - p.z
            if (d <= .1) return Projection(pose,local,false)
            val cyaw = abs(atan2(p.x.toDouble(), d)) * 180 / PI
            val cpitch = abs(atan2(p.y.toDouble(), hypot(p.x.toDouble(), d))) * 180 / PI
            if(cyaw>32 || cpitch>22)return Projection(pose,local,false)
        }
        return Projection(pose,local,true)
    }

    /** Explicit center: the target becomes the viewport origin; no NaN marker exists. */
    fun center(rect: ShellRect, reference: ShellPose): Double? =
        rect.x.takeIf { project(rect, rect.x, 0.0, reference) != null }

    /** A complete comfortable target never scrolls. Otherwise find the nearest legal offset. */
    fun navigate(rect: ShellRect, currentX: Double, reference: ShellPose): Double? {
        if (project(rect, currentX, 0.0, reference)?.comfortable == true) return currentX
        if (project(rect, rect.x, 0.0, reference)?.comfortable != true) return center(rect,reference)
        var outside = currentX
        var inside = rect.x
        repeat(48) {
            val middle = outside + (inside - outside) / 2
            if (project(rect, middle, 0.0, reference)?.comfortable == true) inside = middle else outside = middle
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
}

