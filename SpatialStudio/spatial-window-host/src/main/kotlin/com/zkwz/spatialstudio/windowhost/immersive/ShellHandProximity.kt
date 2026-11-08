package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import kotlin.math.abs

/** Full Stage visual proximity only. No pinch recognition, input dispatch, history or pose logging. */
internal class ShellHandProximity : AutoCloseable {
    private class Samples {
        @Volatile var data: HandTrackingData?=null
        @Volatile var receivedAt=0L
        val listener=DataProvider.DataListener<HandTrackingData> {data=it;receivedAt=java.lang.System.nanoTime()}
    }
    private val provider=HandTrackingProvider()
    private var samples: Samples?=null
    fun start() {
        if(samples!=null)return
        val current=Samples()
        provider.addListener(current.listener);samples=current
        try {provider.start()}
        catch(error: SecurityException) {
            provider.removeListener(current.listener);samples=null
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "shell_hand_proximity",result="permission_denied")
        }
    }
    fun stop() {
        val current=samples?:return
        samples=null
        provider.removeListener(current.listener);provider.stop()
    }
    fun nearest(root: Entity,width: Float,height: Float,now: Long): Vector3? {
        val current=samples?:return null
        if(provider.state!=DataProvider.State.STARTED || provider.supportState!=DataProvider.SupportState.SUPPORTED ||
            current.receivedAt==0L || now-current.receivedAt>150_000_000L)return null
        val data=current.data?:return null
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
                val squared=ShellFrameLayout.proximityDistanceSquared(width,height,p.x,p.y,p.z)
                if(squared<distance) {distance=squared;best=p}
            }
        }
        return best
    }
    fun status(): Map<String,String> {
        val current=samples
        return mapOf("state" to provider.state.name,"support" to provider.supportState.name,"active" to (current!=null).toString(),
            "fresh" to (current!=null && current.receivedAt!=0L && java.lang.System.nanoTime()-current.receivedAt<=150_000_000L).toString())
    }
    override fun close()=stop()
}
