package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

private const val MAX_CORNER_CANDIDATES = 64
private const val RECTANGLE_AREA_FRACTION = .76

/** Four corners cover a rectangle's hull. An ideal ellipse allows at most 2/π of its area. */
internal fun classifyPassthroughOutline(outline: List<Vector3>): PassthroughDebugShape {
    val sorted = outline.sortedWith(compareBy<Vector3> { it.x }.thenBy { it.y })
    val hull = convexChain(sorted) + convexChain(sorted.asReversed())
    if (hull.size <= 4) return PassthroughDebugShape.RECTANGLE

    val hullArea = (2 until hull.size).sumOf { area2(hull.first(), hull[it - 1], hull[it]) }
    val corners = if (hull.size <= MAX_CORNER_CANDIDATES) hull else {
        List(MAX_CORNER_CANDIDATES) { hull[it * hull.size / MAX_CORNER_CANDIDATES] }
    }
    val requiredArea = hullArea * RECTANGLE_AREA_FRACTION
    // For each diagonal, its two largest triangles form the largest quadrilateral on that diagonal.
    for (start in 0 until corners.size - 3) {
        val a = corners[start]
        for (end in start + 2 until corners.lastIndex) {
            val c = corners[end]
            var leftArea = 0.0
            for (index in start + 1 until end) leftArea = maxOf(leftArea, area2(a, corners[index], c))
            for (index in end + 1 until corners.size) {
                if (leftArea + area2(a, c, corners[index]) >= requiredArea) return PassthroughDebugShape.RECTANGLE
            }
        }
    }
    return PassthroughDebugShape.ELLIPSE
}

private fun convexChain(points: List<Vector3>): List<Vector3> {
    val chain = ArrayList<Vector3>(points.size)
    for (point in points) {
        while (chain.size >= 2 && area2(chain[chain.size - 2], chain.last(), point) <= 0.0) {
            chain.removeAt(chain.lastIndex)
        }
        chain.add(point)
    }
    return chain.dropLast(1)
}

private fun area2(a: Vector3, b: Vector3, c: Vector3): Double =
    (b.x.toDouble() - a.x) * (c.y.toDouble() - a.y) - (b.y.toDouble() - a.y) * (c.x.toDouble() - a.x)
