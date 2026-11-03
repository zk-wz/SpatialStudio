package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Firmware spherical push/pull defaults. Angular placement retains the initial grabbed offset. */
internal class ModelHandOrbit(center: Vector3,startHand: Vector3,viewer: Vector3,now: Long) {
    private val orbit=ModelMouseOrbit(center,startHand,viewer)
    private var previousRadius=length(startHand-viewer)
    private var previousTime=now
    val radius get()=orbit.radius
    fun move(hand: Vector3,viewer: Vector3,now: Long): Vector3 {
        val handRadius=length(hand-viewer)
        if(!handRadius.isFinite() || handRadius<.05f)return orbit.move(Vector3.ZERO,viewer)
        val delta=handRadius-previousRadius
        val dt=((now-previousTime)/1_000_000_000f).coerceAtLeast(.001f)
        val speed=abs(delta)/dt
        val next=(radius+delta*distanceGain(radius)*speedGain(speed)).coerceIn(maxOf(ModelWindowLimits.MIN_DISTANCE_M,handRadius.coerceAtMost(ModelWindowLimits.MAX_DISTANCE_M)),ModelWindowLimits.MAX_DISTANCE_M)
        orbit.depth(next-radius);orbit.point(hand)
        previousRadius=handRadius;previousTime=now
        return orbit.move(Vector3.ZERO,viewer)
    }
    companion object {
        fun distanceGain(radius: Float)=maxOf(1f,1f+4f*radius)
        fun speedGain(speed: Float)=1f+1f/(1f+exp(-2f*exp(2f*maxOf(0f,speed)/1.7f)))
        private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    }
}
