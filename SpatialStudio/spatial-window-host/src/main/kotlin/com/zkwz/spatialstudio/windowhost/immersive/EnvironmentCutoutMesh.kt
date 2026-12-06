package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.math.tan

/** Radial direction from the viewer to an upright opening. */
internal data class EnvironmentCutoutDirection(val yaw: Float, val elevation: Float) {
    fun rotation(): Quat = Quat(Vector3(0f, 1f, 0f), -yaw)
        .times(Quat(Vector3(1f, 0f, 0f), elevation))

    companion object {
        fun fromOffset(offset: Vector3) = EnvironmentCutoutDirection(atan2(offset.x, -offset.z),
            atan2(offset.y, hypot(offset.x, offset.z)))
    }
}

internal const val PASSTHROUGH_APPROXIMATE_IPD_M = .064f

/** A frozen creation viewpoint; the public HMD pose lacks independent render-eye positions. */
internal data class PassthroughStereoView(val center: Vector3, val baseline: Vector3) {
    fun eye(right: Boolean): Vector3 = center + baseline * (if (right) .5f else -.5f)
}

internal data class PassthroughView(val eye: Vector3, val direction: EnvironmentCutoutDirection,
    val baseline: Vector3 = direction.rotation().rotateVector(Vector3(PASSTHROUGH_APPROXIMATE_IPD_M, 0f, 0f))) {
    val stereo get() = PassthroughStereoView(eye, baseline)
}

internal data class EnvironmentCutoutOpening(
    val origin: Vector3,
    val direction: EnvironmentCutoutDirection,
    val distance: Float,
    val widthDegrees: Float,
    val heightDegrees: Float,
    val polygon: PassthroughPolygon? = null,
    val presentationScale: Float = 1f,
    val stereoView: PassthroughStereoView? = null,
) {
    val rotation = direction.rotation()
    val creationStereoView get() = stereoView ?: PassthroughView(origin, direction).stereo
    val forward = rotation.rotateVector(Vector3(0f, 0f, -1f))
    val center = origin + forward * distance
    val halfWidth get() = tan(widthDegrees * PI / 360).toFloat() * distance
    val halfHeight get() = tan(heightDegrees * PI / 360).toFloat() * distance
    private val controlOutline get() = polygon?.outline ?: UNIT_RECTANGLE
    val pivot get() = (polygon?.center ?: Vector3.ZERO).let(::localPoint)
    val roundedOutline by lazy {
        // A large physical radius, independent of the angular aspect ratio.
        roundedConvexOutline(controlOutline.map(::localPoint), minOf(halfWidth, halfHeight) * .60f)
    }
    private val localOutline get() = if (presentationScale == 1f) roundedOutline else {
        val center = pivot
        roundedOutline.map { center + (it - center) * presentationScale }
    }
    val outline get() = localOutline.map { Vector3(it.x / halfWidth, it.y / halfHeight, 0f) }

    val featherWidth get() = minOf(.024f, .16f * minOf(halfWidth, halfHeight))

    fun worldRim(margin: Float): List<Vector3> =
        offsetBoundary(localOutline, margin * presentationScale).map(::worldPoint)

    fun worldOutline(): List<Vector3> = localOutline.map(::worldPoint)

    fun depthSamples(): List<Vector3> {
        val boundary = localOutline
        val center = boundary.reduce(Vector3::plus) / boundary.size.toFloat()
        return (listOf(center) + sampleClosedOutline(boundary, minOf(8, boundary.size))).map(::worldPoint)
    }

    private fun localPoint(point: Vector3) = Vector3(point.x * halfWidth, point.y * halfHeight, 0f)
    private fun worldPoint(point: Vector3) = center + rotation.rotateVector(point)

    private companion object {
        val UNIT_RECTANGLE = listOf(Vector3(-1f, -1f, 0f), Vector3(1f, -1f, 0f),
            Vector3(1f, 1f, 0f), Vector3(-1f, 1f, 0f))
    }
}

/** Tangent circular fillets in physical plane coordinates, entirely inside the convex hull. */
internal fun roundedConvexOutline(points: List<Vector3>, radius: Float): List<Vector3> = buildList {
    for (index in points.indices) {
        val previous = points[(index + points.lastIndex) % points.size]
        val corner = points[index]
        val next = points[(index + 1) % points.size]
        val inEdge = corner - previous
        val outEdge = next - corner
        val inLength = length(inEdge)
        val outLength = length(outEdge)
        val incoming = inEdge / inLength
        val outgoing = outEdge / outLength
        val turn = atan2(incoming.x * outgoing.y - incoming.y * outgoing.x, dot(incoming, outgoing))
        val tangent = tan(turn * .5f)
        val trim = minOf(radius * tangent, minOf(inLength, outLength) * .45f)
        // Near-straight corners need no extra sub-millimetre arc geometry.
        if (trim < .0002f || turn <= 0f) {
            add(corner)
            continue
        }
        val actualRadius = trim / tangent
        val start = corner - incoming * trim
        val center = start + Vector3(-incoming.y, incoming.x, 0f) * actualRadius
        val radial = start - center
        val end = corner + outgoing * trim
        // Keep minute, acute fillets from generating extra near-duplicate
        // vertices before the shell triangulation.
        if (length(end - start) < .0004f) {
            add((start + end) * .5f)
            continue
        }
        val segments = minOf(ceil(turn / (PI.toFloat() / 16f)).toInt(),
            maxOf(1, (actualRadius * turn / .0005f).toInt()))
        add(start)
        for (step in 1 until segments) {
            val angle = turn * step / segments
            val x = radial.x * cos(angle) - radial.y * sin(angle)
            val y = radial.x * sin(angle) + radial.y * cos(angle)
            add(center + Vector3(x, y, 0f))
        }
        add(end)
    }
}

private fun sampleClosedOutline(points: List<Vector3>, count: Int): List<Vector3> {
    val lengths = points.indices.map { length(points[(it + 1) % points.size] - points[it]) }
    val perimeter = lengths.sum()
    return List(count) { index ->
        var remaining = perimeter * index / count
        var edge = 0
        while (edge < lengths.lastIndex && remaining > lengths[edge]) {
            remaining -= lengths[edge]
            edge++
        }
        val start = points[edge]
        start + (points[(edge + 1) % points.size] - start) * (remaining / lengths[edge])
    }
}

internal fun offsetBoundary(points: List<Vector3>, margin: Float): List<Vector3> {
    val normals = points.indices.map { index ->
        val edge = points[(index + 1) % points.size] - points[index]
        unit(Vector3(edge.y, -edge.x, 0f))
    }
    return points.indices.map { i ->
        val normal = normals[i]
        val previous = normals[(i + points.lastIndex) % points.size]
        val bisector = unit(normal + previous)
        points[i] + bisector * (margin / maxOf(.5f, dot(bisector, normal)))
    }
}

private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
private fun length(v: Vector3) = sqrt(dot(v, v))
private fun unit(v: Vector3) = v / length(v)
