package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

internal fun handJointPoint(pose: HandPose?, index: HandJoint.Index): HandMotionPoint? {
    val p = pose?.handJoints?.firstOrNull { it.index == index }?.position ?: return null
    return if (p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) HandMotionPoint(p.x, p.y, p.z) else null
}

/** Palm plane in global tracking coordinates (+Y up), independent of quaternion-local axes. */
internal data class HandPalmOrientation(
    val wrist: HandMotionPoint?, val indexBase: HandMotionPoint?, val littleBase: HandMotionPoint?,
    val normal: HandMotionPoint?, val tiltDegrees: Float?,
) {
    // Called only for the user's explicitly armed right-hand trace, never an ordinary logger.
    fun traceFields(): Map<String, Any?> = mapOf(
        "wrist" to wrist?.coordinates(), "index_base" to indexBase?.coordinates(),
        "little_base" to littleBase?.coordinates(), "palm_normal" to normal?.coordinates(),
        "palm_tilt_degrees" to tiltDegrees, "orientation_valid" to (tiltDegrees != null))

    companion object {
        fun from(pose: HandPose?): HandPalmOrientation = fromPoints(
            handJointPoint(pose, HandJoint.Index.WRIST), handJointPoint(pose, HandJoint.Index.INDEX_PROXIMAL),
            handJointPoint(pose, HandJoint.Index.LITTLE_PROXIMAL))

        fun fromPoints(wrist: HandMotionPoint?, indexBase: HandMotionPoint?, littleBase: HandMotionPoint?): HandPalmOrientation {
            var normal: HandMotionPoint? = null
            if (wrist != null && indexBase != null && littleBase != null) {
                val ax = indexBase.x - wrist.x; val ay = indexBase.y - wrist.y; val az = indexBase.z - wrist.z
                val bx = littleBase.x - wrist.x; val by = littleBase.y - wrist.y; val bz = littleBase.z - wrist.z
                val nx = ay * bz - az * by; val ny = az * bx - ax * bz; val nz = ax * by - ay * bx
                val length = sqrt(nx * nx + ny * ny + nz * nz)
                if (length.isFinite() && length > 1e-6f) normal = HandMotionPoint(nx / length, ny / length, nz / length)
            }
            val tilt = normal?.let { Math.toDegrees(acos(abs(it.y).coerceIn(0f, 1f)).toDouble()).toFloat() }
            return HandPalmOrientation(wrist, indexBase, littleBase, normal, tilt)
        }
    }
}

private fun HandMotionPoint.coordinates() = listOf(x, y, z)
