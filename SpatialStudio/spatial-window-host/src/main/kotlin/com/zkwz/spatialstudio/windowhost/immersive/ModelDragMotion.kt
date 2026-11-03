package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.exp
import kotlin.math.sqrt

/** Preserve the established moving response; stopping continues monotonically through the remaining display lag, with no restoring spring. */
internal class ModelDragMotion(var position: Vector3,var rotation: Quat,private var time: Long) {
    var targetPosition=position
        private set
    var targetRotation=rotation
    private var velocity=Vector3.ZERO
    var settled=false; private set
    fun move(delta: Vector3,now: Long) {
        if(delta.x==0f && delta.y==0f && delta.z==0f)return
        targetPosition+=delta;settled=false
    }
    fun release() { /* Preserve the remaining lag; release does not inject a new velocity or target. */ }
    fun projectToSphere(viewer: Vector3,radius: Float) {
        fun project(point: Vector3): Vector3 {
            val offset=point-viewer;val distance=sqrt(lengthSquared(offset))
            return if(distance>.00001f)viewer+offset*(radius/distance) else viewer+Vector3(0f,0f,-radius)
        }
        targetPosition=project(targetPosition);position=project(position)
        val normal=(position-viewer)/radius
        velocity-=normal*(velocity.x*normal.x+velocity.y*normal.y+velocity.z*normal.z)
    }
    fun constrain(viewer: Vector3,maximum: Float) {
        fun clamp(point: Vector3): Vector3 {
            val delta=point-viewer;val distance=sqrt(lengthSquared(delta))
            return if(distance>maximum)viewer+delta*(maximum/distance) else point
        }
        targetPosition=clamp(targetPosition)
        val next=clamp(position)
        if(next!=position) {
            position=next
            val direction=(position-viewer)/maximum
            val outward=velocity.x*direction.x+velocity.y*direction.y+velocity.z*direction.z
            if(outward>0)velocity-=direction*outward
        }
    }
    fun tick(now: Long) {
        val dt=((now-time).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        time=now
        // Project tuning, not a recovered firmware constant (see full-stage-native-motion.md).
        val amount=1f-exp(-dt/RESPONSE_SECONDS)
        if(dt<=0f || settled)return
        val previous=position
        position+=(targetPosition-position)*amount
        velocity=(position-previous)/dt
        val error=position-targetPosition
        if(lengthSquared(error)<.00000001f && lengthSquared(velocity)<.000004f &&
            kotlin.math.abs(Quat.dot(rotation,targetRotation))>.999999f) {
            position=targetPosition;velocity=Vector3.ZERO;rotation=targetRotation;settled=true
        }
        rotation=Quat.slerp(rotation,targetRotation,amount)
    }
    private fun lengthSquared(v: Vector3)=v.x*v.x+v.y*v.y+v.z*v.z
    companion object {
        private const val RESPONSE_SECONDS=.055f
    }
}
