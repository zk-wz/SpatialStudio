package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.ensureActive

internal class SceneryRay(val face: SceneFace, val origin: Vector3, val direction: Vector3, var distance: Float) {
    var normal: Vector3? = null
}

/** Static BVH over the SDK triangle indices; no Scene collision leaves, input hits, or per-ray scans of the mesh. */
internal class SceneryTriangles(private val p: FloatArray, private val indices: IntArray, mirrored: Boolean,
    construction: CoroutineContext) {
    private val winding = if (mirrored) -1f else 1f
    private class Node(val first: Int, val end: Int) {
        val low = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        val high = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        var left: Node? = null
        var right: Node? = null

        fun intersects(ray: SceneryRay): Boolean {
            var near = 0f; var far = ray.distance
            for (axis in 0..2) {
                val o = when (axis) { 0 -> ray.origin.x; 1 -> ray.origin.y; else -> ray.origin.z }
                val d = when (axis) { 0 -> ray.direction.x; 1 -> ray.direction.y; else -> ray.direction.z }
                if (d == 0f) {
                    if (o < low[axis] || o > high[axis]) return false
                } else {
                    val a = (low[axis] - o) / d; val b = (high[axis] - o) / d
                    near = maxOf(near, minOf(a, b)); far = minOf(far, maxOf(a, b))
                    if (near > far) return false
                }
            }
            return true
        }
    }
    private val root = build(0, indices.size, construction)
    val topY get() = root.high[1]

    private fun build(first: Int, end: Int, context: CoroutineContext): Node {
        context.ensureActive()
        val node = Node(first, end)
        for (i in first until end) {
            val v = indices[i] * 3
            for (axis in 0..2) {
                val x = p[v + axis]
                if (x < node.low[axis]) node.low[axis] = x
                if (x > node.high[axis]) node.high[axis] = x
            }
        }
        val count = (end - first) / 3
        if (count <= 16) return node
        var axis = 0
        for (k in 1..2) if (node.high[k] - node.low[k] > node.high[axis] - node.low[axis]) axis = k
        val split = (node.low[axis] + node.high[axis]) * 1.5f // Three times the axis midpoint; compare to summed vertices.
        var middle = first
        for (i in first until end step 3) {
            if (p[indices[i]*3+axis] + p[indices[i+1]*3+axis] + p[indices[i+2]*3+axis] < split) {
                if (i != middle) for (k in 0..2) {
                    val tmp = indices[i+k]; indices[i+k] = indices[middle+k]; indices[middle+k] = tmp
                }
                middle += 3
            }
        }
        // Keep tree depth bounded even for long overlapping triangles with coincident centroids.
        val margin = (count / 8) * 3
        if (middle - first < margin || end - middle < margin) middle = first + (count / 2) * 3
        node.left = build(first, middle, context); node.right = build(middle, end, context)
        return node
    }

    fun cast(ray: SceneryRay) = visit(root, ray)

    private fun visit(node: Node, ray: SceneryRay) {
        if (!node.intersects(ray)) return
        val left = node.left
        if (left != null) { visit(left, ray); visit(checkNotNull(node.right), ray); return }
        val o = ray.origin; val d = ray.direction
        for (i in node.first until node.end step 3) {
            val a = indices[i] * 3; val b = indices[i+1] * 3; val c = indices[i+2] * 3
            val ux = p[b]-p[a]; val uy = p[b+1]-p[a+1]; val uz = p[b+2]-p[a+2]
            val vx = p[c]-p[a]; val vy = p[c+1]-p[a+1]; val vz = p[c+2]-p[a+2]
            val nx = uy*vz-uz*vy; val ny = uz*vx-ux*vz; val nz = ux*vy-uy*vx
            val area2 = nx*nx + ny*ny + nz*nz
            val dot = d.x*nx + d.y*ny + d.z*nz
            if (dot*dot <= 1e-12f*area2) continue // Parallel ray or zero-area triangle.
            when (ray.face) {
                SceneFace.FLOOR -> if (ny*winding <= 0f || ny*ny < .75f*area2 || dot*winding >= 0f) continue
                SceneFace.WALL -> if (ny*ny > .067f*area2) continue
            }
            val tx = o.x-p[a]; val ty = o.y-p[a+1]; val tz = o.z-p[a+2]
            val t = -(nx*tx + ny*ty + nz*tz) / dot
            if (!(t >= 0f && t <= ray.distance)) continue
            // Barycentric coordinates of the plane hit (Möller–Trumbore).
            val u = (tx*(vy*d.z-vz*d.y) + ty*(vz*d.x-vx*d.z) + tz*(vx*d.y-vy*d.x)) / dot
            if (u < 0f || u > 1f) continue
            val v = (d.x*(uy*tz-uz*ty) + d.y*(uz*tx-ux*tz) + d.z*(ux*ty-uy*tx)) / dot
            if (v < 0f || u+v > 1f) continue
            val sign = if (dot < 0f) 1f else -1f
            val s = sign / sqrt(area2)
            ray.distance = t
            ray.normal = Vector3(nx*s, ny*s, nz*s)
        }
    }
}
