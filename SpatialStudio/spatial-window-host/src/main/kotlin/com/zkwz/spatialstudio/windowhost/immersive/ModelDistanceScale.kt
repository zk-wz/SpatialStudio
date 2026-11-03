package com.zkwz.spatialstudio.windowhost

import kotlin.math.sqrt

/** Replaceable application approximation: firmware mode/unit paths are known, its final distance curve is not. */
internal class ModelDistanceScale(reference: Float?=null) {
    var referenceDistance: Float?=reference?.takeIf {it.isFinite() && it>0f};private set
    fun capture(distance: Float) {if(referenceDistance==null && distance.isFinite() && distance>.0001f)referenceDistance=distance}
    fun reset(distance: Float) {referenceDistance=null;capture(distance)}
    fun factor(distance: Float): Float {
        val reference=referenceDistance?:return 1f
        if(!distance.isFinite() || distance<=0f)return 1f
        // Fixed generation reference: repeated grabs cannot multiply and accumulate the compensation.
        return sqrt(distance.coerceIn(ModelWindowLimits.MIN_DISTANCE_M,ModelWindowLimits.MAX_DISTANCE_M)/reference)
    }
}
