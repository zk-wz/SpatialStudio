package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/** One virtual shell with the union of the openings removed. No pass can paint over another hole. */
internal object EnvironmentCutoutUnion {
    // Clip in normalized shell coordinates with double precision. The old single
    // precision tolerance (~0.18mm in world space) swallowed narrow tangent faces
    // and let unrelated nearby edges stitch together at rounded corners.
    private const val CLIP_EPS = 1e-11
    private const val WELD_EPS = 1e-9
    private const val STITCH_EPS = 4e-9

    // The outer shell stays behind the workspace, inside the Stage-fixed VST sphere.
    private val extent = (PassthroughBackdrop.RADIUS_M.toDouble() - .2) / sqrt(3.0)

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
                val face = split(side.face(), cubePlanes + aperture.volume.filter { it !== side.plane }, includeBoundary = true).inside ?: continue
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

    private fun triangulate(faces: List<List<ClipPoint>>): MeshModel {
        val vertices = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        val weld = VertexWeld()
        val joined = faces.map { face -> face.map(weld::point).distinct() }.filter { it.size >= 3 }
        val sharedEdges = SharedEdges(joined)
        val vertexIndices = mutableMapOf<Vector3, Int>()
        fun vertex(point: ClipPoint): Int {
            val world = (point * extent).toVector3()
            return vertexIndices.getOrPut(world) {
                val index = vertices.size
                vertices += world
                index
            }
        }
        for (face in joined) {
            val boundary = sharedEdges.boundary(face)
            val center = face.reduce(ClipPoint::plus) / face.size.toDouble()
            val centerIndex = vertex(center)
            val perimeter = boundary.map(::vertex)
            for (index in perimeter.indices) {
                val a = perimeter[index]
                val b = perimeter[(index + 1) % perimeter.size]
                if (centerIndex != a && centerIndex != b && a != b) {
                    indices += centerIndex
                    indices += a
                    indices += b
                }
            }
        }
        return MeshModel(vertices, indices)
    }

    /** Independently clipped planes share the same vertices, even across floating-point roundoff. */
    private class VertexWeld {
        private data class Cell(val x: Int, val y: Int, val z: Int)
        private val cells = mutableMapOf<Cell, MutableList<ClipPoint>>()
        fun point(p: ClipPoint): ClipPoint {
            val cell = Cell(floor(p.x / WELD_EPS).toInt(), floor(p.y / WELD_EPS).toInt(), floor(p.z / WELD_EPS).toInt())
            for (x in -1..1) for (y in -1..1) for (z in -1..1) {
                val match = cells[Cell(cell.x + x, cell.y + y, cell.z + z)]?.firstOrNull {
                    val delta = it - p
                    dot(delta, delta) <= WELD_EPS * WELD_EPS
                }
                if (match != null) return match
            }
            cells.getOrPut(cell) { mutableListOf() }.add(p)
            return p
        }
    }

    /** Clipping may split only one side of a shared edge. Stitch in normalized shell coordinates. */
    private class SharedEdges(faces: List<List<ClipPoint>>) {
        private val points = faces.flatten().distinct()
        private val sorted = List(3) { axis -> points.sortedBy { coordinate(it, axis) } }

        fun boundary(face: List<ClipPoint>): List<ClipPoint> = buildList {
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
                if (abs(slope) < CLIP_EPS) continue
                val from = coordinate(start, axis)
                val end = from + slope
                val ordered = sorted[axis]
                val stops = mutableListOf<Pair<Double, ClipPoint>>()
                var cursor = lowerBound(ordered, axis, minOf(from, end))
                while (cursor < ordered.size) {
                    val point = ordered[cursor++]
                    val coordinate = coordinate(point, axis)
                    if (coordinate > maxOf(from, end)) break
                    val t = (coordinate - from) / slope
                    if (t <= 0.0 || t >= 1.0) continue
                    val relative = point - (start + delta * t)
                    if (dot(relative, relative) < STITCH_EPS * STITCH_EPS) stops += t to point
                }
                var previous = 0.0
                for ((t, point) in stops.sortedBy { it.first }) {
                    if (t - previous <= CLIP_EPS) continue
                    add(point)
                    previous = t
                }
            }
        }

        private fun lowerBound(points: List<ClipPoint>, axis: Int, value: Double): Int {
            var low = 0
            var high = points.size
            while (low < high) {
                val middle = (low + high) / 2
                if (coordinate(points[middle], axis) < value) low = middle + 1 else high = middle
            }
            return low
        }

        private fun coordinate(vector: ClipPoint, axis: Int) = when (axis) {
            0 -> vector.x
            1 -> vector.y
            else -> vector.z
        }
    }

    private data class Plane(val normal: ClipPoint, val offset: Double) {
        fun distance(point: ClipPoint): Double {
            val d = dot(normal, point) - offset
            return if (abs(d) <= CLIP_EPS) 0.0 else d
        }
    }

    private class Side(val plane: Plane, private val along: ClipPoint) {
        fun face(): List<ClipPoint> {
            val center = plane.normal * plane.offset
            val u = along * 4.0
            val v = cross(plane.normal, along) * 4.0
            return listOf(center - u - v, center + u - v, center + u + v, center - u + v)
        }
    }

    private class Aperture(opening: EnvironmentCutoutOpening) {
        private val view = opening.creationStereoView
        private val center = ClipPoint.from(opening.center)
        private val eyeCenter = ClipPoint.from(view.center)
        private val planeForward = unit(ClipPoint.from(opening.forward))
        private val signedDepth = dot(center - eyeCenter, planeForward)
        private val forward = planeForward * (if (signedDepth < 0.0) -1.0 else 1.0)
        // Keep small rounded chords exactly in the measured plane rather than
        // subtracting already-rounded world-space float vertices (especially
        // when an aperture is animated down to a tiny size far from origin).
        private val right = ClipPoint.from(opening.rotation.rotateVector(Vector3(1f, 0f, 0f))).let {
            unit(it - planeForward * dot(it, planeForward))
        }
        private val up = cross(right, planeForward)
        private val points = opening.outline.map {
            center + right * (it.x.toDouble() * opening.halfWidth) + up * (it.y.toDouble() * opening.halfHeight)
        }
        private val interior = points.reduce(ClipPoint::plus) / points.size.toDouble()
        // The same frozen, physical viewing envelope as before; only numerical
        // precision and shared-edge construction change, not the opening depth.
        private val eyes = listOf(view.eye(false), view.eye(true)).map(ClipPoint::from)
        private val axialTravel = minOf(.10, abs(signedDepth) * .3)
        val sides = if (abs(signedDepth) < .00001) emptyList() else points.indices.map { i ->
            val start = points[i]
            val along = unit(points[(i + 1) % points.size] - start)
            val normal = unit(cross(forward, along))
            val inward = if (dot(normal, interior - start) < 0.0) normal * -1.0 else normal
            val slope = eyes.maxOf { eye ->
                val depth = dot(center - eye, forward)
                val reach = dot(inward, eye - start) + .20
                maxOf(0.0, reach) / maxOf(.00001, depth - axialTravel)
            } + .02
            val surface = unit(inward + forward * slope)
            Side(Plane(surface, dot(surface, start) / extent), along)
        }
        val volume = if (sides.isEmpty()) emptyList() else
            sides.map { it.plane } + Plane(forward, dot(forward, center) / extent)
    }

    private val cubePlanes = listOf(ClipPoint(1.0, 0.0, 0.0), ClipPoint(0.0, 1.0, 0.0), ClipPoint(0.0, 0.0, 1.0))
        .flatMap { axis -> listOf(Plane(axis, -1.0), Plane(axis * -1.0, -1.0)) }

    private data class Split(val outside: List<List<ClipPoint>>, val inside: List<ClipPoint>?)

    /** Partition into disjoint fragments using the same signed distances and crossing for both halves. */
    private fun split(face: List<ClipPoint>, planes: List<Plane>, includeBoundary: Boolean = false): Split {
        if (planes.isEmpty()) return Split(listOf(face), null)
        // Tangent contact is not volume overlap. A side being built, however,
        // must retain a coplanar boundary when clipping to its own volume.
        if (planes.any { plane -> face.all { if (includeBoundary) plane.distance(it) < 0.0 else plane.distance(it) <= 0.0 } }) {
            return Split(listOf(face), null)
        }
        val outside = mutableListOf<List<ClipPoint>>()
        var inside = face
        for (plane in planes) {
            val distances = inside.map(plane::distance)
            if (!includeBoundary && distances.all { it <= 0.0 }) return Split(outside + listOf(inside), null)
            if (distances.all { it >= 0.0 }) continue
            val front = mutableListOf<ClipPoint>()
            val back = mutableListOf<ClipPoint>()
            var previous = inside.last()
            var distance = distances.last()
            for ((index, point) in inside.withIndex()) {
                val next = distances[index]
                if (distance > 0.0 && next < 0.0 || distance < 0.0 && next > 0.0) {
                    // Traverse from the positive endpoint in either winding so
                    // both adjacent polygons get the very same intersection.
                    val crossing = if (distance > 0.0) {
                        previous + (point - previous) * (distance / (distance - next))
                    } else {
                        point + (previous - point) * (next / (next - distance))
                    }
                    front += crossing
                    back += crossing
                }
                if (next >= 0.0) front += point
                if (next <= 0.0) back += point
                previous = point
                distance = next
            }
            if (back.size >= 3) outside += back
            if (front.size < 3) return Split(outside, null)
            inside = front
        }
        return Split(outside, inside)
    }

    private fun cubeFaces(): List<List<ClipPoint>> = buildList {
        val x = ClipPoint(1.0, 0.0, 0.0)
        val y = ClipPoint(0.0, 1.0, 0.0)
        val z = ClipPoint(0.0, 0.0, 1.0)
        for ((normal, right, up) in listOf(Triple(x, y, z), Triple(y, z, x), Triple(z, x, y))) {
            for (side in listOf(-1.0, 1.0)) {
                val center = normal * side
                val face = listOf(center - right - up, center + right - up, center + right + up, center - right + up)
                add(if (side > 0.0) face else face.reversed())
            }
        }
    }

    /** Small CPU-only geometry value; convert to SDK float positions once after stitching. */
    private data class ClipPoint(val x: Double, val y: Double, val z: Double) {
        operator fun plus(other: ClipPoint) = ClipPoint(x + other.x, y + other.y, z + other.z)
        operator fun minus(other: ClipPoint) = ClipPoint(x - other.x, y - other.y, z - other.z)
        operator fun times(value: Double) = ClipPoint(x * value, y * value, z * value)
        operator fun div(value: Double) = ClipPoint(x / value, y / value, z / value)
        fun toVector3() = Vector3(x.toFloat(), y.toFloat(), z.toFloat())
        companion object {
            fun from(value: Vector3) = ClipPoint(value.x.toDouble(), value.y.toDouble(), value.z.toDouble())
        }
    }

    private fun unit(v: ClipPoint) = v / sqrt(dot(v, v))
    private fun dot(a: ClipPoint, b: ClipPoint) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: ClipPoint, b: ClipPoint) = ClipPoint(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
