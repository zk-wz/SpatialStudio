package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingData

/** Same SDK callback as the palm; geometry is an explicit fallback, never a fabricated SDK value. */
internal data class HandPinchObservation(val sdkPresent: Boolean, val sdkReady: Boolean,
    val evidence: HandPinchEvidence, val thumbTip: HandMotionPoint?, val indexTip: HandMotionPoint?,
    val distanceM: Float?, val palmWidthM: Float?) {
    fun traceFields(): Map<String, Any?> = mapOf("pinch_sdk_present" to sdkPresent, "pinch_ready" to sdkReady,
        "pinch_strength" to evidence.strength, "pinch_separation_ratio" to evidence.separationRatio,
        "finger_extension" to evidence.fingerExtension,
        "thumb_tip" to thumbTip?.let { listOf(it.x, it.y, it.z) },
        "index_tip" to indexTip?.let { listOf(it.x, it.y, it.z) },
        "pinch_tip_distance_m" to distanceM, "palm_width_m" to palmWidthM)

    companion object {
        fun from(data: HandTrackingData, hand: GestureHand = GestureHand.RIGHT): HandPinchObservation {
            val pose = if (hand == GestureHand.RIGHT) data.right else data.left
            val sdk = if (hand == GestureHand.RIGHT) data.rightPinch else data.leftPinch
            val strength = sdk?.takeIf { it.isReady }?.pinchValue?.takeIf { it.isFinite() }
            val thumb = handJointPoint(pose, HandJoint.Index.THUMB_TIP)
            val index = handJointPoint(pose, HandJoint.Index.INDEX_TIP)
            val distance = if (thumb != null && index != null) thumb.distance(index) else null
            val base = handJointPoint(pose, HandJoint.Index.INDEX_PROXIMAL)
            val little = handJointPoint(pose, HandJoint.Index.LITTLE_PROXIMAL)
            val width = if (base != null && little != null) base.distance(little) else null
            val ratio = if (width != null && width > .0001f && distance != null) distance / width else null
            val extension = HandFingerShape.extension(listOf(
                HandJoint.Index.MIDDLE_PROXIMAL, HandJoint.Index.MIDDLE_INTERMEDIATE, HandJoint.Index.MIDDLE_DISTAL, HandJoint.Index.MIDDLE_TIP,
                HandJoint.Index.RING_PROXIMAL, HandJoint.Index.RING_INTERMEDIATE, HandJoint.Index.RING_DISTAL, HandJoint.Index.RING_TIP,
                HandJoint.Index.LITTLE_PROXIMAL, HandJoint.Index.LITTLE_INTERMEDIATE, HandJoint.Index.LITTLE_DISTAL, HandJoint.Index.LITTLE_TIP
            ).map { handJointPoint(pose, it) })
            return HandPinchObservation(sdk != null, sdk?.isReady == true, HandPinchEvidence(strength, ratio, extension), thumb, index, distance, width)
        }
    }
}
