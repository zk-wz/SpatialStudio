package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SkeletonPoseComponent
import com.pico.spatial.core.math.Vector3

/** Visual only: never add a collider or make this skinned leaf an input target. */
internal class DeskNoteCoverHit(private val skin: Entity, private val triangles: DeskNoteCoverTriangles) {
    private val pose = skin.components.get<SkeletonPoseComponent>() ?: SkeletonPoseComponent().also { skin.components.set(it) }

    fun ray(owner: Entity, origin: Vector3, point: Vector3, limit: Float): Float {
        val hinge = pose.getJointTransform("CoverHinge") ?: return limit
        val inverse = hinge.quaternion.conjugate()
        fun local(p: Vector3) = inverse.rotateVector(skin.convertPositionFrom(p, owner) - hinge.position) / hinge.scale
        val a = local(origin)
        return triangles.nearest(a, local(point) - a, limit)
    }
}

/** The artist's Cover/Mesh has 1036 triangles, all weighted 1.0 to the root CoverHinge.
 * Transform its bind vertices (not the rest pose) once. Keep the round corners, holes and rim. */
internal class DeskNoteCoverTriangles(positions: FloatArray, private val indices: IntArray) {
    private val vertices = positions // The SDK returns an owned CPU snapshot.
    private val min: Vector3
    private val max: Vector3
    init {
        var x0 = Float.POSITIVE_INFINITY; var y0 = x0; var z0 = x0
        var x1 = Float.NEGATIVE_INFINITY; var y1 = x1; var z1 = x1
        for (i in positions.indices step 3) {
            // DeskNoteMotionFade_1.usdz /Armature/Cover/Skeleton.bindTransforms[CoverHinge]:
            // its local X/Y/Z axes point along mesh +Z/+X/+Y. geomBindTransform is identity.
            val x = positions[i + 2] + .08143148f
            val y = positions[i] + .1673919f
            val z = positions[i + 1] - 2.0014894f
            positions[i] = x; positions[i + 1] = y; positions[i + 2] = z
            x0 = minOf(x0, x); y0 = minOf(y0, y); z0 = minOf(z0, z)
            x1 = maxOf(x1, x); y1 = maxOf(y1, y); z1 = maxOf(z1, z)
        }
        min = Vector3(x0, y0, z0); max = Vector3(x1, y1, z1)
    }

    /** t in origin + t * direction is invariant under the full owner-to-joint transform. */
    fun nearest(origin: Vector3, direction: Vector3, limit: Float): Float {
        var enter = 0f; var exit = limit
        fun slab(a: Float, d: Float, low: Float, high: Float): Boolean {
            if (d == 0f) return a >= low && a <= high
            val p = (low - a) / d; val q = (high - a) / d
            enter = maxOf(enter, minOf(p, q)); exit = minOf(exit, maxOf(p, q))
            return enter <= exit
        }
        if (!slab(origin.x, direction.x, min.x, max.x) || !slab(origin.y, direction.y, min.y, max.y) ||
            !slab(origin.z, direction.z, min.z, max.z)) return limit
        // Two-sided Möller–Trumbore; no per-triangle Vector3 allocation.
        var nearest = limit
        for (i in indices.indices step 3) {
            val a = indices[i] * 3; val b = indices[i + 1] * 3; val c = indices[i + 2] * 3
            val ux = vertices[b] - vertices[a]; val uy = vertices[b + 1] - vertices[a + 1]; val uz = vertices[b + 2] - vertices[a + 2]
            val vx = vertices[c] - vertices[a]; val vy = vertices[c + 1] - vertices[a + 1]; val vz = vertices[c + 2] - vertices[a + 2]
            val px = direction.y * vz - direction.z * vy; val py = direction.z * vx - direction.x * vz; val pz = direction.x * vy - direction.y * vx
            val det = ux * px + uy * py + uz * pz
            if (det == 0f) continue
            val dx = origin.x - vertices[a]; val dy = origin.y - vertices[a + 1]; val dz = origin.z - vertices[a + 2]
            val u = (dx * px + dy * py + dz * pz) / det
            if (u < 0f || u > 1f) continue
            val qx = dy * uz - dz * uy; val qy = dz * ux - dx * uz; val qz = dx * uy - dy * ux
            val v = (direction.x * qx + direction.y * qy + direction.z * qz) / det
            if (v < 0f || u + v > 1f) continue
            val t = (vx * qx + vy * qy + vz * qz) / det
            if (t > 0f && t < nearest) nearest = t
        }
        return nearest
    }
}
