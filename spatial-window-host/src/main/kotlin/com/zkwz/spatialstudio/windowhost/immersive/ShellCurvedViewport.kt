package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

internal data class ShellTrackHit<K : Any>(val workspace: K,val track: ShellRowTrack,
    val relativeU: Double,val localY: Double)

/** The multi-track layout; each row owns its depth profile and uniform pitch. */
internal class ShellCurvedViewport(preferences: DesktopPreferences) {
    data class Projection(val pose: ShellPose, val local: ShellPose, val comfortable: Boolean)
    private val scale = preferences.trackSize.scale
    private val distance = preferences.trackLayoutDistanceM
    internal val radiusM get() = distance
    internal val eyeDistanceM = preferences.layoutDistanceM.toDouble()

    internal fun surface(u: Double, y: Double): ShellPose =
        trackPoint(u,y,0.0,ShellRowTrack(-ShellTrackLayout.HEIGHT_M/2,0.0,0.0,ShellTrackLayout.HEIGHT_M))

    internal fun trackPoint(u: Double, localY: Double, focusU: Double, track: ShellRowTrack): ShellPose {
        val v = localY + track.height / 2
        val y = track.lowerY + v * cos(track.pitch)
        val z = track.lowerZ + v * sin(track.pitch)
        val theta = (u-focusU) / distance
        val position = Vector3(((distance-z)*sin(theta)).toFloat(),y.toFloat(),
            (distance-(distance-z)*cos(theta)).toFloat())
        val rotation = Quat(Vector3(0f,1f,0f),-theta.toFloat())
            .times(Quat(Vector3(1f,0f,0f),track.pitch.toFloat())).normalize()
        return ShellPose(position * scale, rotation, scale)
    }

    /** Project a tangent body point across the row into the row's horizontal arc coordinate. */
    internal fun bodyArc(centerU: Double, localY: Double, offsetX: Double, track: ShellRowTrack): Double {
        val radial = distance - track.lowerZ - (localY + track.height / 2) * sin(track.pitch)
        return centerU + distance * atan2(offsetX, radial)
    }

    private fun profile(point: Vector3): Pair<Double,Double> =
        point.y.toDouble() / scale to ((eyeDistanceM - hypot(point.x.toDouble(), eyeDistanceM - point.z)) / scale)

    internal fun snapTrack(track: ShellRowTrack, receivingArcM: Double = 0.0): (ShellSnapRay) -> ShellSnapProjection? {
        val from = ShellSnapSection(track.lowerY * scale, eyeDistanceM - track.lowerZ * scale, -track.height / 2)
        val to = ShellSnapSection(track.upperY * scale, eyeDistanceM - track.upperZ * scale, track.height / 2)
        val halfAngle = maxOf(COMFORT_YAW, receivingArcM / distance)
        return { ray -> ray.intersect(from, to, halfAngle)?.let { it.copy(u = it.u / scale) } }
    }

    /** Invert a row's own pitched depth profile. */
    internal fun coordinates(point: Vector3, focusU: Double, track: ShellRowTrack): Pair<Double,Double> {
        val (y,z) = profile(point)
        val localY = (y-track.lowerY)*cos(track.pitch)+(z-track.lowerZ)*sin(track.pitch)-track.height/2
        return (distance * atan2(point.x.toDouble(), eyeDistanceM - point.z) + focusU) to localY
    }

    /** Squared meridian distance to the finite track segment, used only to select a drag receiver. */
    internal fun distanceToTrack(point: Vector3, track: ShellRowTrack): Double {
        val (y,z) = profile(point)
        val along = ((y-track.lowerY)*cos(track.pitch)+(z-track.lowerZ)*sin(track.pitch))
            .coerceIn(0.0,track.height)
        val dy = y-track.lowerY-along*cos(track.pitch)
        val dz = z-track.lowerZ-along*sin(track.pitch)
        return dy*dy+dz*dz
    }

    internal fun <K : Any> closestTrack(point: Vector3, tracks: Map<K,ShellRowTrack>,
        previous: K? = null): ShellTrackHit<K>? {
        var nearest: K?=null
        var minimum=Double.POSITIVE_INFINITY
        for((id,track) in tracks) {
            if(!track.comfortable)continue
            val distance=distanceToTrack(point,track)
            if(distance<minimum-1e-9 || abs(distance-minimum)<=1e-9 && id==previous) {
                nearest=id;minimum=distance
            }
        }
        val id=nearest?:return null
        val track=tracks.getValue(id)
        val coordinates=coordinates(point,0.0,track)
        return ShellTrackHit(id,track,coordinates.first,coordinates.second)
    }

    fun project(rect: ShellRect, u: Double, focusU: Double, reference: ShellPose,
        band: ShellRowTrack): Projection? {
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.width.isFinite() || !rect.height.isFinite() || rect.width <= 0 || rect.height <= 0)
            return null
        if (!u.isFinite() || !focusU.isFinite() || !band.lowerY.isFinite() || !band.lowerZ.isFinite() ||
            !band.pitch.isFinite() || !band.height.isFinite()) return null
        val local = trackPoint(u, rect.y, focusU, band)
        val pose = reference.compose(local)
        var comfortable = true
        for (sx in 0..1) for (sy in 0..1) {
            val p = local.position + local.rotation.rotateVector(Vector3(
                ((sx * 2 - 1) * rect.width * local.scale / 2).toFloat(), ((sy * 2 - 1) * rect.height * local.scale / 2).toFloat(), 0f))
            val d = eyeDistanceM - p.z
            if (d <= .1) { comfortable = false; continue }
            val yaw = atan2(p.x.toDouble(), d)
            val pitch = atan2(p.y.toDouble(), hypot(p.x.toDouble(), d))
            if (abs(yaw) > COMFORT_YAW || abs(pitch) > COMFORT_PITCH) comfortable = false
        }
        return Projection(pose, local, comfortable)
    }

    /** A complete comfortable target never scrolls. Otherwise find the nearest legal focus. */
    fun navigate(rect: ShellRect, u: Double, currentFocus: Double, reference: ShellPose,
        band: ShellRowTrack): Double? {
        if (project(rect, u, currentFocus, reference, band)?.comfortable == true) return currentFocus
        if (project(rect, u, u, reference, band)?.comfortable != true) return u
        var outside = currentFocus
        var inside = u
        repeat(48) {
            val middle = outside + (inside - outside) / 2
            if (project(rect, u, middle, reference, band)?.comfortable == true) inside = middle else outside = middle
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
        ), floatArrayOf((rect.width * projection.local.scale / 2).toFloat(), (rect.height * projection.local.scale / 2).toFloat(), .01f * projection.local.scale))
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
