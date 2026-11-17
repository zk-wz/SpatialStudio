package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDPose
import kotlin.math.abs
import kotlin.math.tan

/** A head-local comfort region, not an eye-gaze target or the display's physical FOV. */
internal object HandGestureView {
    const val HORIZONTAL_DEGREES = 35f
    const val VERTICAL_DEGREES = 35f
    const val STROKE_HORIZONTAL_DEGREES = 50f
    const val STROKE_VERTICAL_DEGREES = 50f
    const val RIGHT_HORIZONTAL_START_RIGHT_DEGREES = 45f
    const val RIGHT_HORIZONTAL_STROKE_LEFT_DEGREES = 65f
    const val RIGHT_HORIZONTAL_LOWER_DEGREES = 45f
    const val RIGHT_HORIZONTAL_STROKE_LOWER_DEGREES = 65f
    private val horizontal = tan(Math.toRadians(HORIZONTAL_DEGREES.toDouble())).toFloat()
    private val vertical = tan(Math.toRadians(VERTICAL_DEGREES.toDouble())).toFloat()
    private val strokeHorizontal = tan(Math.toRadians(STROKE_HORIZONTAL_DEGREES.toDouble())).toFloat()
    private val strokeVertical = tan(Math.toRadians(STROKE_VERTICAL_DEGREES.toDouble())).toFloat()
    private val horizontalRight = tan(Math.toRadians(RIGHT_HORIZONTAL_START_RIGHT_DEGREES.toDouble())).toFloat()
    private val horizontalStrokeLeft = tan(Math.toRadians(RIGHT_HORIZONTAL_STROKE_LEFT_DEGREES.toDouble())).toFloat()
    private val horizontalLower = tan(Math.toRadians(RIGHT_HORIZONTAL_LOWER_DEGREES.toDouble())).toFloat()
    private val horizontalStrokeLower = tan(Math.toRadians(RIGHT_HORIZONTAL_STROKE_LOWER_DEGREES.toDouble())).toFloat()

    fun relative(palm: HandMotionPoint?, head: HMDPose?): HandMotionPoint? =
        if (palm == null || head == null) null else head.rotation.conjugate()
            .rotateVector(Vector3(palm.x, palm.y, palm.z) - head.position).let { HandMotionPoint(it.x, it.y, it.z) }

    fun contains(local: HandMotionPoint?): Boolean = contains(local, horizontal, vertical)
    fun allowsStroke(local: HandMotionPoint?): Boolean = contains(local, strokeHorizontal, strokeVertical)
    fun containsHorizontal(local: HandMotionPoint?, hand: GestureHand): Boolean =
        contains(local, if (hand == GestureHand.RIGHT && local?.x?.let { it > 0f } == true) horizontalRight else horizontal, vertical, if (hand == GestureHand.RIGHT) horizontalLower else vertical)
    fun allowsHorizontalStroke(local: HandMotionPoint?, hand: GestureHand): Boolean =
        contains(local, if (hand == GestureHand.RIGHT && local?.x?.let { it < 0f } == true) horizontalStrokeLeft else strokeHorizontal, strokeVertical, if (hand == GestureHand.RIGHT) horizontalStrokeLower else strokeVertical)

    fun hasReference(local: HandMotionPoint?): Boolean = local != null &&
        local.x.isFinite() && local.y.isFinite() && local.z.isFinite() && local.z < 0f

    private fun contains(local: HandMotionPoint?, horizontal: Float, vertical: Float, lower: Float = vertical): Boolean = hasReference(local) &&
        local != null &&
        abs(local.x) <= -local.z * horizontal && local.y <= -local.z * vertical && local.y >= local.z * lower
}
