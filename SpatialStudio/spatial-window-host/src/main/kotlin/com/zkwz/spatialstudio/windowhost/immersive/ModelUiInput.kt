@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.MotionEventAdapter
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PositionCalculator
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.getRuntimeDragData
import com.pico.spatial.ui.input.pointer.position3d
import com.pico.spatial.ui.input.pointer.PointerInputChangeExtra
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Transport from the ACTUAL Stage hit entity to its own UI; no priority picking or B-to-A retargeting. */
internal class ModelUiInput(private val scene: ImmersiveScene): AutoCloseable {
    private data class PointerOwner(val device: Int,val pointer: Int)
    private data class Capture(val device: Int,val source: Int,val target: ModelHostRaster)
    private data class WindowSample(val owner: PointerOwner,val source: Int,val time: Long,val action: Int)
    private data class PointerSample(val owner: PointerOwner,val point: Vector3)
    private var capture: Capture?=null
    val hasCapture get()=capture!=null || touchpadCapture!=null
    fun capturesChrome(id: WindowId)=capture?.target?.let {it.owner==id && ImmersiveScene.isChromeKey(it.key,id)}==true
    private var hovering: ModelHostRaster?=null
    private var hoverOwner: PointerOwner?=null
    private var windowSample: WindowSample?=null
    private data class TouchpadCapture(val owner: PointerOwner,val downTime: Long,val raster: ModelHostRaster?,val guest: ModelWindow?,val point: Offset)
    private var touchpadCapture: TouchpadCapture?=null
    private var pointerSample: PointerSample?=null
    private var gazing: ModelHostRaster?=null
    private var last: MotionEvent?=null
    private var lastPixels: List<Offset> = emptyList()
    private var dispatching=false
    private var preservedHover=false
    private val hoverAdapter=MotionEventAdapter()
    var handlesPointerFrame=false;private set
    var ignoresSourceSample=false;private set
    private fun owner(event: MotionEvent)=PointerOwner(event.deviceId,event.getPointerId(0))
    private fun passive(event: MotionEvent)=event.buttonState==0 && event.actionMasked in listOf(
        MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_SCROLL)
    fun dispatchSource(event: PointerEvent): Boolean {
        if(dispatching)return false
        ignoresSourceSample=false
        val native=event.motionEvent
        val pointer=event.isWorkspacePointerInput()
        val isPassive=native!=null && native.pointerCount>0 && capture==null && pointer && passive(native)
        // A window-owned packet may also produce a local Compose path Exit. It is not
        // a second physical move/exit and must not erase the accepted window sample.
        val accepted=windowSample
        if(pointer && native!=null && native.pointerCount>0 && accepted!=null && owner(native)==accepted.owner && native.source==accepted.source &&
            (native.eventTime<accepted.time || native.eventTime==accepted.time && native.actionMasked==accepted.action)) {
            ignoresSourceSample=true;handlesPointerFrame=true;return true
        }
        if(isPassive && native!!.actionMasked==MotionEvent.ACTION_HOVER_EXIT && hoverOwner!=null && owner(native)!=hoverOwner) {
            ignoresSourceSample=true;handlesPointerFrame=true;return true
        }
        if(capture==null && !scene.modelDragActive && !scene.guestPointerCaptured)
            event.workspaceInputSource()?.let(::selectInputSource)
        handlesPointerFrame=dispatch(event,passive=isPassive)
        if(preservedHover)ignoresSourceSample=true
        return handlesPointerFrame
    }
    fun selectInputSource(value: WorkspaceInputSource) {
        val source=scene.inputSourceFor(value)
        if(scene.host.workspace.inputSource==source)return
        scene.host.workspace.recordInputSource(source)
        if(source==WorkspaceInputSource.POINTER) {gazing?.gazePosition=null;gazing=null}
        else {pointerSample=null;leave()}
        scene.syncEyeTracking()
    }
    /** Mouse hover must reach its own raster before Compose's spatial layer hit-path filter.
     * The disabled AttachmentPanel proxy cannot supply that path for the replacement Stage entity.
     * Use the pinned SDK adapter for metadata only; never synthesize or choose a different hit UUID.
     */
    fun dispatchWindowPointer(native: MotionEvent): Boolean {
        // Held model/Guest gestures own their wheel stream through the original Stage path.
        if(!scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured)return false
        if(native.pointerCount==0)return false
        val touchpad=native.hasTouchpadScroll() || touchpadCapture?.let {it.owner==owner(native) && it.downTime==native.downTime}==true
        if(dispatching || native.pointerCount==0 || native.buttonState!=0 || capture!=null || !touchpad &&
            native.actionMasked !in listOf(MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_SCROLL))return false
        val windowOffset=Offset(native.rawX-native.x,native.rawY-native.y)
        val calculator=object: PositionCalculator {
            override fun screenToLocal(positionOnScreen: Offset)=positionOnScreen-windowOffset
            override fun localToScreen(localPosition: Offset)=localPosition+windowOffset
        }
        val input=hoverAdapter.convertToPointerInputEvent(native,calculator)?:return false
        // A metadata envelope, not a second gesture processor. The SDK producer class is
        // JVM package-private; suppressing Kotlin visibility cannot make it runtime-accessible.
        val changes=input.pointers.map {pointer ->
            PointerInputChange(id=pointer.id,uptimeMillis=pointer.uptime,position=pointer.position,pressed=false,
                previousUptimeMillis=pointer.uptime,previousPosition=pointer.position,previousPressed=false,
                isInitiallyConsumed=false,type=pointer.type,scrollDelta=pointer.scrollDelta).also {change ->
                pointer.extra?.let {extra ->
                    change.extra=PointerInputChangeExtra(extra.position3d,extra.position3d,extra.layerInputId,
                        extra.platformPointerIndex,extra.hoverIds,extra.interactionKind)
                }
            }
        }
        // Native gaze and hand hover stay system-owned; only explicit pointer/mouse input is adapted.
        val event=PointerEvent(changes).copy(changes,native)
        if(!event.isWorkspacePointerInput())return false
        if(!scene.modelDragActive && !scene.guestPointerCaptured)selectInputSource(WorkspaceInputSource.POINTER)
        // copy attaches the original MotionEvent using the SDK's public JVM entry point.
        val handled=dispatch(event,ViewCoordinateSpace.Global,passive=true)
        if(!preservedHover)scene.raw(event,contentEvents=false,coordinates=ViewCoordinateSpace.Global)
        if(handled)windowSample=WindowSample(owner(native),native.source,native.eventTime,native.actionMasked)
        return handled
    }
    private fun dispatch(event: PointerEvent,coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Local,passive: Boolean=false): Boolean {
        preservedHover=false
        if(!scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured)return false
        val native=event.motionEvent?:return false
        if(event.changes.isEmpty() || native.pointerCount==0)return false
        val pointerInput=event.isWorkspacePointerInput()
        val held=capture
        if(held!=null && (held.device!=native.deviceId || held.source!=native.source))return false
        val down=native.actionMasked==MotionEvent.ACTION_DOWN || native.actionMasked==MotionEvent.ACTION_BUTTON_PRESS
        // Idle hand/head/controller traffic does not own, or terminate, a mouse hover.
        if(!pointerInput && held==null && !down)return false
        val pointerOwner=owner(native)
        if(native.actionMasked==MotionEvent.ACTION_HOVER_EXIT && hoverOwner!=null && hoverOwner!=pointerOwner)return false
        val content=scene.content?:return false
        val eye=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}?:return false
        fun point(p: com.pico.spatial.ui.geometry.Offset3D)=content.convertPosition(Vector3(p.x,p.y,p.z),coordinates,scene.owner)
        val nativeTarget=event.getRuntimeDragData(event.changes.first().id)?.targetEntityId?.let(scene::rasterByNativeHit)
        val touchpad=native.hasTouchpadScroll() || touchpadCapture?.let {it.owner==pointerOwner && it.downTime==native.downTime}==true
        val scrolling=native.actionMasked==MotionEvent.ACTION_SCROLL || touchpad
        // Wheel packets need not carry a new spatial hit. Recast the last confirmed
        // pointer position against CURRENT geometry, never choose by window priority.
        val samplePoint=if(scrolling && (nativeTarget==null || touchpad))pointerSample?.takeIf {it.owner==pointerOwner}?.point
            ?:point(event.changes.first().position3d()) else point(event.changes.first().position3d())
        if(touchpad && pointerInput && dispatchTouchpad(native,eye,samplePoint,nativeTarget))return true
        val delta=samplePoint-eye
        val lengthSquared=delta.x*delta.x+delta.y*delta.y+delta.z*delta.z
        // Missing/invalid spatial data is not an observed departure from the Stage leaf.
        if(passive && (!lengthSquared.isFinite() || lengthSquared<1e-10f)) {
            preservedHover=true;return hovering!=null
        }
        if(pointerInput && !scrolling && native.actionMasked!=MotionEvent.ACTION_HOVER_EXIT)
            pointerSample=PointerSample(pointerOwner,samplePoint)
        val exiting=passive && held==null && native.actionMasked==MotionEvent.ACTION_HOVER_EXIT
        val rayHit=if(passive && (nativeTarget==null || exiting))
            scene.entityOnRay(eye,samplePoint)else null
        if(exiting) {
            // The disabled SDK proxy/local hit path can exit while the actual Stage leaf
            // is still under the pointer. Only geometry can confirm that departure;
            // never enter a new target in response to an Exit, or invent an idle Move.
            val current=hovering
            if(current!=null && current.visible && current.inputView?.isAttachedToWindow==true &&
                (current.owner==null || scene.hostInputEnabled(current.key,current.owner)) &&
                rayHit?.let {scene.rasterByNativeHit(it.getUUID())}===current) {
                current.hit(eye,samplePoint)?.let {
                    current.hoverPosition=it;preservedHover=true;return true
                }
            }
            val leaving=hovering!=null
            pointerSample=null
            leave()
            return leaving
        }
        val picked=held?.target?:nativeTarget?:rayHit?.let {scene.rasterByNativeHit(it.getUUID())}
        if(picked==null) {
            leave()
            val scroll=if(scrolling)event.changes.first().scrollDelta else Offset.Zero
            return passive && rayHit!=null && scene.passivePointer(rayHit,eye,samplePoint,native.eventTime,scroll.x,scroll.y)
        }
        val terminal=native.actionMasked==MotionEvent.ACTION_UP || native.actionMasked==MotionEvent.ACTION_CANCEL ||
            native.actionMasked==MotionEvent.ACTION_BUTTON_RELEASE && native.buttonState==0
        val owner=picked.owner
        if(owner!=null && !scene.hostInputEnabled(picked.key,owner)) {
            leave()
            if(down)scene.panels.dismissOutside(owner,null)
            if(terminal)cancel()
            return true
        }
        if(!picked.visible || picked.inputView?.isAttachedToWindow!=true) {cancel();return true}
        fun pixel(p: com.pico.spatial.ui.geometry.Offset3D): Offset? {
            return picked.hit(eye,if(scrolling)samplePoint else point(p),false)
        }
        val current=event.changes.map {pixel(it.position3d())?:run {
            if(passive) {preservedHover=true;return hovering!=null}
            cancel();return true
        }}
        if(down && capture==null) {
            capture=Capture(native.deviceId,native.source,picked);owner?.let(scene::activate)
            if(capture?.target!==picked)return true // Activation may synchronously retire/cancel this endpoint.
        }
        if(capture==null && hovering!==picked) {
            leave()
            if(passive || native.actionMasked==MotionEvent.ACTION_HOVER_MOVE || native.actionMasked==MotionEvent.ACTION_HOVER_ENTER) {
                hovering=picked;hoverOwner=pointerOwner
                send(picked,native,current,emptyList(),MotionEvent.ACTION_HOVER_ENTER)
                if(hovering!==picked)return true // Do not resurrect a synchronously cancelled/retired hover.
            }
        }
        val mouse=passive || pointerInput
        if(mouse && native.actionMasked!=MotionEvent.ACTION_HOVER_EXIT) {
            if(hovering!==picked)leave()
            hovering=picked;hoverOwner=pointerOwner;picked.hoverPosition=current.firstOrNull()
        } else if(!mouse || native.actionMasked==MotionEvent.ACTION_HOVER_EXIT)leave()
        val history=if(native.actionMasked==MotionEvent.ACTION_MOVE || native.actionMasked==MotionEvent.ACTION_HOVER_MOVE)
            (0 until native.historySize).mapNotNull {i ->
                val time=native.getHistoricalEventTime(i)
                val points=event.changes.map {c ->c.historical.firstOrNull {it.uptimeMillis==time}?.let {pixel(it.position3d)}}
                if(points.all {it!=null})time to points.filterNotNull()else null
            }else emptyList()
        // A wheel packet during a press must not replace the held button's cancellation sample.
        if(!scrolling || held==null) {last?.recycle();last=MotionEvent.obtain(native);lastPixels=current}
        // End capture before invoking onClick: it may synchronously hide/retire this UI.
        if(terminal)capture=null
        send(picked,native,current,history,if(passive && native.actionMasked==MotionEvent.ACTION_MOVE)MotionEvent.ACTION_HOVER_MOVE else native.action)
        return true
    }
    private fun send(target: ModelHostRaster,event: MotionEvent,points: List<Offset>,history: List<Pair<Long,List<Offset>>>,action: Int=event.action) {
        val view=target.inputView?:return
        if(points.size!=event.pointerCount)return
        val location=IntArray(2);view.getLocationOnScreen(location)
        val mouseAction=(action and MotionEvent.ACTION_MASK) in listOf(MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_SCROLL)
        val properties=Array(event.pointerCount){i ->MotionEvent.PointerProperties().also {
            event.getPointerProperties(i,it)
            if(mouseAction)it.toolType=MotionEvent.TOOL_TYPE_MOUSE
        }}
        fun coords(values: List<Offset>)=Array(event.pointerCount){i ->MotionEvent.PointerCoords().also {
            event.getPointerCoords(i,it);it.x=values[i].x+location[0];it.y=values[i].y+location[1]
        }}
        val mapped=MotionEvent.obtain(event.downTime,history.firstOrNull()?.first?:event.eventTime,action,event.pointerCount,
            properties,coords(history.firstOrNull()?.second?:points),event.metaState,event.buttonState,event.xPrecision,event.yPrecision,
            event.deviceId,event.edgeFlags,if(mouseAction)android.view.InputDevice.SOURCE_MOUSE else event.source,event.flags)
        history.drop(1).forEach {mapped.addBatch(it.first,coords(it.second),event.metaState)}
        if(history.isNotEmpty())mapped.addBatch(event.eventTime,coords(points),event.metaState)
        mapped.offsetLocation(-location[0].toFloat(),-location[1].toFloat())
        val previouslyDispatching=dispatching
        dispatching=true
        try {
            if((action and MotionEvent.ACTION_MASK) in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP,MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_CANCEL))view.dispatchTouchEvent(mapped)
            else view.dispatchGenericMotionEvent(mapped)
            if((action and MotionEvent.ACTION_MASK) in listOf(MotionEvent.ACTION_SCROLL,MotionEvent.ACTION_UP))target.requestFrame()
        }finally {dispatching=previouslyDispatching;mapped.recycle()}
    }
    private fun dispatchTouchpad(event: MotionEvent,eye: Vector3,point: Vector3,nativeTarget: ModelHostRaster?): Boolean {
        val identity=owner(event)
        var held=touchpadCapture
        if(held!=null && (held.owner!=identity || held.downTime!=event.downTime))return true
        if(held==null) {
            val hit=scene.entityOnRay(eye,point)
            val raster=nativeTarget?:hit?.let {scene.rasterByNativeHit(it.getUUID())}
            val guest=if(raster==null)hit?.let {scene.guestHit(it,eye,point)}else null
            val anchor=raster?.hit(eye,point)?:guest?.second
            if(anchor==null) {
                // A classified two-finger DOWN is never a click, even without a usable spatial hit.
                touchpadCapture=if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)null
                    else TouchpadCapture(identity,event.downTime,null,null,Offset.Zero)
                return true
            }
            held=TouchpadCapture(identity,event.downTime,raster,guest?.first,anchor)
            touchpadCapture=held
        }
        val terminal=event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL
        if(terminal)touchpadCapture=null
        val raster=held.raster
        val guest=held.guest
        if(raster!=null && (!raster.visible || raster.inputView?.isAttachedToWindow!=true ||
                raster.owner?.let {!scene.hostInputEnabled(raster.key,it)}==true) ||
            guest!=null && (!guest.contentInteractive || guest.minimized || scene.windows[guest.id]!==guest)) {
            touchpadCapture=null;return true
        }
        if(event.actionMasked==MotionEvent.ACTION_CANCEL)return true
        val size=raster?.inputSize?:guest?.geometry?.let {androidx.compose.ui.unit.IntSize(it.widthPx,it.heightPx)}?:return true
        // Distance axes describe window content pixels. Stage's whole-screen viewport is not this window.
        val pixelScale=if(guest!=null)1f else raster?.owner?.let {scene.windows[it]?.hostDensityScale}?:1f
        for(index in (0 until event.historySize).toList()+(-1)) {
            val delta=event.touchpadDelta(index,size.width,size.height,pixelScale,
                if(guest!=null)scene.touchpadScrollPercent else TouchpadScrollSpeed.DEFAULT)?:continue
            val time=if(index<0)event.eventTime else event.getHistoricalEventTime(index)
            if(guest!=null)scene.scrollGuest(guest,held.point,delta,time)
            else if(raster!=null) {
                val view=raster.inputView?:continue
                val config=android.view.ViewConfiguration.get(view.context)
                val h=config.scaledHorizontalScrollFactor
                val v=config.scaledVerticalScrollFactor
                if(h<=0f || v<=0f)continue
                val coords=MotionEvent.PointerCoords().apply {
                    setAxisValue(MotionEvent.AXIS_HSCROLL,delta.horizontal/h)
                    setAxisValue(MotionEvent.AXIS_VSCROLL,-delta.vertical/v)
                }
                val props=MotionEvent.PointerProperties().apply {id=event.getPointerId(0);toolType=MotionEvent.TOOL_TYPE_MOUSE}
                val wheel=MotionEvent.obtain(event.downTime,time,MotionEvent.ACTION_SCROLL,1,arrayOf(props),arrayOf(coords),
                    event.metaState,0,event.xPrecision,event.yPrecision,event.deviceId,event.edgeFlags,android.view.InputDevice.SOURCE_MOUSE,event.flags)
                try {send(raster,wheel,listOf(held.point),emptyList())}finally {wheel.recycle()}
            }
        }
        return true
    }
    private fun leave() {
        val target=hovering?:return
        val exit=last?.let(MotionEvent::obtain)
        val pixels=lastPixels
        hovering=null;hoverOwner=null
        target.hoverPosition=null
        try {exit?.let {send(target,it,pixels,emptyList(),MotionEvent.ACTION_HOVER_EXIT)}}
        finally {exit?.recycle()}
    }
    /** Visual gaze uses only the authorized provider and the same real scene colliders; no click injection. */
    fun gaze(origin: Vector3?,point: Vector3?) {
        val target=if(scene.gazeInteractionEnabled && scene.host.workspace.inputSource==WorkspaceInputSource.SPATIAL && scene.acceptsInput && !scene.modelDragActive && origin!=null && point!=null)
            scene.rasterOnRay(origin,point)?.takeIf {it.visible && (it.owner==null || scene.hostInputEnabled(it.key,it.owner))}else null
        if(gazing!==target)gazing?.gazePosition=null
        gazing=target
        target?.gazePosition=if(origin!=null && point!=null)target?.hit(origin,point)else null
    }
    fun cancel() {
        val held=capture
        val target=hovering
        val event=last
        val pixels=lastPixels
        // Retire all owned state BEFORE calling a View. Its focus/disposal callbacks
        // may re-enter cancel/retire; they must not redispatch or recycle this event.
        capture=null;hovering=null;hoverOwner=null;windowSample=null;pointerSample=null;touchpadCapture=null
        last=null;lastPixels=emptyList()
        target?.hoverPosition=null
        gazing?.gazePosition=null;gazing=null
        try {
            if(held!=null && event!=null)send(held.target,event,pixels,emptyList(),MotionEvent.ACTION_CANCEL)
            if(target!=null && event!=null)send(target,event,pixels,emptyList(),MotionEvent.ACTION_HOVER_EXIT)
        } finally {event?.recycle()}
    }
    fun release(id: WindowId) {
        if(touchpadCapture?.let {it.guest?.id==id || it.raster?.owner==id}==true)touchpadCapture=null
        if(gazing?.owner==id){gazing?.gazePosition=null;gazing=null}
        if(capture?.target?.owner==id || hovering?.owner==id)cancel()
    }
    fun retire(raster: ModelHostRaster) {
        if(touchpadCapture?.raster===raster)touchpadCapture=null
        if(gazing===raster){raster.gazePosition=null;gazing=null}
        if(capture?.target===raster || hovering===raster)cancel()
    }
    override fun close()=cancel()
}
