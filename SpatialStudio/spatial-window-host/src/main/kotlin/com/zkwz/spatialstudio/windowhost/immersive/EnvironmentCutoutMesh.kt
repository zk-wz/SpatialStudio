package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Yaw and elevation around the eye position captured when the aperture opens. */
internal data class EnvironmentCutoutDirection(val yaw: Float, val elevation: Float) {
    fun rotation(): Quat = Quat(Vector3(0f, 1f, 0f), -yaw)
        .times(Quat(Vector3(1f, 0f, 0f), elevation))

    companion object {
        fun fromOffset(offset: Vector3) = EnvironmentCutoutDirection(atan2(offset.x, -offset.z),
            atan2(offset.y, hypot(offset.x, offset.z)))
    }
}

/** Open stroke sampled on the exterior parallel curve of the aperture ellipse. */
internal class EllipseResizeArc(halfWidth: Float, halfHeight: Float, angle: Float) {
    private fun offsetPoint(halfWidth: Float, halfHeight: Float, angle: Float): Vector3 {
        val x = cos(angle)
        val y = sin(angle)
        val nx = x / halfWidth
        val ny = y / halfHeight
        val length = hypot(nx, ny)
        return Vector3(halfWidth * x + EDGE_GAP_M * nx / length, halfHeight * y + EDGE_GAP_M * ny / length, 0f)
    }

    val anchor = offsetPoint(halfWidth, halfHeight, angle)
    val contours: List<List<Pair<Float, Float>>> = run {
        val speed = hypot(halfWidth * sin(angle), halfHeight * cos(angle))
        val sweep = HALF_LENGTH_M / speed
        listOf(List(17) { index ->
            val point = offsetPoint(halfWidth, halfHeight, angle + sweep * (index / 8f - 1f)) - anchor
            (.5f + point.x / TILE_M) to (.5f - point.y / TILE_M)
        })
    }

    companion object {
        const val TILE_M = .08f
        private const val EDGE_GAP_M = .006f
        private const val HALF_LENGTH_M = .025f
    }
}

internal data class EnvironmentCutoutOpening(
    val origin: Vector3,
    val direction: EnvironmentCutoutDirection,
    val distance: Float,
    val widthDegrees: Float,
    val heightDegrees: Float,
    val shape: PassthroughDebugShape,
) {
    val halfWidth get() = tan(widthDegrees * PI / 360).toFloat() * distance
    val halfHeight get() = tan(heightDegrees * PI / 360).toFloat() * distance

    fun worldOutline(scale: Float): List<Vector3> {
        val rotation = direction.rotation()
        val contour = boundary(halfWidth * scale, halfHeight * scale)
        val edges = if (shape == PassthroughDebugShape.RECTANGLE)
            contour.filterIndexed { index, _ -> index % (SEGMENTS / 4) == 0 } else contour
        return edges.map { origin + rotation.rotateVector(Vector3(it.x, it.y, -distance)) }
    }

    fun depthSamples(): List<Vector3> {
        val rotation = direction.rotation()
        val outline = boundary(halfWidth, halfHeight)
        return (listOf(Vector3.ZERO) + outline.filterIndexed { index, _ -> index % (SEGMENTS / 8) == 0 }).map {
            origin + rotation.rotateVector(Vector3(it.x, it.y, -distance))
        }
    }

    fun mesh(): MeshModel {
        // Keep the shell inside the fixed Stage-centered VST sphere when centering it on the eye.
        val radius = PassthroughBackdrop.RADIUS_M - .2f - hypot(hypot(origin.x, origin.y), origin.z)
        val rotation = direction.rotation()
        fun world(x: Float, y: Float, z: Float) = origin + rotation.rotateVector(Vector3(x, y, z))

        val outline = boundary(halfWidth, halfHeight)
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

    private fun boundary(halfWidth: Float, halfHeight: Float): List<Vector3> {
        if (shape == PassthroughDebugShape.ELLIPSE) return List(SEGMENTS) { index ->
            val angle = index * (2.0 * PI / SEGMENTS)
            Vector3(halfWidth * cos(angle).toFloat(), halfHeight * sin(angle).toFloat(), 0f)
        }
        val corners = listOf(
            Vector3(-halfWidth, -halfHeight, 0f), Vector3(halfWidth, -halfHeight, 0f),
            Vector3(halfWidth, halfHeight, 0f), Vector3(-halfWidth, halfHeight, 0f),
        )
        return buildList {
            corners.forEachIndexed { index, corner ->
                val edge = corners[(index + 1) % corners.size] - corner
                repeat(SEGMENTS / 4) { step -> add(corner + edge * (step / (SEGMENTS / 4f))) }
            }
        }
    }

    /** Join the rings in increasing polar angle, closing the pole opposite the shared seam. */
    private fun patch(rings: List<List<Vector3>>, pole: Vector3): MeshModel {
        val poleIndex = rings.size * SEGMENTS
        val positions = rings.flatten() + pole
        val triangles = buildList {
            fun triangle(a: Int, b: Int, c: Int) {
                add(a)
                add(b)
                add(c)
            }
            for (index in 0 until SEGMENTS) {
                val next = (index + 1) % SEGMENTS
                for (ring in 0 until rings.lastIndex) {
                    val inner = ring * SEGMENTS
                    val outer = inner + SEGMENTS
                    triangle(inner + index, outer + index, outer + next)
                    triangle(inner + index, outer + next, inner + next)
                }
                val outer = rings.lastIndex * SEGMENTS
                triangle(outer + index, poleIndex, outer + next)
            }
        }
        return MeshModel(positions, triangles)
    }

    private companion object {
        const val SEGMENTS = 64
        const val ENVIRONMENT_RINGS = 32
    }
}
