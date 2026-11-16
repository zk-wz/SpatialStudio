package com.zkwz.spatialstudio.windowhost

/** WorldSpace's window ADSR curve, normalized at the existing window's reference distance. */
internal class ModelDistanceScale(reference: Float?=null, base: Float=1f) {
    var baseScale: Float=base.takeIf {it.isFinite() && it>0f}?:1f;private set
    var referenceDistance: Float?=reference?.takeIf {it.isFinite() && it>0f};private set
    fun capture(distance: Float) {if(referenceDistance==null && distance.isFinite() && distance>.0001f)referenceDistance=distance}
    fun reset(distance: Float) {referenceDistance=null;baseScale=1f;capture(distance)}
    /** A layout's visual scale becomes the baseline for the next direct manipulation. */
    fun adopt(distance: Float, scale: Float) {
        if(!distance.isFinite() || distance<=0f || !scale.isFinite() || scale<=0f)return
        referenceDistance=distance;baseScale=scale
    }
    fun factor(distance: Float): Float {
        val reference=referenceDistance?:return baseScale
        if(!distance.isFinite() || distance<=0f)return baseScale
        // Native absolute scale is (.8 * max(d,.5) + .1) / coefficient.
        // The same coefficient cancels in this ratio; preserve initial size and user resizing.
        return baseScale*normalizedFactor(distance, reference)
    }
    companion object {
        /** Shared by free windows and the central managed frame; no second ADSR approximation. */
        fun normalizedFactor(distance: Float, reference: Float): Float = curve(distance) / curve(reference)
        private fun curve(distance: Float)=.8f*distance.coerceIn(.5f,ModelWindowLimits.MAX_DISTANCE_M)+.1f
    }
}
