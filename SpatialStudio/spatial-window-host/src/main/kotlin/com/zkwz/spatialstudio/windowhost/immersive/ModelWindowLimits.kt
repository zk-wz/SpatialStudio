package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

/** Shared by gestures, explicit depth adjustment, restored placement and distance compensation. */
internal object ModelWindowLimits {
    const val MIN_DISTANCE_M=.45f
    const val MAX_DISTANCE_M=15f
}

/**
 * Eye drift that cannot move a 256x224 feather edge by a visible amount. The mask is blurred and
 * cross-faded over 720 ms, so sub-centimetre head jitter must not rebuild every contour.
 */
internal const val FEATHER_VIEWER_DRIFT_M=.006f

/** True when the eye moved enough that a cached contour silhouette may be stale. */
internal fun viewerDrifted(previous: Vector3?,next: Vector3?): Boolean {
    if(previous==null || next==null)return true
    val dx=next.x-previous.x;val dy=next.y-previous.y;val dz=next.z-previous.z
    return dx*dx+dy*dy+dz*dz>FEATHER_VIEWER_DRIFT_M*FEATHER_VIEWER_DRIFT_M
}

/**
 * Hit partitions only need to follow the eye at the physical click scale: the frame hit band is
 * 8 cm thick, so a 4 mm eye quantum can never change which control a ray hits.
 */
internal const val HIT_VIEWER_QUANTUM_M=.004f

/** Dirty mask evaluation follows real changes, at most one per interval. */
internal class ModelFeatherSchedule(private val intervalNs: Long = 66_000_000L) {
    private var last=-intervalNs
    fun due(now: Long): Boolean {
        if(now-last<intervalNs)return false
        last=now;return true
    }
}
