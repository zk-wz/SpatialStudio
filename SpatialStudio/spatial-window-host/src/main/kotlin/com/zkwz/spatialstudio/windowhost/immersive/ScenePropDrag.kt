package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

internal enum class SceneFace { FLOOR, WALL }
internal data class SceneSurfaceHit(val point: Vector3, val normal: Vector3)
internal data class SceneContactPatch(val face: SceneFace, val center: Vector3, val normal: Vector3, val radius: Float)

/** A finite, measured surface of the displayed environment, in placement-owner metres. */
internal fun interface SceneSurfaceSource {
    fun ready(face: SceneFace): Boolean = true
    fun hit(face: SceneFace, origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit?
}

/** Owned by one grab. The model's committed pose remains the only persistent state. */
internal class ScenePropDrag(val source: SceneSurfaceSource, kind: DeskPropKind, body: MountBody, pickup: ShellPose) {
    private val floor = Contact(SceneFace.FLOOR, checkNotNull(body.contact(DeskPropKind.TABLE, CuboidFace.TOP)), pickup)
    private val wall = if (kind == DeskPropKind.BLACKBOARD)
        Contact(SceneFace.WALL, checkNotNull(body.contact(DeskPropKind.BLACKBOARD, CuboidFace.FRONT)), pickup) else null
    var floorPatch: SceneContactPatch? = null; private set
    var wallPatch: SceneContactPatch? = null; private set

    fun project(previous: ShellPose, wanted: ShellPose): ShellPose {
        val wallPose = wall?.project(source, previous, wanted, null)
        val pose = floor.project(source, previous, wallPose ?: wanted, wall?.normal) ?: wallPose ?: wanted
        floorPatch = floor.preview(pose)
        wallPatch = wall?.preview(pose)
        return pose
    }

    private class Contact(val face: SceneFace, val mount: MountContact, private var firstSweep: ShellPose?) {
        private var hit: SceneSurfaceHit? = null
        val normal get() = hit?.normal
        private val footRadius = (mount.bounds.max - mount.bounds.min).length() * .5f

        fun preview(pose: ShellPose): SceneContactPatch? {
            val h = hit ?: return null
            val n = h.normal
            val center = pose.position + pose.rotation.rotateVector(mount.anchor * pose.scale)
            val projected = center - n * Vector3.dot(center - h.point, n)
            return SceneContactPatch(face, projected, n, footRadius * pose.scale + .24f)
        }
        // A round pedestal uses points on the disk, not the four empty corners of its box.
        private val probes = mount.bounds.let { b ->
            val mid = (b.min + b.max) * .5f
            fun point(x: Float, y: Float) = Vector3(x, y, b.min.z)
            if (mount.roundFoot) arrayOf(point(mid.x,mid.y), point(b.min.x,mid.y), point(b.max.x,mid.y),
                point(mid.x,b.min.y), point(mid.x,b.max.y))
            else arrayOf(point(mid.x,mid.y), point(b.min.x,b.min.y), point(b.min.x,b.max.y),
                point(b.max.x,b.min.y), point(b.max.x,b.max.y))
        }

        fun project(source: SceneSurfaceSource, presented: ShellPose, wanted: ShellPose, wallNormal: Vector3?): ShellPose? {
            if (!source.ready(face)) {
                hit = null
                if (firstSweep == null) firstSweep = presented
                return null
            }
            val previous = firstSweep ?: presented
            firstSweep = null
            val old = mount.surface(previous)
            val next = mount.surface(wanted)
            val axis = if (face == SceneFace.FLOOR) UP else normal ?: old.rotation.rotateVector(FRONT)
            val range = if (normal == null) SNAP else RELEASE
            var best: SceneSurfaceHit? = null
            var largestPush = Float.NEGATIVE_INFINITY
            for (p in probes) {
                val start = old.position + old.rotation.rotateVector(p * old.scale)
                val end = next.position + next.rotation.rotateVector(p * next.scale)
                val travel = end - start
                // Probe at the destination footprint. Start on the exposed side of the last
                // presented pose even if a single event travels a metre through the surface.
                val outward = maxOf(0f, -Vector3.dot(travel,axis), Vector3.dot(previous.position-end,axis)) + SKIN
                var hit = source.hit(face, end + axis * outward, axis * -1f, outward + range)
                if (hit == null && face == SceneFace.WALL) {
                    // A sideways approach need not be parallel to the board's original normal.
                    val length = travel.length()
                    if (length > SKIN) {
                        val direction = travel * (1f / length)
                        val crossing = source.hit(face, start - direction * SKIN, direction, length + SKIN)
                        if (crossing != null && Vector3.dot(previous.position - crossing.point, crossing.normal) > 0f) {
                            // Recheck the projected endpoint: a swept hit does not make a finite wall infinite.
                            val back = Vector3.dot(crossing.point - end, crossing.normal) + SKIN
                            if (back > 0f) hit = source.hit(face, end + crossing.normal * back, crossing.normal * -1f, back + SKIN)
                        }
                    }
                }
                hit ?: continue
                if (Vector3.dot(previous.position - hit.point, hit.normal) < -SKIN) continue
                val push = Vector3.dot(hit.point - end, hit.normal)
                if (push > largestPush) { best = hit; largestPush = push }
            }
            hit = best
            val h = best ?: return null
            val n = h.normal
            val aligned = if (wallNormal != null) next else {
                val right = if (face == SceneFace.WALL) Vector3.cross(UP,n).normalize() else {
                    val x = next.rotation.rotateVector(RIGHT)
                    val tangent = x - n * Vector3.dot(x,n)
                    if (tangent.length() > SKIN) tangent.normalize() else Vector3.cross(next.rotation.rotateVector(UP), n).normalize()
                }
                next.copy(rotation = ModelSpatialDrag.rotationFromBasis(right,Vector3.cross(n,right),n))
            }
            // At a wall/floor corner keep the back flush while lifting the lowest foot onto the floor.
            val correction = if (wallNormal == null) n else n - wallNormal * Vector3.dot(n,wallNormal)
            val low = probes.minOf { p -> Vector3.dot(aligned.rotation.rotateVector(p * aligned.scale),n) }
            val gap = Vector3.dot(aligned.position - h.point,n) + low
            return mount.body(aligned.copy(position = aligned.position - correction * (gap / Vector3.dot(correction,n))))
        }
    }

    private companion object {
        val UP = Vector3(0f,1f,0f)
        val FRONT = Vector3(0f,0f,1f)
        val RIGHT = Vector3(1f,0f,0f)
        const val SKIN = .001f
        const val SNAP = .075f
        const val RELEASE = .11f
    }
}
