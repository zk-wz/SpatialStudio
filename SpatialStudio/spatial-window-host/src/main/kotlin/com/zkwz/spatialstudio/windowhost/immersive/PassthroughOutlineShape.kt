package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val POLYGON_EPSILON = .00001f
private const val MAX_OUTLINE_VERTICES = 32

/** One convex boundary drives the opening, depth queries, and the four boundary handles. */
internal class PassthroughPolygon private constructor(val outline: List<Vector3>, val area: Double) {
    private val edges = outline.indices.map { Edge(outline[it], outline[(it + 1) % outline.size]) }
    val center: Vector3 by lazy {
        if (contains(0f, 0f) && edges.none { distanceSquared(Vector3.ZERO, it.a, it.b) <= POLYGON_EPSILON }) {
            Vector3.ZERO
        } else {
            outline.reduce(Vector3::plus) / outline.size.toFloat()
        }
    }

    fun contains(x: Float, y: Float): Boolean {
        val point = Vector3(x, y, 0f)
        return edges.all { turn(it.a, it.b, point) >= 0.0 }
    }

    fun resemblesRectangle(halfWidth: Float, halfHeight: Float): Boolean {
        if (outline.size < 4) return false
        val hull = outline.map { Vector3(it.x * halfWidth, it.y * halfHeight, 0f) }
        val box = hull.indices.minOf { index ->
            val edge = hull[(index + 1) % hull.size] - hull[index]
            val lengthSquared = edge.x * edge.x + edge.y * edge.y
            val along = hull.map { it.x * edge.x + it.y * edge.y }
            val across = hull.map { cross(edge, it) }
            (along.max() - along.min()) * (across.max() - across.min()) / lengthSquared
        }
        return area * halfWidth * halfHeight >= box * .86
    }

    fun resizeOutline(halfWidth: Float, halfHeight: Float, gap: Float): PolygonResizeOutline {
        val normals = edges.map { edge ->
            val x = edge.delta.x * halfWidth
            val y = edge.delta.y * halfHeight
            Vector3(y, -x, 0f) / hypot(x, y)
        }
        val points = buildList {
            for (index in outline.indices) {
                val vertex = Vector3(outline[index].x * halfWidth, outline[index].y * halfHeight, 0f)
                val previous = normals[(index + normals.lastIndex) % normals.size]
                val next = normals[index]
                val halfTurn = atan2(abs(cross(previous, next)), previous.x * next.x + previous.y * next.y) / 2f
                val cosine = cos(halfTurn)
                val sine = sin(halfTurn)
                val bisector = Vector3(previous.x * cosine - previous.y * sine,
                    previous.x * sine + previous.y * cosine, 0f)
                if (cosine >= .5f) {
                    add(vertex + bisector * (gap / cosine))
                } else {
                    // Clip acute miters while keeping both legs on their parallel offset lines.
                    val tip = vertex + bisector * (2f * gap)
                    val tangent = Vector3(-bisector.y, bisector.x, 0f)
                    val halfSpan = (gap - 2f * gap * cosine) / sine
                    add(tip - tangent * halfSpan)
                    add(tip + tangent * halfSpan)
                }
            }
        }
        return PolygonResizeOutline(points, Vector3(center.x * halfWidth, center.y * halfHeight, 0f), halfWidth, halfHeight)
    }

    private data class Edge(val a: Vector3, val b: Vector3) {
        val delta = b - a
    }

    companion object {
        fun fromOutline(points: List<Vector3>): PassthroughPolygon? {
            val outline = convexHull(points)
            val area = area(outline)
            // Strokes without enclosed area remain in drawing mode.
            return if (area <= 2e-6) null else PassthroughPolygon(outline, area)
        }
    }
}

internal class PolygonResizeOutline(private val points: List<Vector3>, private val center: Vector3,
    private val halfWidth: Float, private val halfHeight: Float) {
    fun mark(sx: Float, sy: Float): PolygonResizeMark {
        val direction = Vector3(sx * halfWidth, sy * halfHeight, 0f)
        var edgeIndex = points.indices.maxBy { points[it].x * sx + points[it].y * sy }
        var fraction = 0f
        var farthest = 0f
        for (index in points.indices) {
            val start = points[index]
            val edge = points[(index + 1) % points.size] - start
            val denominator = cross(direction, edge)
            if (abs(denominator) < POLYGON_EPSILON) continue
            val offset = start - center
            val rayDistance = cross(offset, edge) / denominator
            val edgeFraction = cross(offset, direction) / denominator
            if (rayDistance > farthest && edgeFraction in -POLYGON_EPSILON..(1f + POLYGON_EPSILON)) {
                edgeIndex = index
                fraction = edgeFraction.coerceIn(0f, 1f)
                farthest = rayDistance
            }
        }
        return PolygonResizeMark(points, edgeIndex, fraction)
    }
}

/** The marker follows the perimeter on both sides of the diagonal intersection. */
internal class PolygonResizeMark(points: List<Vector3>, edge: Int, fraction: Float) {
    private val distances = FloatArray(points.size + 1)
    init {
        for (index in points.indices) {
            val delta = points[(index + 1) % points.size] - points[index]
            distances[index + 1] = distances[index] + hypot(delta.x, delta.y)
        }
    }

    private val perimeter = distances.last()
    private val middle = distances[edge] + (distances[edge + 1] - distances[edge]) * fraction
    val anchor = points[edge] + (points[(edge + 1) % points.size] - points[edge]) * fraction
    val contours: List<List<Pair<Float, Float>>> = run {
        val halfSpan = minOf(.025f, perimeter / 16f)
        val start = middle - halfSpan
        val end = middle + halfSpan
        fun onEdge(distance: Float): Vector3 {
            val along = ((distance % perimeter) + perimeter) % perimeter
            val index = (0 until points.size).first { distances[it + 1] > along }
            val fraction = (along - distances[index]) / (distances[index + 1] - distances[index])
            return points[index] + (points[(index + 1) % points.size] - points[index]) * fraction
        }
        val vertices = points.indices.map { index ->
            val offset = distances[index] - middle
            if (offset < -perimeter / 2f) distances[index] + perimeter
            else if (offset > perimeter / 2f) distances[index] - perimeter else distances[index]
        }.filter { it > start && it < end }
        listOf((vertices + start + end).sorted().map { distance ->
            val point = onEdge(distance) - anchor
            (.5f + point.x / TILE_M) to (.5f - point.y / TILE_M)
        })
    }

    companion object { const val TILE_M = .08f }
}

/** Clean in projection space before the points are allowed to determine the window bounds. */
internal fun simplifyPassthroughStroke(points: List<Vector3>): List<Vector3> {
    val shortSide = minOf(points.maxOf { it.x } - points.minOf { it.x },
        points.maxOf { it.y } - points.minOf { it.y })
    var cleaned = points
    while (cleaned.size > 3) {
        val detour = shortDetour(cleaned, shortSide) ?: break
        cleaned = listOf(detour.junction) + (detour.resumeAt..detour.lastKept).map { cleaned[it % cleaned.size] }
    }

    val outline = convexHull(cleaned).toMutableList()
    val edgeTolerance = shortSide * .035f
    while (outline.size > 3) {
        val errors = outline.indices.map { index ->
            distanceSquared(outline[index], outline[(index + outline.lastIndex) % outline.size],
                outline[(index + 1) % outline.size])
        }
        val index = errors.indices.minBy { errors[it] }
        if (outline.size <= MAX_OUTLINE_VERTICES && errors[index] > edgeTolerance * edgeTolerance) break
        outline.removeAt(index)
    }
    return outline
}

private data class StrokeDetour(val junction: Vector3, val resumeAt: Int, val lastKept: Int)

/** Prefer a true crossing. Nearly closed detours must travel well beyond their return gap. */
private fun shortDetour(points: List<Vector3>, shortSide: Float): StrokeDetour? {
    fun point(index: Int) = points[index % points.size]
    val maxReach = shortSide * .17f
    val maxLength = shortSide * .65f
    val returnGap = shortSide * .035f
    var nearReturn: StrokeDetour? = null
    var closestReturn = returnGap
    for (start in points.indices) {
        val a = point(start)
        val b = point(start + 1)
        val first = b - a
        val firstLength = length2d(first)
        var interiorLength = 0f
        for (end in start + 2..start + points.size - 2) {
            val c = point(end)
            val d = point(end + 1)
            interiorLength += length2d(c - point(end - 1))
            if (interiorLength > maxLength) break

            val last = d - c
            val separation = c - a
            val determinant = cross(first, last)
            if (abs(determinant) > maxReach * maxReach * POLYGON_EPSILON) {
                val t = cross(separation, last) / determinant
                val u = cross(separation, first) / determinant
                if (t in 0f..1f && u in 0f..1f) {
                    val joint = a + first * t
                    val length = firstLength * (1f - t) + interiorLength + length2d(last) * u
                    if (length <= maxLength &&
                        (start + 1..end).all { length2d(point(it) - joint) <= maxReach }) {
                        return StrokeDetour(joint, end + 1, start + points.size)
                    }
                }
            }

            val gap = length2d(separation)
            val length = firstLength + interiorLength
            if (end >= start + points.size - 2 || gap >= closestReturn ||
                length < maxOf(3f * gap, shortSide * .055f) || length > maxLength) continue
            val incoming = a - point(start + points.lastIndex)
            val dot = incoming.x * last.x + incoming.y * last.y
            if (dot < -.45f * length2d(incoming) * length2d(last)) continue
            val joint = (a + c) * .5f
            if ((start + 1 until end).all { length2d(point(it) - joint) <= maxReach }) {
                nearReturn = StrokeDetour(joint, end + 1, start + points.lastIndex)
                closestReturn = gap
            }
        }
    }
    return nearReturn
}

private fun length2d(point: Vector3) = hypot(point.x, point.y)

private fun convexHull(points: List<Vector3>): List<Vector3> {
    val sorted = points.distinctBy { it.x to it.y }.sortedWith(compareBy<Vector3> { it.x }.thenBy { it.y })
    return convexChain(sorted) + convexChain(sorted.asReversed())
}

private fun convexChain(points: List<Vector3>): List<Vector3> {
    val chain = ArrayList<Vector3>(points.size)
    for (point in points) {
        while (chain.size >= 2 && turn(chain[chain.lastIndex - 1], chain.last(), point) <= 0.0) {
            chain.removeAt(chain.lastIndex)
        }
        chain.add(point)
    }
    return chain.dropLast(1)
}

private fun distanceSquared(point: Vector3, a: Vector3, b: Vector3): Float {
    val edge = b - a
    val delta = point - a
    val length = edge.x * edge.x + edge.y * edge.y
    val t = if (length > 0f) ((delta.x * edge.x + delta.y * edge.y) / length).coerceIn(0f, 1f) else 0f
    val offset = delta - edge * t
    return offset.x * offset.x + offset.y * offset.y
}

private fun area(points: List<Vector3>): Double {
    var sum = 0.0
    for (index in 1 until points.lastIndex) sum += turn(points[0], points[index], points[index + 1])
    return sum * .5
}

private fun turn(a: Vector3, b: Vector3, c: Vector3) =
    (b.x.toDouble() - a.x) * (c.y.toDouble() - a.y) - (b.y.toDouble() - a.y) * (c.x.toDouble() - a.x)

private fun cross(a: Vector3, b: Vector3) = a.x * b.y - a.y * b.x
