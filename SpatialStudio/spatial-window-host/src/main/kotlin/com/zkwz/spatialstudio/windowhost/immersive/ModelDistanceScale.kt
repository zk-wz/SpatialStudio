package com.zkwz.spatialstudio.windowhost

/** WorldSpace's window ADSR curve, normalized at the existing window's reference distance. */
internal class ModelDistanceScale(reference: Float?=null) {
    var referenceDistance: Float?=reference?.takeIf {it.isFinite() && it>0f};private set
    fun capture(distance: Float) {if(referenceDistance==null && distance.isFinite() && distance>.0001f)referenceDistance=distance}
    fun reset(distance: Float) {referenceDistance=null;capture(distance)}
    fun factor(distance: Float): Float {
        val reference=referenceDistance?:return 1f
        if(!distance.isFinite() || distance<=0f)return 1f
        // Native absolute scale is (.8 * max(d,.5) + .1) / coefficient.
        // The same coefficient cancels in this ratio; preserve initial size and user resizing.
        return curve(distance)/curve(reference)
    }
    private fun curve(distance: Float)=.8f*distance.coerceIn(.5f,ModelWindowLimits.MAX_DISTANCE_M)+.1f
}
