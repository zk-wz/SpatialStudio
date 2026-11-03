@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.getRuntimeDragData
import com.pico.spatial.ui.input.pointer.position3d
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Transport from the ACTUAL Stage hit entity to its own UI; no priority picking or B-to-A retargeting. */
internal class ModelUiInput(private val scene: ImmersiveScene): AutoCloseable {
    private data class Capture(val device: Int,val source: Int,val target: ModelHostRaster)
    private var capture: Capture?=null
    private var hovering: ModelHostRaster?=null
    private var last: MotionEvent?=null
    private var lastPixels: List<Offset> = emptyList()
    private var dispatching=false
    var handlesPointerFrame=false;private set
    fun dispatchSource(event: PointerEvent): Boolean {
        if(dispatching)return false
        handlesPointerFrame=dispatch(event)
        return handlesPointerFrame
    }
    private fun dispatch(event: PointerEvent): Boolean {
        if(!scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured)return false
        val native=event.motionEvent?:return false
        if(event.changes.isEmpty())return false
        val held=capture
        if(held!=null && (held.device!=native.deviceId || held.source!=native.source))return false
        val picked=if(held!=null)held.target else event.getRuntimeDragData(event.changes.first().id)?.targetEntityId?.let(scene::rasterByNativeHit)
        if(picked==null) {leave();return false}
        val terminal=native.actionMasked==MotionEvent.ACTION_UP || native.actionMasked==MotionEvent.ACTION_CANCEL ||
            native.actionMasked==MotionEvent.ACTION_BUTTON_RELEASE && native.buttonState==0
        val down=native.actionMasked==MotionEvent.ACTION_DOWN || native.actionMasked==MotionEvent.ACTION_BUTTON_PRESS
        val owner=picked.owner
        if(owner!=null && !scene.hostInputEnabled(picked.key,owner)) {
            leave()
            if(down)scene.panels.dismissOutside(owner,null)
            if(terminal)cancel()
            return true
        }
        if(!picked.visible || picked.inputView?.isAttachedToWindow!=true) {cancel();return true}
        val content=scene.content?:return true
        val eye=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}?:return true
        fun pixel(p: com.pico.spatial.ui.geometry.Offset3D): Offset? {
            val point=content.convertPosition(Vector3(p.x,p.y,p.z),ViewCoordinateSpace.Local,scene.owner)
            return picked.hit(eye,point,false)
        }
        val current=event.changes.map {pixel(it.position3d())?:run {cancel();return true}}
        if(down && capture==null) {capture=Capture(native.deviceId,native.source,picked);owner?.let(scene::activate)}
        if(capture==null && hovering!==picked) {
            leave()
            if(native.actionMasked==MotionEvent.ACTION_HOVER_MOVE || native.actionMasked==MotionEvent.ACTION_HOVER_ENTER) {
                send(picked,native,current,emptyList(),MotionEvent.ACTION_HOVER_ENTER);hovering=picked
            }
        }
        val mouse=event.changes.any {it.type==androidx.compose.ui.input.pointer.PointerType.Mouse}
        if(mouse && native.actionMasked!=MotionEvent.ACTION_HOVER_EXIT) {
            if(hovering!==picked)leave()
            hovering=picked;picked.hoverPosition=current.firstOrNull()
        } else if(!mouse || native.actionMasked==MotionEvent.ACTION_HOVER_EXIT)leave()
        val history=if(native.actionMasked==MotionEvent.ACTION_MOVE || native.actionMasked==MotionEvent.ACTION_HOVER_MOVE)
            (0 until native.historySize).mapNotNull {i ->
                val time=native.getHistoricalEventTime(i)
                val points=event.changes.map {c ->c.historical.firstOrNull {it.uptimeMillis==time}?.let {pixel(it.position3d)}}
                if(points.all {it!=null})time to points.filterNotNull()else null
            }else emptyList()
        last?.recycle();last=MotionEvent.obtain(native);lastPixels=current
        send(picked,native,current,history)
        if(terminal)capture=null
        return true
    }
    private fun send(target: ModelHostRaster,event: MotionEvent,points: List<Offset>,history: List<Pair<Long,List<Offset>>>,action: Int=event.action) {
        val view=target.inputView?:return
        if(points.size!=event.pointerCount)return
        val location=IntArray(2);view.getLocationOnScreen(location)
        val properties=Array(event.pointerCount){i ->MotionEvent.PointerProperties().also {event.getPointerProperties(i,it)}}
        fun coords(values: List<Offset>)=Array(event.pointerCount){i ->MotionEvent.PointerCoords().also {
            event.getPointerCoords(i,it);it.x=values[i].x+location[0];it.y=values[i].y+location[1]
        }}
        val mapped=MotionEvent.obtain(event.downTime,history.firstOrNull()?.first?:event.eventTime,action,event.pointerCount,
            properties,coords(history.firstOrNull()?.second?:points),event.metaState,event.buttonState,event.xPrecision,event.yPrecision,
            0,event.edgeFlags,event.source,event.flags)
        history.drop(1).forEach {mapped.addBatch(it.first,coords(it.second),event.metaState)}
        if(history.isNotEmpty())mapped.addBatch(event.eventTime,coords(points),event.metaState)
        mapped.offsetLocation(-location[0].toFloat(),-location[1].toFloat())
        dispatching=true
        try {
            if((action and MotionEvent.ACTION_MASK) in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP,MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_CANCEL))view.dispatchTouchEvent(mapped)
            else view.dispatchGenericMotionEvent(mapped)
        }finally {dispatching=false;mapped.recycle()}
    }
    private fun leave() {
        val target=hovering?:return
        target.hoverPosition=null
        last?.let {send(target,it,lastPixels,emptyList(),MotionEvent.ACTION_HOVER_EXIT)}
        hovering=null
    }
    fun cancel() {
        val held=capture
        if(held!=null)last?.let {send(held.target,it,lastPixels,emptyList(),MotionEvent.ACTION_CANCEL)}
        capture=null;leave();last?.recycle();last=null;lastPixels=emptyList()
    }
    fun release(id: WindowId) {if(capture?.target?.owner==id || hovering?.owner==id)cancel()}
    fun retire(raster: ModelHostRaster) {if(capture?.target===raster || hovering===raster)cancel()}
    override fun close()=cancel()
}
