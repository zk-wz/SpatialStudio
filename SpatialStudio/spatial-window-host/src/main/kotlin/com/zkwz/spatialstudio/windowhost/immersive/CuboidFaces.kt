package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Back face of the notebook's rigid back cover or the window body, in unscaled object space. */
internal data class ContactBounds(val min: Vector3, val max: Vector3)

/** The six flat patches of models/right_cuboid.glb, in the centered visual's local axes.
 * The mesh has bevels: its outer bounding rectangle is not itself a usable face. */
internal enum class CuboidFace(val normal: Vector3) {
    RIGHT(Vector3(1f,0f,0f)), LEFT(Vector3(-1f,0f,0f)),
    TOP(Vector3(0f,1f,0f)), BOTTOM(Vector3(0f,-1f,0f)),
    FRONT(Vector3(0f,0f,1f)), BACK(Vector3(0f,0f,-1f));

    fun planeDepth(half: Vector3, patch: DeskPropPatch?) = patch?.depth ?: abs(Vector3.dot(normal,half))
    fun gap(pose: ShellPose, bounds: ContactBounds, half: Vector3, patch: DeskPropPatch?) =
        Vector3.dot(normal,pose.position) - planeDepth(half,patch) + bounds.min.z * pose.scale

    fun project(free: ShellPose, mount: MountContact, half: Vector3, gap: Float, patch: DeskPropPatch?,
        allowOverhang: Boolean = false): ShellPose? {
        val right = if (normal.y == 0f) Vector3.cross(UP,normal) else {
            val previous = free.rotation.rotateVector(X)
            val tangent = previous - normal * Vector3.dot(normal,previous)
            if (tangent.length() < 1e-4f) X else tangent.normalize()
        }
        val top = Vector3.cross(normal,right)
        val local = ShellPose(free.position - normal * gap,ModelSpatialDrag.rotationFromBasis(right,top,normal),free.scale)
        fun fullySupported(pose: ShellPose) = supportFailure(pose,mount,half,1e-5f,patch) == null
        if (fullySupported(local)) return local
        patch?.settle(local,mount,::fullySupported)?.let { return it }
        return local.takeIf { allowOverhang && patch?.overlaps(it,mount) == true }
    }

    fun supportFailure(local: ShellPose, mount: MountContact, half: Vector3, tolerance: Float, patch: DeskPropPatch?): PropDrop? {
        val bounds = mount.bounds
        val x = local.rotation.rotateVector(X) * local.scale
        val y = local.rotation.rotateVector(UP) * local.scale
        val back = local.position + local.rotation.rotateVector(Z) * (bounds.min.z * local.scale)
        if (mount.roundFoot && patch?.kind == DeskPropKind.TABLE) {
            val radius = .5f * (bounds.max.x - bounds.min.x)
            val center = back + x * (.5f*(bounds.min.x+bounds.max.x)) + y * (.5f*(bounds.min.y+bounds.max.y))
            val tilt = kotlin.math.hypot(Vector3.dot(normal,x),Vector3.dot(normal,y))
            return when {
                !(abs(Vector3.dot(normal,center)-patch.depth) + tilt*radius <= tolerance) -> PropDrop.OFF_FACE
                !patch.contains(center,radius*local.scale) -> PropDrop.EDGE_UNBOUND
                else -> null
            }
        }
        // All six patches are convex: containment of the four actual back corners is sufficient.
        for (i in 0..3) {
            val p = back + x * (if (i and 1 == 0) bounds.min.x else bounds.max.x) +
                y * (if (i and 2 == 0) bounds.min.y else bounds.max.y)
            if (abs(Vector3.dot(normal,p) - planeDepth(half,patch)) > tolerance) return PropDrop.OFF_FACE
            val inside = containsPoint(p, half, patch)
            if (!inside) return PropDrop.EDGE_UNBOUND
        }
        return null
    }

    fun containsPoint(p: Vector3, half: Vector3, patch: DeskPropPatch?): Boolean = patch?.contains(p) ?: when (this) {
        RIGHT, LEFT -> abs(p.y) <= half.y * .75f && abs(p.z) <= half.z * FLAT_DEPTH
        TOP, BOTTOM -> abs(p.x) <= half.x * .875f && abs(p.z) <= half.z * FLAT_DEPTH
        FRONT, BACK -> onBroadFace(abs(p.x) / half.x, abs(p.y) / half.y)
    }

    companion object {
        private val X = Vector3(1f,0f,0f)
        private val UP = Vector3(0f,1f,0f)
        private val Z = Vector3(0f,0f,1f)
        private const val FLAT_DEPTH = .8727207f
        // Normalized outer loop of the front/back planar triangles (one symmetric quadrant).
        private val corner = floatArrayOf(.978787f,.748611f, .977854f,.777082f, .975206f,.803701f,
            .970845f,.829399f, .964843f,.853741f, .957304f,.876307f, .948356f,.896712f,
            .938154f,.914607f, .926871f,.929685f, .914700f,.941689f, .901850f,.950413f,
            .888541f,.955708f, .874306f,.957574f)
        private fun onBroadFace(x: Float, y: Float): Boolean {
            if (x > corner[0] || y > corner.last()) return false
            for (i in 2 until corner.size step 2) if (x > corner[i]) {
                val t = (x - corner[i]) / (corner[i-2] - corner[i])
                return y <= corner[i+1] + t * (corner[i-1] - corner[i+1])
            }
            return true
        }
    }
}
