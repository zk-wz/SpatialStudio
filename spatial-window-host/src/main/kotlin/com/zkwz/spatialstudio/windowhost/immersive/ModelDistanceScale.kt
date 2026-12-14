package com.zkwz.spatialstudio.windowhost

import kotlin.math.pow

/** Attachments keep their own nominal dimensions, but inherit the same presented body ratio. */
internal fun ShellPose.accessoryScale(defaultScale: Float): Float = scale / defaultScale

/** Shared motion infrastructure, with a gentler physical-object profile than readable windows. */
internal enum class ModelDistanceProfile { WINDOW, OBJECT }

internal val PlacementModel.distanceProfile get() =
    if (this is PlacementModel.Widget || this is PlacementModel.Prop) ModelDistanceProfile.OBJECT else ModelDistanceProfile.WINDOW

/** WorldSpace's window ADSR curve, normalized at the existing window's reference distance. */
internal class ModelDistanceScale(reference: Float?=null, base: Float=1f,
    val profile: ModelDistanceProfile = ModelDistanceProfile.WINDOW) {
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
        val ratio = normalizedFactor(distance, reference)
        return baseScale * if (profile == ModelDistanceProfile.OBJECT) ratio.pow(.35f) else ratio
    }
    companion object {
        /** Shared by free windows and the central managed frame; no second ADSR approximation. */
        fun normalizedFactor(distance: Float, reference: Float): Float = curve(distance) / curve(reference)
        private fun curve(distance: Float)=.8f*distance.coerceIn(.5f,ModelWindowLimits.MAX_DISTANCE_M)+.1f
    }
}
