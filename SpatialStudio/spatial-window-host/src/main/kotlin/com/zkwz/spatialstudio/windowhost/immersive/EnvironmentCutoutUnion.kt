package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/** One virtual shell with the union of the openings removed. No pass can paint over another hole. */
internal object EnvironmentCutoutUnion {
    private const val RIM_COVERAGE = 1.75f
    private const val EPSILON = .00001f

    fun mesh(openings: List<EnvironmentCutoutOpening>, viewer: Vector3): MeshModel {
        openings.singleOrNull()?.let { return it.mesh() }
        val eye = viewer

        val apertures = openings.map { Aperture(it, eye) }
        var faces = cubeFaces()
        // Split at the edge of each near rim so the shell can return to its far depth outside it.
        for (aperture in apertures) {
            faces = faces.flatMap { face ->
                val split = split(face, aperture.rim)
                split.outside + listOfNotNull(split.inside)
            }
        }
        for (aperture in apertures) {
            faces = faces.flatMap { face -> split(face, aperture.hole).outside }
        }

        val extent = (PassthroughBackdrop.RADIUS_M - .2f - sqrt(dot(eye, eye))) / sqrt(3f)
        val vertices = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        val sharedEdges = SharedEdges(faces)
        val vertexIndices = mutableMapOf<Vector3, Int>()
        fun vertex(ray: Vector3) = vertexIndices.getOrPut(ray) {
            val index = vertices.size
            vertices += eye + ray * surfaceDepth(ray, apertures, extent)
            index
        }
        for (face in faces) {
            val boundary = sharedEdges.boundary(face)
            val center = face.reduce(Vector3::plus) / face.size.toFloat()
            val centerIndex = vertex(center)
            val perimeter = boundary.map(::vertex)
            for (index in perimeter.indices) {
                indices += centerIndex
                indices += perimeter[index]
                indices += perimeter[(index + 1) % perimeter.size]
            }
        }
        return MeshModel(vertices, indices)
    }

    /** Clipping may split only one side of a shared edge. Stitch in ray space before warping. */
    private class SharedEdges(faces: List<List<Vector3>>) {
        private val points = faces.flatten().distinct()
        private val sorted = List(3) { axis -> points.sortedBy { coordinate(it, axis) } }

        fun boundary(face: List<Vector3>): List<Vector3> = buildList {
            for (index in face.indices) {
                val start = face[index]
                val delta = face[(index + 1) % face.size] - start
                add(start)
                val axis = when {
                    abs(delta.x) >= abs(delta.y) && abs(delta.x) >= abs(delta.z) -> 0
                    abs(delta.y) >= abs(delta.z) -> 1
                    else -> 2
                }
                val slope = coordinate(delta, axis)
                if (abs(slope) < EPSILON) continue
                val from = coordinate(start, axis)
                val end = from + slope
                val ordered = sorted[axis]
                val stops = mutableListOf<Pair<Float, Vector3>>()
                var cursor = lowerBound(ordered, axis, minOf(from, end))
                while (cursor < ordered.size) {
                    val point = ordered[cursor++]
                    val coordinate = coordinate(point, axis)
                    if (coordinate > maxOf(from, end)) break
                    val t = (coordinate - from) / slope
                    if (t <= EPSILON || t >= 1f - EPSILON) continue
                    val relative = point - (start + delta * t)
                    if (dot(relative, relative) < EPSILON * EPSILON) stops += t to point
                }
                var previous = 0f
                for ((t, point) in stops.sortedBy { it.first }) {
                    if (t - previous <= EPSILON) continue
                    add(point)
                    previous = t
                }
            }
        }

        private fun lowerBound(points: List<Vector3>, axis: Int, value: Float): Int {
            var low = 0
            var high = points.size
            while (low < high) {
                val middle = (low + high) / 2
                if (coordinate(points[middle], axis) < value) low = middle + 1 else high = middle
            }
            return low
        }

        private fun coordinate(vector: Vector3, axis: Int) = when (axis) {
            0 -> vector.x
            1 -> vector.y
            else -> vector.z
        }
    }

    private fun surfaceDepth(ray: Vector3, apertures: List<Aperture>, extent: Float): Float {
        var nearestRim = Float.POSITIVE_INFINITY
        var depth = extent
        for (aperture in apertures) {
            val projection = dot(aperture.forward, ray)
            if (abs(projection) < EPSILON) continue
            val candidate = aperture.depth / projection
            if (candidate <= 0f) continue
            val local = ray * candidate - aperture.center
            val x = dot(local, aperture.right) / aperture.halfWidth
            val y = dot(local, aperture.up) / aperture.halfHeight
            val rim = maxOf(abs(x), abs(y))
            if (rim > RIM_COVERAGE + 4f * EPSILON) continue
            if (rim < nearestRim - EPSILON || abs(rim - nearestRim) <= EPSILON && candidate < depth) {
                nearestRim = rim
                depth = candidate
            }
        }
        return depth
    }

    private class Aperture(opening: EnvironmentCutoutOpening, eye: Vector3) {
        val forward = opening.forward
        val right = opening.rotation.rotateVector(Vector3(1f, 0f, 0f))
        val up = opening.rotation.rotateVector(Vector3(0f, 1f, 0f))
        val center = opening.center - eye
        val depth = dot(center, forward)
        val halfWidth = opening.halfWidth
        val halfHeight = opening.halfHeight
        val hole = cone(opening.worldOutline(), eye)
        val rim = cone(opening.worldRim(RIM_COVERAGE), eye)

        private fun cone(points: List<Vector3>, eye: Vector3): List<Vector3> {
            // A plane containing the eye has no projected area.
            if (abs(depth) < EPSILON) return emptyList()
            val interior = points.reduce(Vector3::plus) / points.size.toFloat() - eye
            return points.indices.mapNotNull { index ->
                val normal = cross(points[index] - eye, points[(index + 1) % points.size] - eye)
                val length = sqrt(dot(normal, normal))
                if (length < EPSILON * EPSILON) null
                else normal * (if (dot(normal, interior) < 0f) -1f / length else 1f / length)
            }
        }
    }

    private data class Split(val outside: List<List<Vector3>>, val inside: List<Vector3>?)

    /** Partition a convex face into the cone interior and disjoint exterior fragments. */
    private fun split(face: List<Vector3>, planes: List<Vector3>): Split {
        if (planes.isEmpty() || planes.any { plane -> face.all { dot(it, plane) <= EPSILON } })
            return Split(listOf(face), null)
        val outside = mutableListOf<List<Vector3>>()
        var inside = face
        for (plane in planes) {
            if (inside.all { dot(it, plane) >= -EPSILON }) continue
            val front = mutableListOf<Vector3>()
            val back = mutableListOf<Vector3>()
            var previous = inside.last()
            var distance = dot(previous, plane)
            for (point in inside) {
                val next = dot(point, plane)
                if (distance > EPSILON && next < -EPSILON || distance < -EPSILON && next > EPSILON) {
                    // Adjacent faces traverse their shared edge in opposite directions.
                    val crossing = if (distance > 0f) {
                        previous + (point - previous) * (distance / (distance - next))
                    } else {
                        point + (previous - point) * (next / (next - distance))
                    }
                    front += crossing
                    back += crossing
                }
                if (next >= -EPSILON) front += point
                if (next <= EPSILON) back += point
                previous = point
                distance = next
            }
            if (back.size >= 3) outside += back
            if (front.size < 3) return Split(outside, null)
            inside = front
        }
        return Split(outside, inside)
    }

    private fun cubeFaces(): List<List<Vector3>> = buildList {
        val x = Vector3(1f, 0f, 0f)
        val y = Vector3(0f, 1f, 0f)
        val z = Vector3(0f, 0f, 1f)
        for ((normal, right, up) in listOf(Triple(x, y, z), Triple(y, z, x), Triple(z, x, y))) {
            for (side in listOf(-1f, 1f)) {
                val center = normal * side
                val face = listOf(center - right - up, center + right - up, center + right + up, center - right + up)
                add(if (side > 0f) face else face.reversed())
            }
        }
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
