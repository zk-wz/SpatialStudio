package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Replaces Stage trajectory depth with the firmware's spherical push/pull profile. */
internal class ModelSpatialDepth(grab: Vector3,initial: Sample,
    private val maximumDistance: Float=ModelWindowLimits.MAX_DISTANCE_M,
    private val profile: ModelDistanceProfile=ModelDistanceProfile.WINDOW) {
    data class Sample(val hand: Vector3?, val pivot: Vector3)
    private var reach=initial.hand?.let { length(it-initial.pivot) } ?: 0f
    private var filteredDelta=0f
    private var radius=length(grab-initial.pivot)
    var pivot=initial.pivot
        private set
    private var tracking=initial.hand!=null
    // A ray can acquire an object nearer than the hand. Its first sample must not push it out to the palm.
    private var handLead=maxOf(0f,reach-radius)

    /** Keep SDK angular targeting; discard its already-amplified depth instead of amplifying it twice. */
    fun map(runtimePoint: Vector3,sample: Sample?,frameSeconds: Float): Vector3 {
        observe(sample,frameSeconds)
        val ray=runtimePoint-pivot
        val distance=length(ray)
        return if(distance>.00001f && distance.isFinite())pivot+ray*(radius/distance)else runtimePoint
    }

    fun observe(sample: Sample?,frameSeconds: Float) {
        val tracked=sample?.takeIf { finite(it.pivot) }
        val hand=tracked?.hand
        if(tracked!=null) pivot=tracked.pivot
        if(hand==null || !finite(hand) || frameSeconds<=0f || !frameSeconds.isFinite()) {
            tracking=false
        } else {
            val nextReach=length(hand-pivot)
            if(tracking) {
                // Filter physical extension, not a lagged world-space hand against a live head.
                val error=nextReach-reach
                val h=20f*frameSeconds
                filteredDelta+=(error-filteredDelta)*alpha(.5f,h)
                val delta=error*alpha(.01f+3f*abs(filteredDelta),h)
                reach+=delta
                val floor=(reach-handLead).coerceIn(0f,maximumDistance)
                radius=(radius+delta*radialGain(radius,abs(delta)/frameSeconds,profile)).coerceIn(floor,maximumDistance)
                handLead=minOf(handLead,maxOf(0f,reach-radius))
            } else {
                reach=nextReach;filteredDelta=0f;handLead=maxOf(0f,reach-radius)
                tracking=true
            }
        }
    }

    /** Support stops radial travel, not physical hand observation. Reverse motion starts here. */
    fun constrainTo(point: Vector3) {
        radius=length(point-pivot).coerceAtMost(maximumDistance)
        handLead=maxOf(0f,reach-radius)
    }

    companion object {
        private const val DISTANCE_GAIN_PER_METER=4f

        fun distanceGain(radius: Float)=maxOf(1f,1f+DISTANCE_GAIN_PER_METER*radius)

        fun radialGain(radius: Float, speed: Float, profile: ModelDistanceProfile): Float =
            if (profile == ModelDistanceProfile.OBJECT) 1.3f * (1f + 1.5f * radius)
            else distanceGain(radius) * speedGain(speed)

        fun speedGain(speed: Float)=1f+1f/(1f+exp(-2f*exp(2f*maxOf(0f,speed)/1.7f)))
        private fun alpha(cutoff: Float,h: Float)=(1f-exp(-4.355172157287598f*cutoff*h)).coerceIn(0f,1f)
        private fun finite(v: Vector3)=v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
        private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    }
}
