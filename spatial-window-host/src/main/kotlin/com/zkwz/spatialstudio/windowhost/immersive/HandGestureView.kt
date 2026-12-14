package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDPose

/** Actual head-local position is evidence, never a fixed field-of-view rejection in capture mode. */
internal object HandGestureView {
    fun relative(palm: HandMotionPoint?, head: HMDPose?): HandMotionPoint? =
        if (palm == null || head == null) null else head.rotation.conjugate()
            .rotateVector(Vector3(palm.x, palm.y, palm.z) - head.position).let { HandMotionPoint(it.x, it.y, it.z) }
}
