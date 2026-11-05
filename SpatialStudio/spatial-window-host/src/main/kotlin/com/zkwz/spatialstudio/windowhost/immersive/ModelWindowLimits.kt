package com.zkwz.spatialstudio.windowhost

/** Shared by gestures, explicit depth adjustment, restored placement and distance compensation. */
internal object ModelWindowLimits {
    const val MIN_DISTANCE_M=.45f
    const val MAX_DISTANCE_M=15f
}

/** Dirty updates follow the presentation clock; the recovered native high-frequency tail is 30 frames. */
internal class ModelFeatherCadence {
    private var version=-1L
    private var remaining=0
    fun frame(current: Long): Boolean {
        if(current!=version) {version=current;remaining=30}
        if(remaining<=0)return false
        remaining--;return true
    }
}
