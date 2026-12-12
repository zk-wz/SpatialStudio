package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** An oriented visual bound in Stage metres. */
internal class ModelObjectBounds(pose: ShellPose, half: Vector3) {
    val center = pose.position
    private val right = pose.rotation.rotateVector(Vector3(half.x * pose.scale, 0f, 0f))
    private val up = pose.rotation.rotateVector(Vector3(0f, half.y * pose.scale, 0f))
    private val forward = pose.rotation.rotateVector(Vector3(0f, 0f, half.z * pose.scale))

    fun radiusAlong(axis: Vector3): Float =
        abs(Vector3.dot(axis, right)) + abs(Vector3.dot(axis, up)) + abs(Vector3.dot(axis, forward))
}

/** The view cone through an actual panel and its plane facing the observer. */
internal class ModelObjectPanel(center: Vector3, right: Vector3, up: Vector3, private val eye: Vector3) {
    private val toPanel = center - eye
    private val planeNormal = Vector3.cross(right, up).normalize().let {
        if (Vector3.dot(it, toPanel) > 0f) it * -1f else it
    }
    private val eyeDistance = -Vector3.dot(planeNormal, toPanel)
    private val corners = listOf(toPanel - right - up, toPanel + right - up,
        toPanel + right + up, toPanel - right + up)
    private val cone = corners.indices.map { index ->
        val normal = Vector3.cross(corners[index], corners[(index + 1) % corners.size])
        if (Vector3.dot(normal, toPanel) < 0f) normal * -1f else normal
    }

    /** Signed depths of both ends of the bounds, if their projection can overlap the panel. */
    fun overlap(bounds: ModelObjectBounds): ModelObjectPanelDepth? {
        val fromEye = bounds.center - eye
        val projectedCenter = Vector3.dot(planeNormal, fromEye)
        val radius = bounds.radiusAlong(planeNormal)
        if (projectedCenter >= radius) return null
        if (cone.any { Vector3.dot(it, fromEye) <= -bounds.radiusAlong(it) }) return null
        val centerDepth = eyeDistance + projectedCenter
        return ModelObjectPanelDepth(centerDepth - radius, centerDepth + radius)
    }
}

internal data class ModelObjectPanelDepth(val farthest: Float, val nearest: Float)

internal data class ModelObjectLayer(val depth: Float, val inFrontOf: Set<Any>, val behind: Set<Any>,
    val reachesInFrontOf: Set<Any> = inFrontOf)

/** The object must clear the plane before it can move in front, even on the return path. */
internal fun modelObjectClearsPanel(clearance: Float, wasInFront: Boolean): Boolean =
    clearance > if (wasInFront) .01f else .025f
