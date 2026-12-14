package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

internal enum class SceneFace { FLOOR, WALL }
internal data class SceneSurfaceHit(val point: Vector3, val normal: Vector3)
internal data class SceneContactPatch(val face: SceneFace, val center: Vector3, val normal: Vector3, val radius: Float)

/** The real target grip ray, not the chasing free body center. Local grip is in body metres. */
internal class SceneFloorSight(val eye: Vector3, val gripTarget: Vector3? = null, val localGrip: Vector3 = Vector3.ZERO,
    val scaleAt: (Float) -> Float)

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

    fun project(previous: ShellPose, wanted: ShellPose, sight: SceneFloorSight? = null): ShellPose {
        val wallPose = wall?.project(source, previous, wanted, null)
        val pose = floor.project(source, previous, wallPose ?: wanted, wall?.normal, sight.takeIf { wallPose == null }) ?: wallPose ?: wanted
        floorPatch = floor.preview(pose)
        wallPatch = wall?.preview(pose)
        return pose
    }

    private class Contact(val face: SceneFace, val mount: MountContact, private var firstSweep: ShellPose?) {
        private var hit: SceneSurfaceHit? = null
        private var lastSightEye: Vector3? = null
        private var lastSightDirection: Vector3? = null
        private var lastSightPose: ShellPose? = null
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

        fun project(source: SceneSurfaceSource, presented: ShellPose, wanted: ShellPose, wallNormal: Vector3?, sight: SceneFloorSight? = null): ShellPose? {
            if (sight == null) clearSight()
            if (!source.ready(face)) {
                hit = null
                clearSight()
                if (firstSweep == null) firstSweep = presented
                return null
            }
            val previous = firstSweep ?: presented
            firstSweep = null
            val old = mount.surface(previous)
            val next = mount.surface(wanted)
            val axis = if (face == SceneFace.FLOOR) UP else normal ?: old.rotation.rotateVector(FRONT)
            // The active floor is the constraint for subsequent input, not a new vertical
            // cast at each remote free target. A real lift or finite edge releases it.
            if (sight != null) hit?.let { retained ->
                val aligned = align(next,retained.normal,null)
                val low = probes.minOf { p -> Vector3.dot(aligned.rotation.rotateVector(p * aligned.scale),retained.normal) }
                val gap = Vector3.dot(aligned.position-retained.point,retained.normal)+low
                if (gap <= RELEASE) {
                    val projected = projectSightFloor(source,sight,aligned,retained)
                    if (projected != null) return projected
                }
                hit = null
                clearSight()
            }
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
                var hit = if (sight != null) {
                    // A deep free target may be beyond the finite terrain; cast along its optical
                    // footprint, not vertically at its unreachable horizontal destination.
                    val ray = end - sight.eye
                    val length = ray.length()
                    if (length > 0f && ray.y < 0f) {
                        val direction = ray / length
                        source.hit(face, sight.eye, direction, length + range / -direction.y)
                    } else null
                } else source.hit(face, end + axis * outward, axis * -1f, outward + range)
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
                if (sight != null && push < -range) continue
                if (push > largestPush) { best = hit; largestPush = push }
            }
            hit = best
            val h = best ?: run { clearSight(); return null }
            val n = h.normal
            val aligned = align(next,n,wallNormal)
            if (sight != null) {
                val projected = projectSightFloor(source, sight, aligned, h)
                if (projected == null) { hit = null; clearSight() }
                return projected
            }
            // At a wall/floor corner keep the back flush while lifting the lowest foot onto the floor.
            val correction = if (wallNormal == null) n else n - wallNormal * Vector3.dot(n,wallNormal)
            val low = probes.minOf { p -> Vector3.dot(aligned.rotation.rotateVector(p * aligned.scale),n) }
            val gap = Vector3.dot(aligned.position - h.point,n) + low
            return mount.body(aligned.copy(position = aligned.position - correction * (gap / Vector3.dot(correction,n))))
        }

        private fun align(next: ShellPose, n: Vector3, wallNormal: Vector3?): ShellPose {
            if (wallNormal != null) return next
            val right = if (face == SceneFace.WALL) Vector3.cross(UP,n).normalize() else {
                val x = next.rotation.rotateVector(RIGHT)
                val tangent = x - n * Vector3.dot(x,n)
                if (tangent.length() > SKIN) tangent.normalize() else Vector3.cross(next.rotation.rotateVector(UP),n).normalize()
            }
            return next.copy(rotation = ModelSpatialDrag.rotationFromBasis(right,Vector3.cross(n,right),n))
        }

        private fun clearSight() {
            lastSightEye=null
            lastSightDirection=null
            lastSightPose=null
        }

        private fun supportExists(source: SceneSurfaceSource, surface: ShellPose, normal: Vector3) =
            probes.any { p ->
                val foot=surface.position+surface.rotation.rotateVector(p*surface.scale)
                source.hit(face,foot+normal*SKIN,normal*-1f,2f*SKIN)?.let { Vector3.dot(it.normal,normal)>.97f } == true
            }

        /** The actual local grip lies on the observed ray. Find its support-plane
         * intersection at the size that belongs to the resulting body-center distance. */
        private fun projectSightFloor(source: SceneSurfaceSource, sight: SceneFloorSight, aligned: ShellPose,
            floor: SceneSurfaceHit): ShellPose? {
            val n = floor.normal
            val target = (sight.gripTarget ?: aligned.position) - sight.eye
            val rayLength = target.length()
            if (rayLength == 0f) return null
            val direction = target / rayLength
            val previousDirection=lastSightDirection
            val previousPose=lastSightPose
            // A radial-only request does not change the floor contact position. Keep the actual
            // supported pose exactly, rather than letting raw depth/facing changes recalculate it.
            if (previousPose!=null && lastSightEye==sight.eye && previousDirection!=null &&
                Vector3.dot(direction-previousDirection,direction-previousDirection)<1e-8f &&
                supportExists(source,mount.surface(previousPose),n)) return previousPose
            val slope = Vector3.dot(direction,n)
            if (slope == 0f) return null
            val low = probes.minOf { p -> Vector3.dot(aligned.rotation.rotateVector(p),n) }
            val gripUnit = mount.body(aligned).rotation.rotateVector(sight.localGrip)
            val eyeHeight = Vector3.dot(sight.eye-floor.point,n)
            val gripHeight = Vector3.dot(gripUnit,n)-low
            fun scaleAt(distance: Float) = sight.scaleAt(maxOf(distance,.5f))
            fun gripDepth(scale: Float) = (gripHeight * scale-eyeHeight)/slope
            fun center(scale: Float) = sight.eye + direction*gripDepth(scale)-gripUnit*scale
            fun residual(distance: Float) = (center(scaleAt(distance))-sight.eye).length()-distance
            var near = 0f
            var far = ModelWindowLimits.MAX_DISTANCE_M
            // The floor lies outside the current workspace ray if no center distance within
            // the existing drag range can support this grip. Do not fall back to a remote foot.
            if (residual(far)>0f) return null
            repeat(24) {
                val mid = (near+far)*.5f
                if (residual(mid)>0f) near=mid else far=mid
            }
            val scale=scaleAt((near+far)*.5f)
            if (gripDepth(scale)<=0f) return null
            val placed=aligned.copy(position=center(scale),scale=scale)
            if (!supportExists(source,placed,n)) return null
            return mount.body(placed).also {
                lastSightEye=sight.eye
                lastSightDirection=direction
                lastSightPose=it
            }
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
