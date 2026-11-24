package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Offset the convex outline on its outside only. At a corner the inner side stays on the vertex. */
internal fun passthroughRiftBorderMesh(outline: List<Vector3>, width: Float): MeshModel {
    val edges = outline.indices.map { index -> outline[(index + 1) % outline.size] - outline[index] }
    val lengths = edges.map(::length)
    val normals = edges.zip(lengths) { edge, size -> Vector3(edge.y, -edge.x, 0f) / size }
    val perimeter = lengths.sum()
    val positions = mutableListOf<Vector3>()
    val coordinates = mutableListOf<Vector2>()
    var traveled = 0f

    fun row(point: Vector3, normal: Vector3, u: Float) {
        positions += point
        positions += point + normal * (width * riftWidth(u * TAU))
        coordinates += Vector2(u, .5f)
        coordinates += Vector2(u, 1f)
    }

    for (index in outline.indices) {
        val start = outline[index]
        val normal = normals[index]
        val size = lengths[index]
        val steps = maxOf(3, ceil(size / .024f).toInt())
        for (step in 0 until steps) {
            val fraction = step.toFloat() / steps
            row(start + edges[index] * fraction, normal, (traveled + size * fraction) / perimeter)
        }
        traveled += size
        val next = (index + 1) % outline.size
        val nextNormal = normals[next]
        val turn = atan2(abs(normal.x * nextNormal.y - normal.y * nextNormal.x),
            normal.x * nextNormal.x + normal.y * nextNormal.y)
        val joinSteps = ceil(turn / (PI.toFloat() / 6f)).toInt()
        for (step in 0 until joinSteps) {
            val angle = turn * step / joinSteps
            val offset = Vector3(normal.x * cos(angle) - normal.y * sin(angle),
                normal.x * sin(angle) + normal.y * cos(angle), 0f)
            row(outline[next], offset, traveled / perimeter)
        }
    }
    positions += positions[0]
    positions += positions[1]
    coordinates += Vector2(1f, .5f)
    coordinates += Vector2(1f, 1f)
    return strip(positions, coordinates, 2)
}

internal fun passthroughRiftTrailMesh(points: List<Vector3>, eye: Vector3): MeshModel {
    val positions = ArrayList<Vector3>(points.size * 3)
    val coordinates = ArrayList<Vector2>(points.size * 3)
    var side = Vector3(1f, 0f, 0f)
    var traveled = 0f
    for ((index, point) in points.withIndex()) {
        if (index > 0) traveled += length(point - points[index - 1])
        val tangent = points[minOf(index + 1, points.lastIndex)] - points[maxOf(index - 1, 0)]
        val ray = point - eye
        val perpendicular = Vector3(tangent.y * ray.z - tangent.z * ray.y,
            tangent.z * ray.x - tangent.x * ray.z, tangent.x * ray.y - tangent.y * ray.x)
        val size = length(perpendicular)
        if (size > .000001f) side = perpendicular / size
        val taper = (.3f + traveled / .032f).coerceAtMost(1f)
        val width = .0095f * riftWidth(traveled * TAU / .24f) * taper
        val u = traveled / (traveled + .48f)
        positions += point - side * width
        positions += point
        positions += point + side * width
        coordinates += Vector2(u, 0f)
        coordinates += Vector2(u, .5f)
        coordinates += Vector2(u, 1f)
    }
    return strip(positions, coordinates, 3)
}

private fun strip(positions: List<Vector3>, coordinates: List<Vector2>, columns: Int): MeshModel {
    val indices = buildList {
        for (row in 0 until positions.size / columns - 1) for (column in 0 until columns - 1) {
            val a = row * columns + column
            val b = a + columns
            if (positions[a] != positions[b]) {
                add(a)
                add(a + 1)
                add(b)
            }
            add(b)
            add(a + 1)
            add(b + 1)
        }
    }
    return MeshModel(positions, indices, uv0 = coordinates)
}

private fun riftWidth(phase: Float) =
    .77f + .16f * sin(3f * phase + .7f) + .12f * cos(7f * phase) - .20f * abs(sin(19f * phase))

private fun length(point: Vector3) = hypot(hypot(point.x, point.y), point.z)

private const val TAU = 6.2831855f
