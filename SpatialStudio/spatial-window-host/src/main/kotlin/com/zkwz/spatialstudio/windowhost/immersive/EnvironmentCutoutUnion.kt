package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/** One virtual shell with the union of the openings removed. No pass can paint over another hole. */
internal object EnvironmentCutoutUnion {
    private const val EPSILON = .00001f

    // The outer shell stays behind the workspace, inside the Stage-fixed VST sphere.
    private val extent = (PassthroughBackdrop.RADIUS_M - .2f) / sqrt(3f)

    /** Direct Stage photos use the same measured, convex world boundary as a local VST surface. */
    fun openingMesh(openings: List<EnvironmentCutoutOpening>): MeshModel {
        val positions = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        for (opening in openings) {
            val outline = opening.worldOutline()
            val center = positions.size
            positions += outline.reduce(Vector3::plus) / outline.size.toFloat()
            positions += outline
            for (index in outline.indices) {
                indices += center
                indices += center + 1 + index
                indices += center + 1 + (index + 1) % outline.size
            }
        }
        return MeshModel(positions, indices)
    }

    fun mesh(openings: List<EnvironmentCutoutOpening>): MeshModel {
        val apertures = openings.distinct().map(::Aperture)
        var faces = cubeFaces()
        // The far shell omits the complete union of the flared volumes.
        for (aperture in apertures) {
            faces = faces.flatMap { face -> split(face, aperture.volume).outside }
        }
        // Each side is an actual plane through the measured near edge, clipped by
        // the cube and all remaining planes. Never interpolate a near rim to an
        // arbitrary far fan center: such triangles can intrude into the opening.
        apertures.forEachIndexed { index, aperture ->
            for (side in aperture.sides) {
                val face = split(side.face(), cubePlanes + aperture.volume.filter { it !== side.plane }).inside ?: continue
                var exposed = listOf(face)
                for ((otherIndex, other) in apertures.withIndex()) {
                    if (index == otherIndex) continue
                    // A coincident boundary belongs to the first volume only.
                    val planes = if (otherIndex < index) other.volume.filterNot { it == side.plane } else other.volume
                    exposed = exposed.flatMap { split(it, planes).outside }
                }
                faces = faces + exposed
            }
        }
        return triangulate(faces)
    }

    private fun triangulate(faces: List<List<Vector3>>): MeshModel {
        val vertices = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        val weld = VertexWeld()
        val joined = faces.map { face -> face.map(weld::point).distinct() }.filter { it.size >= 3 }
        val sharedEdges = SharedEdges(joined)
        val vertexIndices = mutableMapOf<Vector3, Int>()
        fun vertex(point: Vector3) = vertexIndices.getOrPut(point) {
            val index = vertices.size
            vertices += point * extent
            index
        }
        for (face in joined) {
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

    /** Independently clipped planes share the same vertices, even across floating-point roundoff. */
    private class VertexWeld {
        private data class Cell(val x: Int, val y: Int, val z: Int)
        private val cells = mutableMapOf<Cell, MutableList<Vector3>>()
        fun point(p: Vector3): Vector3 {
            val cell = Cell(floor(p.x / EPSILON).toInt(), floor(p.y / EPSILON).toInt(), floor(p.z / EPSILON).toInt())
            for (x in -1..1) for (y in -1..1) for (z in -1..1) {
                val match = cells[Cell(cell.x + x, cell.y + y, cell.z + z)]?.firstOrNull {
                    val delta = it - p
                    dot(delta, delta) <= EPSILON * EPSILON
                }
                if (match != null) return match
            }
            cells.getOrPut(cell) { mutableListOf() }.add(p)
            return p
        }
    }

    /** Clipping may split only one side of a shared edge. Stitch in normalized shell coordinates. */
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

    private data class Plane(val normal: Vector3, val offset: Float) {
        fun distance(point: Vector3) = dot(normal, point) - offset
    }

    private class Side(val plane: Plane, private val along: Vector3) {
        fun face(): List<Vector3> {
            val center = plane.normal * plane.offset
            val u = along * 4f
            val v = cross(plane.normal, along) * 4f
            return listOf(center - u - v, center + u - v, center + u + v, center - u + v)
        }
    }

    private class Aperture(opening: EnvironmentCutoutOpening) {
        private val view = opening.creationStereoView
        private val signedDepth = dot(opening.center - view.center, opening.forward)
        private val forward = opening.forward * (if (signedDepth < 0f) -1f else 1f)
        private val points = opening.worldOutline()
        private val interior = points.reduce(Vector3::plus) / points.size.toFloat()
        // This is a fixed geometric viewing envelope, not an HMD update policy.
        // Expand independently for both saved eyes, lateral/vertical motion and
        // modest forward motion. The near edge itself never moves.
        private val eyes = listOf(view.eye(false), view.eye(true))
        private val axialTravel = minOf(.10f, abs(signedDepth) * .3f)
        val sides = if (abs(signedDepth) < EPSILON) emptyList() else points.indices.map { i ->
            val start = points[i]
            val along = unit(points[(i + 1) % points.size] - start)
            val normal = unit(cross(forward, along))
            val inward = if (dot(normal, interior - start) < 0f) normal * -1f else normal
            val slope = eyes.maxOf { eye ->
                val depth = dot(opening.center - eye, forward)
                val reach = dot(inward, eye - start) + .20f
                maxOf(0f, reach) / maxOf(EPSILON, depth - axialTravel)
            } + .02f
            val surface = unit(inward + forward * slope)
            Side(Plane(surface, dot(surface, start) / extent), along)
        }
        val volume = if (sides.isEmpty()) emptyList() else
            sides.map { it.plane } + Plane(forward, dot(forward, opening.center) / extent)
    }

    private val cubePlanes = listOf(Vector3(1f, 0f, 0f), Vector3(0f, 1f, 0f), Vector3(0f, 0f, 1f))
        .flatMap { axis -> listOf(Plane(axis, -1f), Plane(axis * -1f, -1f)) }

    private data class Split(val outside: List<List<Vector3>>, val inside: List<Vector3>?)

    /** Partition a convex face into the volume interior and disjoint exterior fragments. */
    private fun split(face: List<Vector3>, planes: List<Plane>): Split {
        if (planes.isEmpty() || planes.any { plane -> face.all { plane.distance(it) <= EPSILON } })
            return Split(listOf(face), null)
        val outside = mutableListOf<List<Vector3>>()
        var inside = face
        for (plane in planes) {
            if (inside.all { plane.distance(it) >= -EPSILON }) continue
            val front = mutableListOf<Vector3>()
            val back = mutableListOf<Vector3>()
            var previous = inside.last()
            var distance = plane.distance(previous)
            for (point in inside) {
                val next = plane.distance(point)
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

    private fun unit(v: Vector3) = v / sqrt(dot(v, v))
    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
