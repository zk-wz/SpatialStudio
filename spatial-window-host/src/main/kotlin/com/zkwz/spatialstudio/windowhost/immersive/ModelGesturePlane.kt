package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import kotlin.math.abs
import kotlin.math.exp

/** A resize gesture keeps its original plane even when the system ray hits a different window. */
internal class ModelGesturePlane(private val origin: Vector3,private val normal: Vector3,start: Vector3,viewer: Vector3) {
    var pointer=start; private set
    private var previous=project(start,viewer)?:start
    fun move(delta: Vector3,viewer: Vector3): Vector3 {
        pointer+=delta
        val next=project(pointer,viewer)?:return Vector3.ZERO
        return (next-previous).also {previous=next}
    }
    private fun project(point: Vector3,viewer: Vector3): Vector3? = intersect(origin,normal,point,viewer)
    companion object {
        fun intersect(origin: Vector3,normal: Vector3,point: Vector3,viewer: Vector3): Vector3? {
            val ray=point-viewer
            val denominator=dot(normal,ray)
            if(abs(denominator)<.00001f)return null
            val t=dot(normal,origin-viewer)/denominator
            if(!t.isFinite() || t<=0f)return null
            return (viewer+ray*t).takeIf {it.x.isFinite() && it.y.isFinite() && it.z.isFinite()}
        }
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
    }
}

/** The opposite 3-D vertex stays fixed. Unlike a planar content resize this changes all axes together. */
internal class ModelCornerResize(private val start: ShellPose, half: Vector3, sign: Vector3,
    hit: Vector3, mouseEye: Vector3?, private val scaleRange: ClosedFloatingPointRange<Float> = 0f..Float.POSITIVE_INFINITY,
    localCenter: Vector3 = Vector3.ZERO, localRotation: Quat = Quat()) {
    private val frameRotation = start.rotation.times(localRotation)
    private val offset = frameRotation.rotateVector(
        Vector3(sign.x * half.x, sign.y * half.y, sign.z * half.z) * (start.scale * MODEL_SELECTION_PADDING))
    private val fixedOffset = start.rotation.rotateVector(localCenter * start.scale) - offset
    private val plane = mouseEye?.let { ModelGesturePlane(hit, frameRotation.rotateVector(Vector3(0f, 0f, 1f)), hit, it) }
    private var travel = Vector3.ZERO

    fun move(delta: Vector3, eye: Vector3?): ShellPose {
        travel += if (plane != null && eye != null) plane.move(delta, eye) else delta
        val along = projectedSpanRatio(offset.x.toDouble(), offset.y.toDouble(), travel.x.toDouble(),
            travel.y.toDouble(), offset.z.toDouble(), travel.z.toDouble())
        // Model scale has no pixel bounds; retain positive, reversible sizing through the fixed vertex.
        val scale = (start.scale * exp(.5 * along).toFloat()).coerceIn(scaleRange)
        val ratio = scale / start.scale
        return start.copy(position = start.position + fixedOffset * (1f - ratio), scale = scale)
    }
}
