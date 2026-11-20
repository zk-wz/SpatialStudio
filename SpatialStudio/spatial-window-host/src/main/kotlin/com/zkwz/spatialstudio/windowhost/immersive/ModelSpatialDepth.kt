package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.ln1p
import kotlin.math.sqrt

/** Replaces Stage trajectory depth with the firmware's spherical push/pull profile. */
internal class ModelSpatialDepth(grab: Vector3,initial: Sample,
    private val maximumDistance: Float=ModelWindowLimits.MAX_DISTANCE_M) {
    data class Sample(val hand: Vector3,val pivot: Vector3)
    private var filteredHand=initial.hand
    private var filteredDelta=Vector3.ZERO
    private var previousHandRadius=length(initial.hand-initial.pivot)
    private var radius=length(grab-initial.pivot)
    private var pivot=initial.pivot
    private var interrupted=false

    /** Keep SDK angular targeting; discard its already-amplified depth instead of amplifying it twice. */
    fun map(runtimePoint: Vector3,sample: Sample?,frameSeconds: Float): Vector3 {
        if(sample==null || !finite(sample.hand) || !finite(sample.pivot) || frameSeconds<=0f || !frameSeconds.isFinite()) {
            interrupted=true
        }else {
            if(interrupted) {
                // Reacquisition starts a new physical baseline, never integrates the tracking gap.
                filteredHand=sample.hand;filteredDelta=Vector3.ZERO
                previousHandRadius=length(sample.hand-sample.pivot)
                interrupted=false
            }else {
                val h=20f*frameSeconds
                filteredDelta+=(sample.hand-filteredHand-filteredDelta)*alpha(.5f,h)
                filteredHand+=(sample.hand-filteredHand)*alpha(.01f+3f*length(filteredDelta),h)
                val handRadius=length(filteredHand-sample.pivot)
                val delta=handRadius-previousHandRadius
                radius=(radius+delta*distanceGain(radius)*speedGain(abs(delta)/frameSeconds))
                    .coerceIn(minOf(handRadius,maximumDistance),maximumDistance)
                previousHandRadius=handRadius
            }
            pivot=sample.pivot
        }
        val ray=runtimePoint-pivot
        val distance=length(ray)
        return if(distance>.00001f && distance.isFinite())pivot+ray*(radius/distance)else runtimePoint
    }

    companion object {
        private const val DISTANCE_GAIN_PER_METER=4f

        fun distanceGain(radius: Float)=maxOf(1f,1f+DISTANCE_GAIN_PER_METER*radius)

        /** Integrate the same radial gain over a discrete stroke, so reversing the same count reverses the travel. */
        fun distanceAfterSteps(radius: Float,referenceDistance: Float,referenceStep: Float,steps: Float): Float {
            val gainPerStep=ln1p(DISTANCE_GAIN_PER_METER*referenceStep/distanceGain(referenceDistance))
            return radius+distanceGain(radius)*expm1(gainPerStep*steps)/DISTANCE_GAIN_PER_METER
        }
        fun speedGain(speed: Float)=1f+1f/(1f+exp(-2f*exp(2f*maxOf(0f,speed)/1.7f)))
        private fun alpha(cutoff: Float,h: Float)=(1f-exp(-4.355172157287598f*cutoff*h)).coerceIn(0f,1f)
        private fun finite(v: Vector3)=v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
        private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    }
}
