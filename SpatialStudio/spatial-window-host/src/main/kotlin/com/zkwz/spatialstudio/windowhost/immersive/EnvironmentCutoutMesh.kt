package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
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

internal data class PassthroughView(val eye: Vector3, val direction: EnvironmentCutoutDirection)

internal data class EnvironmentCutoutOpening(
    val origin: Vector3,
    val direction: EnvironmentCutoutDirection,
    val distance: Float,
    val widthDegrees: Float,
    val heightDegrees: Float,
    val polygon: PassthroughPolygon? = null,
) {
    val rotation = direction.rotation()
    val forward = rotation.rotateVector(Vector3(0f, 0f, -1f))
    val center = origin + forward * distance
    val halfWidth get() = tan(widthDegrees * PI / 360).toFloat() * distance
    val halfHeight get() = tan(heightDegrees * PI / 360).toFloat() * distance
    val shape get() = if (polygon == null) PassthroughDebugShape.RECTANGLE else PassthroughDebugShape.POLYGON
    val outline get() = polygon?.outline ?: UNIT_RECTANGLE

    fun moveAlongOrbit(localOffset: Vector3): EnvironmentCutoutOpening {
        val aim = rotation.rotateVector(Vector3(localOffset.x, localOffset.y, -distance))
        return copy(direction = EnvironmentCutoutDirection.fromOffset(aim))
    }

    fun worldRim(scale: Float): List<Vector3> = worldPoints(rectangleCorners(scale, scale))

    fun worldOutline(): List<Vector3> = worldPoints(outline)

    fun depthSamples(): List<Vector3> {
        val outline = polygon?.outline ?: boundary(1f, 1f)
        val count = minOf(8, outline.size)
        return worldPoints(listOf(polygon?.center ?: Vector3.ZERO) + List(count) { outline[it * outline.size / count] })
    }

    private fun worldPoints(points: List<Vector3>): List<Vector3> {
        val width = halfWidth
        val height = halfHeight
        return points.map {
            center + rotation.rotateVector(Vector3(it.x * width, it.y * height, 0f))
        }
    }

    fun mesh(): MeshModel {
        val pivot = polygon?.center ?: Vector3.ZERO
        val shellCenter = origin + rotation.rotateVector(Vector3(pivot.x * halfWidth, pivot.y * halfHeight, 0f))
        // Keep the shell inside the fixed Stage-centered VST sphere.
        val radius = PassthroughBackdrop.RADIUS_M - .2f - hypot(hypot(shellCenter.x, shellCenter.y), shellCenter.z)
        fun world(x: Float, y: Float, z: Float) = shellCenter + rotation.rotateVector(Vector3(x, y, z))

        val outline = polygon?.let { polygonBoundary(it, pivot) } ?: boundary(halfWidth, halfHeight)
        val rays = outline.map { point -> point / hypot(point.x, point.y) }
        fun ring(ringRadius: Float, z: Float): List<Vector3> = rays.map { ray ->
            world(ray.x * ringRadius, ray.y * ringRadius, z)
        }

        // The annulus actually clips the virtual environment at the opening plane, for both eyes.
        val rim = outline.map { point -> world(point.x, point.y, -distance) }
        val junction = ring(sqrt(radius * radius - distance * distance), -distance)
        val junctionAngle = acos(distance / radius)
        val environmentRings = (1 until ENVIRONMENT_RINGS).map { index ->
            val angle = junctionAngle + (PI.toFloat() - junctionAngle) * index / ENVIRONMENT_RINGS
            ring(sin(angle) * radius, -cos(angle) * radius)
        }
        return patch(listOf(rim, junction) + environmentRings, world(0f, 0f, radius))
    }

    private fun rectangleCorners(x: Float, y: Float) = UNIT_RECTANGLE.map { Vector3(it.x * x, it.y * y, 0f) }

    private fun boundary(halfWidth: Float, halfHeight: Float): List<Vector3> {
        val corners = rectangleCorners(halfWidth, halfHeight)
        return buildList {
            corners.forEachIndexed { index, corner ->
                val edge = corners[(index + 1) % corners.size] - corner
                repeat(SEGMENTS / 4) { step -> add(corner + edge * (step / (SEGMENTS / 4f))) }
            }
        }
    }

    /** Subdivide wide angular sectors without moving the convex opening's corners. */
    private fun polygonBoundary(polygon: PassthroughPolygon, center: Vector3): List<Vector3> {
        val width = halfWidth
        val height = halfHeight
        val corners = polygon.outline.map { Vector3((it.x - center.x) * width, (it.y - center.y) * height, 0f) }
        return buildList {
            corners.forEachIndexed { index, start ->
                val end = corners[(index + 1) % corners.size]
                val edge = end - start
                val angle = atan2(start.x * end.y - start.y * end.x, start.x * end.x + start.y * end.y)
                val steps = ceil(angle / (2f * PI.toFloat() / SEGMENTS)).toInt()
                add(start)
                for (step in 1 until steps) {
                    val offset = angle * step / steps
                    val x = start.x * cos(offset) - start.y * sin(offset)
                    val y = start.x * sin(offset) + start.y * cos(offset)
                    val fraction = (start.x * y - start.y * x) / (x * edge.y - y * edge.x)
                    add(start + edge * fraction)
                }
            }
        }
    }

    /** Join the rings in increasing polar angle, closing the pole opposite the shared seam. */
    private fun patch(rings: List<List<Vector3>>, pole: Vector3): MeshModel {
        val segments = rings.first().size
        val poleIndex = rings.size * segments
        val positions = rings.flatten() + pole
        val triangles = buildList {
            fun triangle(a: Int, b: Int, c: Int) {
                add(a)
                add(b)
                add(c)
            }
            for (index in 0 until segments) {
                val next = (index + 1) % segments
                for (ring in 0 until rings.lastIndex) {
                    val inner = ring * segments
                    val outer = inner + segments
                    triangle(inner + index, outer + index, outer + next)
                    triangle(inner + index, outer + next, inner + next)
                }
                val outer = rings.lastIndex * segments
                triangle(outer + index, poleIndex, outer + next)
            }
        }
        return MeshModel(positions, triangles)
    }

    private companion object {
        val UNIT_RECTANGLE = listOf(Vector3(-1f, -1f, 0f), Vector3(1f, -1f, 0f),
            Vector3(1f, 1f, 0f), Vector3(-1f, 1f, 0f))
        const val SEGMENTS = 64
        const val ENVIRONMENT_RINGS = 32
    }
}
