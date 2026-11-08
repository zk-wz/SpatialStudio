package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * Double logical coordinates are rebased before conversion to Stage floats. Horizontal and vertical
 * arcs are separable; the full oriented envelope (title, accessory and thickness) is used for both
 * the comfortable-domain test and pairwise collision.
 */
internal class ShellCurvedViewport(private val preferences: DesktopPreferences) {
    data class Projection(val pose: ShellPose, val local: ShellPose, val comfortable: Boolean, val preview: Boolean)
    private val distance = preferences.distanceM.toDouble()
    private val horizontal = preferences.horizontalCurvature.toDouble()
    private val vertical = preferences.verticalCurvature.toDouble()

    private fun arc(length: Double, curvature: Double): Pair<Double, Double> {
        if (curvature == 0.0) return length to 0.0
        val angle = length * curvature / distance
        // 2*sin(a/2)^2 avoids catastrophic cancellation around zero curvature.
        return distance / curvature * sin(angle) to distance / curvature * 2 * sin(angle / 2).pow(2)
    }

    fun project(rect: ShellRect, originX: Double, originY: Double, reference: ShellPose): Projection? {
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.width.isFinite() || !rect.height.isFinite() || rect.width <= 0 || rect.height <= 0)
            return null
        val x = rect.x - originX
        val y = rect.y - originY
        if (!x.isFinite() || !y.isFinite()) return null
        if (horizontal != 0.0 && abs(x * horizontal / distance) >= PI / 2) return null
        if (vertical != 0.0 && abs(y * vertical / distance) >= PI / 2) return null
        val (px, zx) = arc(x, horizontal)
        val (py, zy) = arc(y, vertical)
        val z = zx + zy
        if (!px.isFinite() || !py.isFinite() || !z.isFinite() || z >= distance - .1) return null
        val depth = distance - z
        val yaw = atan2(-px, depth)
        val pitch = atan2(py, hypot(px, depth))
        val pose = reference.compose(ShellPose(Vector3(px.toFloat(), py.toFloat(), z.toFloat()),
            EulerAngles((pitch * 180 / PI).toFloat(), (yaw * 180 / PI).toFloat(), 0f).toQuat()))
        val local = reference.relative(pose)
        var comfortable = true
        var preview = true
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            val p = local.position + local.rotation.rotateVector(Vector3((sx * rect.width / 2).toFloat(), (sy * rect.height / 2).toFloat(), 0f))
            val d = distance - p.z
            if (d <= .1) return null
            val cyaw = abs(atan2(p.x.toDouble(), d)) * 180 / PI
            val cpitch = abs(atan2(p.y.toDouble(), hypot(p.x.toDouble(), d))) * 180 / PI
            comfortable = comfortable && cyaw <= 32 && cpitch <= 22
            preview = preview && cyaw <= ShellDesktopDefaults.SAFE_YAW_DEGREES && cpitch <= ShellDesktopDefaults.SAFE_PITCH_DEGREES
        }
        return Projection(pose, local, comfortable, preview)
    }

    /** Explicit center: the target becomes the viewport origin; no NaN marker exists. */
    fun center(rect: ShellRect, reference: ShellPose): Double? =
        rect.x.takeIf { project(rect, rect.x, 0.0, reference) != null }

    /** A complete comfortable target never scrolls. Otherwise find the nearest legal offset. */
    fun navigate(rect: ShellRect, currentX: Double, reference: ShellPose): Double? {
        if (project(rect, currentX, 0.0, reference)?.comfortable == true) return currentX
        if (project(rect, rect.x, 0.0, reference)?.comfortable != true) return null
        var outside = currentX
        var inside = rect.x
        repeat(48) {
            val middle = outside + (inside - outside) / 2
            if (project(rect, middle, 0.0, reference)?.comfortable == true) inside = middle else outside = middle
        }
        return inside
    }

    /** Project a small bring-back face independently of the hidden member's full envelope. */
    fun edgePreview(rect: ShellRect, originX: Double, reference: ShellPose, width: Double, height: Double): ShellPose? {
        val y=rect.y.coerceIn(-distance*.3,distance*.3)
        val candidate=ShellRect(rect.x,y,width,height)
        project(candidate,originX,0.0,reference)?.takeIf {it.preview}?.let {return it.pose}
        val side=if(rect.x<originX)-1.0 else 1.0
        var inside=0.0
        var outside=distance*ShellDesktopDefaults.SAFE_YAW_DEGREES*PI/90
        if(project(candidate.copy(x=originX),originX,0.0,reference)?.preview!=true)return null
        repeat(32) {
            val middle=(inside+outside)/2
            if(project(candidate.copy(x=originX+side*middle),originX,0.0,reference)?.preview==true)inside=middle else outside=middle
        }
        return project(candidate.copy(x=originX+side*inside*.95),originX,0.0,reference)?.pose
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

/** Binary lookup over a changed row's Double extents; no cold-member iteration per projection pass. */
internal class ShellRowIndex(extents: List<Pair<Double, Double>>) {
    private val left = DoubleArray(extents.size) { extents[it].first }
    private val right = DoubleArray(extents.size) { extents[it].second }
    fun neighborhood(origin: Double, radius: Double): IntRange {
        fun firstAfter(array: DoubleArray, value: Double): Int {
            var low = 0; var high = array.size
            while (low < high) {
                val middle = (low + high) ushr 1
                if (array[middle] < value) low = middle + 1 else high = middle
            }
            return low
        }
        val start = firstAfter(right, origin - radius)
        val end = firstAfter(left, origin + radius)
        return start until end.coerceAtMost(left.size)
    }
    companion object {
        fun from(rects: List<ShellRect>) = ShellRowIndex(rects.map { it.left to it.right })
    }
}
