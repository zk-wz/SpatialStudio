package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import kotlin.math.abs

/** Full Stage visual proximity only. No pinch recognition, input dispatch, history or pose logging. */
internal class ShellHandProximity(private val tracking: ShellHandTracking) {
    fun nearest(root: Entity,width: Float,height: Float,now: Long): Vector3? =
        nearest(root,now) { p -> ShellFrameLayout.proximityDistanceSquared(width,height,p.x,p.y,p.z) }

    fun nearest(root: Entity,bounds: ShellFrameRect,now: Long): Vector3? =
        nearest(root,now) { p -> bounds.distanceSquared(p.x,p.y,p.z) }

    private fun nearest(root: Entity,now: Long,distanceSquared: (Vector3) -> Float): Vector3? {
        val data=tracking.latest(now)?.data?:return null
        val scale=abs(root.components[TransformComponent::class.java]?.scaleVector?.x?:1f).coerceAtLeast(.001f)
        val radius=.095f/scale
        var best: Vector3?=null
        var distance=radius*radius
        // A fingertip and palm cover pointing/open hands without 52 native transforms or a per-frame collection.
        for(side in 0..1) {
            val hand=(if(side==0)data.left else data.right)?:continue
            val joints=hand.handJoints
            var index=0
            while(index<joints.size) {
                val joint=joints[index++]
                if(joint.index!=HandJoint.Index.PALM && joint.index!=HandJoint.Index.INDEX_TIP)continue
                val position=joint.position
                if(!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite())continue
                val p=root.convertPositionFrom(position,null)
                if(abs(p.z)>radius)continue
                val squared=distanceSquared(p)
                if(squared<distance) {distance=squared;best=p}
            }
        }
        return best
    }
    fun status(): Map<String,String> = tracking.status()
}
