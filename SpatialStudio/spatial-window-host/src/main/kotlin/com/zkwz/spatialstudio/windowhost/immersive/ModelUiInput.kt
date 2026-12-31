@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.MotionEventAdapter
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PositionCalculator
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.input.pointer.position3d
import com.pico.spatial.ui.input.pointer.PointerInputChangeExtra
import com.zkwz.spatialstudio.runtime.api.WindowId


/** The first observed held contact is Down even if the SDK began observing it after its press edge. */
internal fun modelHostSpatialAction(pressed: Boolean,up: Boolean,held: Boolean): Int? = when {
    held && (up || !pressed) -> MotionEvent.ACTION_UP
    pressed && !up -> if(held)MotionEvent.ACTION_MOVE else MotionEvent.ACTION_DOWN
    else -> null
}

/** A Window packet may reappear as a different local hover action at the SAME event time. */
internal data class ModelWindowPointerSample(val device: Int,val pointer: Int,val source: Int,val time: Long) {
    fun supersedes(device: Int,pointer: Int,source: Int,time: Long)=
        this.device==device && this.pointer==pointer && this.source==source && time<=this.time
}

/** The screen point remains available when the Window packet loses its spatial target. */
internal data class NavigationCursorPosition(val screen: Offset, val aim: Offset) {
    fun sameRay(point: Offset?) = point != null && (point - aim).getDistanceSquared() <= .0001f

    fun sameBoundary(screen: Offset, point: Offset?, relativeMove: Boolean) =
        !relativeMove && (this.screen == screen || sameRay(point))
}

/** Actual hit identity, independent of the SDK proxy path that produced a hover Exit. */
internal data class ModelPointerHoverTarget(val entity: Long,val window: WindowId?,val chrome: Boolean,val control: Boolean,
    val support: ModelPointerSupport?=null,val resize: Boolean=false,val resizeOwner: Any?=window) {
    fun continues(previous: ModelPointerHoverTarget?)=previous!=null &&
        (entity==previous.entity && control || (chrome || support!=null) && window!=null && window==previous.window ||
            resize && resizeOwner!=null && resizeOwner==previous.resizeOwner)
}
/** Transport from the ACTUAL Stage hit entity to its own UI; no priority picking or B-to-A retargeting. */
internal class ModelUiInput(private val scene: ImmersiveScene): AutoCloseable {
    private data class PointerOwner(val device: Int,val pointer: Int)
    private class Capture(val device: Int,val source: Int,val target: ModelHostRaster,val spatial: Boolean,
        val pointer: Long,val downTime: Long,val contact: Long,var point: Offset=Offset.Zero,val focusOnly: Boolean=false,
        val navigationMiddle: Boolean=false,var middleAim: Vector3?=null) {
        var awaitingRegionUp = false
        var outsideRegionBar = false
    }
    private data class PointerSample(val owner: PointerOwner,val point: Vector3,val target: ModelPointerHoverTarget?,
        val windowPoint: Offset?=null)
    private data class NavigationPointerSample(val owner: PointerOwner, val position: NavigationCursorPosition,
        val globalPoint: Offset3D)
    private var navigationPointerSample: NavigationPointerSample?=null
    private var capture by mutableStateOf<Capture?>(null)
    fun captures(raster: ModelHostRaster)=capture?.target===raster
    fun capturesNavigation()=isNavigationKey(capture?.target?.key)
    private fun isNavigationKey(key: Any?)=key==ShellNavigationBar.KEY || key==ShellNavigationBar.SHORTCUTS_KEY || key==ShellNavigationBar.OPERATION_KEY || key==ShellNavigationBar.UTILITY_RAIL_KEY || key is NavigationCardKey
    val hasCapture get()=capture!=null || touchpadCapture!=null
    fun capturesChrome(id: WindowId)=capture?.target?.let {it.inputOwner==id && scene.isChromeKey(it.key,id)}==true
    /** A stationary pointer keeps its actual action leaf open without taking a press capture. */
    fun hoversChrome(id: WindowId)=hovering?.let {
        it.inputOwner==id && scene.isChromeKey(it.key,id) && it.visible && scene.rasterInputEnabled(it)
    }==true
    private var hovering: ModelHostRaster?=null
    private var hoverOwner: PointerOwner?=null
    private var windowSample: ModelWindowPointerSample?=null
    private var finishedNavigationMiddle: ModelWindowPointerSample?=null
    private data class TouchpadCapture(val owner: PointerOwner,val downTime: Long,val raster: ModelHostRaster?,val guest: ModelWindow?,
        val point: Offset,val window: WindowId?,val owns: Boolean=true,val leasePointer: Long=owner.pointer.toLong())
    private var touchpadCapture: TouchpadCapture?=null
    private var pointerSample: PointerSample?=null
    val titleGapOwner get()=pointerSample?.target?.takeIf {it.support==ModelPointerSupport.TITLE_GAP}?.window
    private var gazing: ModelHostRaster?=null
    private var last: MotionEvent?=null
    private var lastPixels: List<Offset> = emptyList()
    private var dispatching=false
    private var contactSequence=0L
    private fun nextContactId(): Long = ++contactSequence
    private var cancelledSpatialAt=Long.MIN_VALUE
    private var switchingSource=false
    private var preservedHover=false
    private var keyboardDepth: ModelSpatialDepth.Sample?=null
    private val hoverAdapter=MotionEventAdapter()
    var ignoresSourceSample=false;private set
    private fun owner(event: MotionEvent)=PointerOwner(event.deviceId,event.getPointerId(0))
    private fun passive(event: MotionEvent)=event.buttonState==0 && event.actionMasked in listOf(
        MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_SCROLL)
    fun dispatchSource(event: PointerEvent): Boolean {
        if(dispatching)return false
        ignoresSourceSample=false
        val native=event.motionEvent
        val pointer=event.isWorkspacePointerInput()
        native?.let(scene::observeTitleContactCancel)
        if (pointer && native != null && scene.modelPlacement.hasGrab && !scene.nativePlacementMousePress &&
            native.pointerCount > 0 && native.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) {
            event.changes.firstOrNull { it.type == PointerType.Mouse && it.pressed }?.let {
                scene.confirmPlacementMousePress(it.id.value, native)
            }
        }
        if(scene.titleWheel(event)) {
            ignoresSourceSample=true
            return true
        }
        val isPassive=native!=null && native.pointerCount>0 && capture==null && pointer && passive(native)
        // A window-owned packet may also produce a local Compose path Exit. It is not
        // a second physical move/exit and must not erase the accepted window sample.
        val accepted=windowSample
        if(pointer && native!=null && native.pointerCount>0 && accepted!=null &&
            native.actionMasked in listOf(MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,
                MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_MOVE) &&
            accepted.supersedes(native.deviceId,native.getPointerId(0),native.source,native.eventTime)) {
            ignoresSourceSample=true;return true
        }
        val currentOwner=pointerSample?.owner?:hoverOwner
        if(isPassive && native!!.actionMasked==MotionEvent.ACTION_HOVER_EXIT && currentOwner!=null && owner(native)!=currentOwner) {
            ignoresSourceSample=true;return true
        }
        val selection=event.changes.any {it.pressed && !it.previousPressed}
        // A new explicit hand/mouse selection can replace an abandoned operation; hover cannot.
        if(selection || capture==null && !scene.modelDragActive && !scene.modelPlacement.hasGrab && !scene.guestPointerCaptured)
            event.workspaceInputSource()?.let(::selectInputSource)
        if(pointer && native!=null) {
            fun point()=event.changes.firstOrNull()?.takeIf {it.extra!=null}?.position3d()
            scene.observeTitlePress(native,ViewCoordinateSpace.Local,::point)
            scene.observeGripMove(native,ViewCoordinateSpace.Local,::point)
        } else if(pointer)scene.observeTitleMove(event)
        if(native!=null && scene.ownsKeyboardTitlePacket(native)) {
            ignoresSourceSample=true
            return true
        }
        if(native?.actionMasked==MotionEvent.ACTION_CANCEL) {
            cancelledSpatialAt=native.eventTime;cancel()
        }
        // Spatial selection belongs to the public SDK detector, never the raw mouse bridge.
        val handled=pointer && dispatch(event,passive=isPassive)
        if(preservedHover)ignoresSourceSample=true
        return handled
    }
    /**
     * Records an explicit device change. Any operation still owned by the previous source is
     * ended first, so the caller must select before a new physical Down takes its capture;
     * selecting afterwards would release the capture the press just acquired. Passive hand/gaze
     * hover never selects a source (the source resolver returns null for it), so it cannot steal
     * the pointer.
     */
    fun selectInputSource(value: WorkspaceInputSource) {
        val source=scene.inputSourceFor(value)
        if(switchingSource || scene.host.workspace.inputSource==source)return
        switchingSource=true
        try {
            scene.releasePointerOperations()
            scene.host.workspace.recordInputSource(source)
            if(source==WorkspaceInputSource.POINTER) {gazing?.gazePosition=null;gazing=null}
            else {pointerSample=null;leave()}
            scene.syncEyeTracking()
        } finally {switchingSource=false}
    }
    private fun windowPointerInput(native: MotionEvent) = hoverAdapter.convertToPointerInputEvent(native,
        object: PositionCalculator {
            private val windowOffset=Offset(native.rawX-native.x,native.rawY-native.y)
            override fun screenToLocal(positionOnScreen: Offset)=positionOnScreen-windowOffset
            override fun localToScreen(localPosition: Offset)=localPosition+windowOffset
        })
    /** Mouse hover must reach its own raster before Compose's spatial layer hit-path filter.
     * The disabled AttachmentPanel proxy cannot supply that path for the replacement Stage entity.
     * Use the pinned SDK adapter for metadata only; never synthesize or choose a different hit UUID.
     */
    fun dispatchWindowPointer(native: MotionEvent): Boolean {
        val input by lazy(LazyThreadSafetyMode.NONE) { windowPointerInput(native) }
        // Only the screen coordinates are in ViewCoordinateSpace.Global. The adapter
        // also exposes View-local coordinates for the separate Compose input path.
        fun point() = input?.pointers?.firstOrNull()?.extra?.positionOnScreen3d
        scene.observeTitleContactCancel(native)
        if(dispatchNavigationMiddle(native) {
            point()?.let { scene.framePoint(it, ViewCoordinateSpace.Global) }
        })return true
        val mouse=native.pointerCount>0 && !HandInputPolicy.isHand(native) &&
            (native.isFromSource(InputDevice.SOURCE_MOUSE) || native.getToolType(0)==MotionEvent.TOOL_TYPE_MOUSE)
        scene.observeTitlePress(native,ViewCoordinateSpace.Global,::point)
        if(scene.titleWheel(native,position=::point))return true
        scene.observeGripMove(native,ViewCoordinateSpace.Global,::point)
        if(scene.ownsKeyboardTitlePacket(native))return true
        // Owned managed title and corner drags need the actual global pointer after leaving their
        // original hit path. Transport position only; SDK capture/Up/Cancel stay the owner.
        if(scene.mouseControl && (scene.shell.managedTitleDragActive || scene.shell.spanEditActive) && !dispatching && native.pointerCount>0 &&
            !HandInputPolicy.isHand(native) && native.actionMasked in listOf(MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP,MotionEvent.ACTION_BUTTON_RELEASE)) {
            point()?.let { scene.framePoint(it, ViewCoordinateSpace.Global) }
                ?.let { scene.managedWindowPointer(it, native.eventTime) }
            return false
        }
        val action = native.actionMasked
        if (mouse && !dispatching && capture != null && native.buttonState == 0 &&
            action != MotionEvent.ACTION_SCROLL && passive(native) && !native.hasTouchpadScroll()) {
            resumeRegionHover(native)
        }
        val button = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_BUTTON_PRESS ||
            action == MotionEvent.ACTION_BUTTON_RELEASE || action == MotionEvent.ACTION_UP
        val guestMotion = scene.guestPointerCaptured && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_CANCEL)
        val pressedMotion = (capture != null || native.buttonState != 0) &&
            (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_HOVER_EXIT)
        if (mouse && !dispatching && !scene.modelDragActive && !scene.modelPlacement.hasGrab &&
            (button || pressedMotion || guestMotion) && !native.hasTouchpadScroll() && touchpadCapture == null) {
            // Controllers can share SOURCE_MOUSE. Keep their spatial selection on the SDK path.
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_BUTTON_PRESS) {
                val kind = runCatching { HandInputPolicy.rawKind(native,0) }.getOrNull()
                if (kind?.startsWith("HANDLE_") == true || kind?.startsWith("GAZE_HANDLE_") == true) return false
            }
            val position by lazy(LazyThreadSafetyMode.NONE) {
                point()?.let { scene.framePoint(it, ViewCoordinateSpace.Global) }
            }
            // The Window sees the physical position even when the Stage no longer
            // delivers to the original View or the Guest receives the next press.
            if (button || pressedMotion) observeRegionButtonPosition(native) { position }
            if (!hasCapture && (button || guestMotion)) {
                val aim = if (action == MotionEvent.ACTION_CANCEL) null else position
                    ?: pointerSample?.takeIf { it.owner == owner(native) && it.windowPoint == Offset(native.rawX,native.rawY) }?.point
                if (scene.guestMouse(native,aim)) {
                    if (hoverOwner == owner(native) && hovering?.key == scene.region.barKey) clearPanelHover()
                    return true
                }
            }
        }
        // Other held model/Guest gestures keep their original Stage input path.
        if(!scene.acceptsContentInput || scene.modelDragActive || scene.modelPlacement.hasGrab || scene.guestPointerCaptured)return false
        if(HandInputPolicy.isHand(native))return false
        if(native.pointerCount==0)return false
        val touchpad=native.hasTouchpadScroll() || touchpadCapture?.let {it.owner==owner(native) && it.downTime==native.downTime}==true
        if(dispatching || native.pointerCount==0 || native.buttonState!=0 || capture!=null || !touchpad &&
            native.actionMasked !in listOf(MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_SCROLL))return false
        val currentOwner=pointerSample?.owner?:hoverOwner
        if(native.actionMasked==MotionEvent.ACTION_HOVER_EXIT && currentOwner!=null && currentOwner!=owner(native))return false
        val pointers=input?.pointers
        if(pointers.isNullOrEmpty())return false
        // A metadata envelope, not a second gesture processor. The SDK producer class is
        // JVM package-private; suppressing Kotlin visibility cannot make it runtime-accessible.
        val changes=pointers.map {pointer ->
            PointerInputChange(id=pointer.id,uptimeMillis=pointer.uptime,position=pointer.positionOnScreen,pressed=false,
                previousUptimeMillis=pointer.uptime,previousPosition=pointer.positionOnScreen,previousPressed=false,
                isInitiallyConsumed=false,type=pointer.type,scrollDelta=pointer.scrollDelta).also {change ->
                pointer.extra?.let {extra ->
                    change.extra=PointerInputChangeExtra(extra.positionOnScreen3d,extra.positionOnScreen3d,extra.layerInputId,
                        extra.platformPointerIndex,extra.hoverIds,extra.interactionKind)
                }
            }
        }
        // Native gaze and hand hover stay system-owned; only explicit pointer/mouse input is adapted.
        val event=PointerEvent(changes).copy(changes,native)
        if(!event.isWorkspacePointerInput())return false
        if(!scene.modelDragActive && !scene.guestPointerCaptured)selectInputSource(WorkspaceInputSource.POINTER)
        if(!touchpad && native.actionMasked!=MotionEvent.ACTION_SCROLL) {
            observeNavigationWindowMouse(native, pointers.first().extra?.positionOnScreen3d)
        }
        val handled=dispatch(event,ViewCoordinateSpace.Global,passive=true)
        if(!preservedHover)scene.raw(event,contentEvents=false,coordinates=ViewCoordinateSpace.Global)
        // Observation owns ordering even when a native frame, rather than a 2D UI, owns the hit.
        // A later local path Exit cannot undo this already processed physical packet.
        windowSample=ModelWindowPointerSample(native.deviceId,native.getPointerId(0),native.source,native.eventTime)
        return handled
    }
    /** Only Enter and Move can acquire a new card. A proxy Exit needs evidence of departure. */
    private fun observeNavigationWindowMouse(event: MotionEvent, point: Offset3D?) {
        val navigation = scene.navigationBar
        val owner = owner(event)
        val sample = navigationPointerSample?.takeIf { it.owner == owner }
        val previous = sample?.position
        val exiting = event.actionMasked == MotionEvent.ACTION_HOVER_EXIT
        // An Exit can repeat the previous global hit and relative axes after the head moved.
        if (point == null || exiting && (sample == null || point == sample.globalPoint)) return
        val root = navigation.presentation?.root ?: return
        val ray = scene.frameCursorRay(ViewCoordinateSpace.Global) { point } ?: return
        val aim = NavigationCardGeometry.mouseAim(root.convertPositionFrom(ray.eye, scene.owner),
            root.convertPositionFrom(ray.point, scene.owner)) ?: return
        if (previous?.sameRay(aim.point) == true) return
        val screen = Offset(event.rawX, event.rawY)
        if (navigation.mousePreviewInFlight && previous != null) {
            val relativeMove = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X) != 0f ||
                event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y) != 0f
            if (previous.sameBoundary(screen, aim.point, relativeMove)) return
        }
        if (!exiting) {
            navigationPointerSample = NavigationPointerSample(owner, NavigationCursorPosition(screen, aim.point), point)
        }
        val face = if (navigation.cardInputEnabled) navigation.cardAt(aim) else null
        val native = if (face != null || navigation.nearMouse(aim.point)) scene.entityOnRay(ray.eye, ray.point) else null
        val overOrb = navigation.ownsOrb(native)
        val occluded = native != null && !overOrb && !isNavigationKey(scene.rasterByNativeHit(native.getUUID())?.key)
        val selected = face?.id?.takeIf { !occluded && (!exiting || it == navigation.hoveredCard) }
        navigation.observeMouse(overOrb, aim.point, selected, aim)
        if (exiting && !navigation.mouseInside) navigationPointerSample = null
    }

    private fun dispatchNavigationMiddle(event: MotionEvent,aim: () -> Vector3?): Boolean {
        val action=event.actionMasked
        val release=action==MotionEvent.ACTION_UP && (event.buttonState and MotionEvent.BUTTON_TERTIARY)==0 ||
            action==MotionEvent.ACTION_BUTTON_RELEASE && event.actionButton==MotionEvent.BUTTON_TERTIARY
        val held=capture
        val sameDevice=held?.device==event.deviceId && held.source==event.source
        if(held?.navigationMiddle==true && sameDevice &&
            (event.pointerCount==0 || held.pointer==event.getPointerId(0).toLong())) {
            if(release || action==MotionEvent.ACTION_CANCEL) {
                // Own both Android release variants, then release capture before the raster can retire.
                finishedNavigationMiddle=ModelWindowPointerSample(held.device,held.pointer.toInt(),held.source,held.downTime)
                val target=if(release)navigationCardOnRay(aim()?:held.middleAim)else null
                capture=null
                scene.interactions.finish(ShellInputOwner.CONTENT_HOST)
                if(target===held.target)scene.closeNavigationCard(held.target.key as NavigationCardKey)
            } else {
                if(action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_HOVER_MOVE) {
                    held.middleAim=aim()
                    if(scene.navigationBar.hoveredCard!=null && navigationCardOnRay(held.middleAim)!==held.target)
                        scene.navigationBar.clearCardPointer()
                } else if(action==MotionEvent.ACTION_HOVER_EXIT) {
                    held.middleAim=null
                    scene.navigationBar.clearCardPointer()
                }
                scene.interactions.refresh(ShellInputOwner.CONTENT_HOST,null,held.pointer)
            }
            return true
        }
        if(event.pointerCount==0)return false
        val finished=finishedNavigationMiddle
        if(release && finished?.time==event.downTime && finished.supersedes(
                event.deviceId,event.getPointerId(0),event.source,event.downTime))return true
        val press=action==MotionEvent.ACTION_DOWN && event.buttonState==MotionEvent.BUTTON_TERTIARY ||
            action==MotionEvent.ACTION_BUTTON_PRESS && event.actionButton==MotionEvent.BUTTON_TERTIARY &&
                event.buttonState==MotionEvent.BUTTON_TERTIARY
        if(!press)return false
        finishedNavigationMiddle=null
        if(held!=null || dispatching || !scene.acceptsContentInput || scene.modelDragActive || scene.guestPointerCaptured ||
            HandInputPolicy.isHand(event) || !event.isFromSource(InputDevice.SOURCE_MOUSE) &&
                event.getToolType(0)!=MotionEvent.TOOL_TYPE_MOUSE)return false
        val point=aim()?:pointerSample?.takeIf {it.owner==owner(event)}?.let {sample ->
            val lastWindowPoint=sample.windowPoint
            val windowPoint=Offset(event.rawX,event.rawY)
            sample.point.takeIf {lastWindowPoint!=null && (windowPoint-lastWindowPoint).getDistanceSquared()<.25f}
        }?:return false
        val target=navigationCardOnRay(point)?:return false
        selectInputSource(WorkspaceInputSource.POINTER)
        val pointer=event.getPointerId(0).toLong()
        if(!scene.interactions.begin(ShellInputOwner.CONTENT_HOST,null,pointer))return true
        capture=Capture(event.deviceId,event.source,target,false,pointer,event.downTime,nextContactId(),
            navigationMiddle=true,middleAim=point)
        return true
    }

    private fun navigationCardOnRay(point: Vector3?): ModelHostRaster? {
        val aim=point?:return null
        val eye=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}?:return null
        val target=scene.rasterOnRay(eye,aim)?:return null
        return target.takeIf {it.key is NavigationCardKey}
    }
    /** One authoritative SDK target, retained until this pointer releases even if the hit disappears. */
    fun dispatchSpatial(info: SpatialPointerInfo): Boolean {
        if(dispatching || info.kind==InteractionKind.Pointer || info.uptimeMillis==cancelledSpatialAt)return false
        val resolved = if (info.x.isFinite() && info.y.isFinite() && info.z.isFinite()) scene.resolvePointerHit(info)
            else ImmersiveScene.ResolvedSpatialHit(info.targetedEntity, null)
        val point = resolved.point
        val hand=if(info.kind==InteractionKind.DirectPinch)null else scene.handPosition(info.inputDevicePose.rawPosition)
        keyboardDepth=scene.dragDepthSample(info.kind,hand)
        fun eye()=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}
        val rayOrigin=if(info.kind==InteractionKind.GazePinch || info.kind==InteractionKind.RayBasedPinch)
            (hand.takeIf {info.kind==InteractionKind.RayBasedPinch}?:eye()) else null
        return spatialContact(info.pointerId.value,info.pressed,info.isUpEvent(),resolved.entity,point,info.uptimeMillis,
            rayOrigin=rayOrigin,isHand={scene.isHandContact(info)})
    }

    internal fun spatialContact(pointer: Long,pressed: Boolean,up: Boolean,entity: com.pico.spatial.core.ecs.Entity?,point: Vector3?,time: Long,
        rayOrigin: Vector3? = null,isHand: () -> Boolean = {false}): Boolean {
        if(dispatching)return false
        if(pressed && !up && scene.host.workspace.inputSource!=WorkspaceInputSource.SPATIAL)selectInputSource(WorkspaceInputSource.SPATIAL)
        if(!scene.acceptsContentInput || scene.modelDragActive || scene.guestPointerCaptured)return false
        var held=capture
        if(held!=null && (!held.spatial || held.pointer!=pointer))return false
        val picked=held?.target?:if(rayOrigin!=null && point!=null)scene.rasterByRayHit(entity,rayOrigin,point)
            else entity?.getUUID()?.let(scene::rasterByNativeHit)
        if(picked==null) {
            if(pressed && !up)scene.inputContact("host_spatial","down",0L,pointer,null,mapOf("target" to "false"))
            return false
        }
        val action=modelHostSpatialAction(pressed,up,held!=null)?:return false
        val owner=picked.inputOwner
        if(held==null && owner!=null && picked.key==scene.contentKey(owner) &&
            scene.windows[owner]?.effectiveSideHandLocked==true && isHand())return true
        if(focusOnlyContact(picked,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,true,pointer,time,time,action))return true
        // A held operation keeps its original endpoint. Only a new Down is gated by readiness.
        if(held==null && !scene.rasterInputEnabled(picked)) {
            scene.inputRejected("host_raster_not_interactive",owner)
            if(action==MotionEvent.ACTION_DOWN) {
                scene.inputContact("host_spatial","down",0L,pointer,owner,
                    mapOf("target" to "true","gate" to "not_interactive"))
                owner?.let {scene.panels.dismissOutside(it,null)}
            }
            return true
        }
        if(!picked.visible || picked.inputView?.isAttachedToWindow!=true) {
            scene.inputRejected("content_surface_unattached",owner)
            if(held!=null)cancel();return true
        }
        val navigation=picked.key is NavigationCardKey
        val pixels=point?.let {
            if(navigation && rayOrigin!=null)picked.hit(rayOrigin,it,inside=held==null)
            else picked.pixelsAt(it,inside=held==null)
        }?:held?.point?:return true
        if(held==null && navigation && picked.inputSize?.let {
                NavigationCardGeometry.containsSurface(pixels-picked.inputOrigin,it)
            }!=true)return true
        if(held==null) {
            if(!scene.interactions.begin(ShellInputOwner.CONTENT_HOST,owner,pointer)) {
                scene.inputRejected("content_capture_busy",owner)
                scene.inputContact("host_spatial","down",0L,pointer,owner,
                    mapOf("target" to "true","gate" to "capture_busy"))
                return false
            }
            leave()
            val contact=nextContactId()
            held=Capture(0,android.view.InputDevice.SOURCE_TOUCHSCREEN,picked,true,pointer,time,contact,pixels)
            capture=held
            scene.keyboard.focus(picked.key)
            if (owner == null) scene.focusExpandedMenu(picked.key) else scene.activate(owner)
            if(capture!==held) {
                scene.inputContact("host_spatial","down",contact,pointer,owner,
                    mapOf("target" to "true","gate" to "activation_retired"))
                return true
            }
            val metres=picked.inputPointMeters(pixels)
            if(owner!=null && metres!=null && !scene.isSideControls(picked.key)) {
                scene.shell.pauseNavigationForPress()
                scene.memberClick.down(ShellInputOwner.CONTENT_HOST,owner,pointer,metres.x,metres.y)
                scene.inputContact("host_spatial","down",contact,pointer,owner,
                    mapOf("target" to "true","delivered" to "true"))
            }
        } else {
            val metres=picked.inputPointMeters(pixels)
            if(metres!=null)scene.memberClick.move(ShellInputOwner.CONTENT_HOST,pointer,metres.x,metres.y)
        }
        held.point=pixels
        if(action==MotionEvent.ACTION_UP) {
            finishHostContact(cancelled=false,time=time,pixels=pixels)
            return true
        }
        scene.interactions.refresh(ShellInputOwner.CONTENT_HOST,owner,held.pointer)
        sendSpatial(picked,held.downTime,time,action,pixels,point)
        return true
    }

    /** Select the actual hit owner while retaining the whole contact outside its business View. */
    private fun focusOnlyContact(target: ModelHostRaster,device: Int,source: Int,spatial: Boolean,
        pointer: Long,downTime: Long,time: Long,action: Int,primaryMouse: Boolean=false): Boolean {
        val held=capture
        if(held?.focusOnly!=true && (held!=null || !scene.rasterFocusOnly(target)))return false
        val owner=target.inputOwner
        if(held==null && action==MotionEvent.ACTION_DOWN) {
            if(!target.visible || target.inputView?.isAttachedToWindow!=true)return true
            if(!scene.interactions.begin(ShellInputOwner.CONTENT_HOST,owner,pointer))return true
            leave()
            capture=Capture(device,source,target,spatial,pointer,downTime,nextContactId(),focusOnly=true)
            if(primaryMouse)recordResizeClick(target)
            owner?.let {scene.activate(it);scene.panels.dismissOutside(it,null)}
        }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)
            finishHostContact(action==MotionEvent.ACTION_CANCEL,time,null)
        else capture?.let {scene.interactions.refresh(ShellInputOwner.CONTENT_HOST,it.target.inputOwner,it.pointer)}
        return true
    }

    private fun recordResizeClick(target: ModelHostRaster) {
        val owner=target.inputOwner?:return
        val panel=scene.panels.entries[target.key]
        scene.pointerResizeFrameClick(if(panel?.resizeSpec!=null)panel.key else owner)
    }

    /** One host terminal: selection contacts never deliver a View event or confirm a body click. */
    private fun finishHostContact(cancelled: Boolean,time: Long,pixels: Offset?): Boolean {
        val held=capture?:return false
        val point=pixels?:held.point
        capture=null
        scene.interactions.finish(ShellInputOwner.CONTENT_HOST,held.target.inputOwner,held.pointer)
        val action=if(cancelled)MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
        if(held.focusOnly) {
            scene.inputContact(if(held.spatial)"host_spatial" else "host_mouse","terminal",held.contact,held.pointer,
                held.target.inputOwner,mapOf("cancelled" to cancelled.toString(),"delivered" to "false"))
            return true
        }
        if(held.spatial)sendSpatial(held.target,held.downTime,time,action,point)
        else {
            val event=last
            if(event!=null)send(held.target,event,lastPixels,emptyList(),action)
            else sendSpatial(held.target,held.downTime,time,action,point)
        }
        if(cancelled)scene.memberClick.cancel(ShellInputOwner.CONTENT_HOST,held.pointer)
        else scene.memberClick.up(ShellInputOwner.CONTENT_HOST,held.pointer)?.let(scene.shell::memberConfirmed)
        scene.inputContact(if(held.spatial)"host_spatial" else "host_mouse","terminal",held.contact,held.pointer,
            held.target.inputOwner,mapOf("cancelled" to cancelled.toString()))
        return true
    }

    /** Final-pass terminal fallback is independent of detector target predicates and HMD availability. */
    fun finishSpatial(event: PointerEvent) {
        val held=capture?.takeIf {it.spatial}?:return
        val change=event.changes.firstOrNull {it.id.value==held.pointer}?:return
        val cancelled=event.motionEvent?.actionMasked==MotionEvent.ACTION_CANCEL
        if(!cancelled && change.pressed && event.motionEvent?.actionMasked!=MotionEvent.ACTION_UP)return
        finishHostContact(cancelled,change.uptimeMillis,held.point)
    }

    private fun sendSpatial(target: ModelHostRaster,downTime: Long,time: Long,action: Int,point: Offset,motionPoint: Vector3?=null): Boolean {
        (motionPoint?:target.stagePoint(point))?.let {if(scene.keyboard.handle(target.key,action,it,keyboardDepth,timeMillis=time))return true}
        // This is a local 2D View contact, not another platform spatial packet. The SDK target
        // and world hit have already been resolved; do not add screen offsets or spatial source flags.
        val mapped=MotionEvent.obtain(downTime,time,action,point.x,point.y,0)
        try {return dispatchMapped(target,mapped)}finally {mapped.recycle()}
    }

    private fun dispatch(event: PointerEvent,coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Local,
        passive: Boolean=false): Boolean {
        preservedHover=false
        if(!scene.acceptsContentInput)return false
        val native=event.motionEvent?:return false
        if(event.changes.isEmpty() || native.pointerCount==0)return false
        val pointerInput=event.isWorkspacePointerInput()
        if(!pointerInput)return false
        if(dispatchNavigationMiddle(native) {
            event.changes.firstOrNull()?.takeIf {it.extra!=null}?.position3d()?.let {point ->
                scene.content?.convertPosition(Vector3(point.x,point.y,point.z),coordinates,scene.owner)
            }
        }) {
            preservedHover=true
            return true
        }
        val action=native.action
        val masked=action and MotionEvent.ACTION_MASK
        val down=masked==MotionEvent.ACTION_DOWN || masked==MotionEvent.ACTION_BUTTON_PRESS
        // An explicit pointer press ends a spatial operation before this press takes its own
        // capture. Idle hand/gaze hover never reaches here as `down`, so it cannot steal the
        // pointer; a mouse button press on an already-pointer operation is not a switch.
        if(down && pointerInput && (scene.host.workspace.inputSource!=WorkspaceInputSource.POINTER ||
                scene.modelDragActive && !scene.mouseControl)) {
            scene.cancelInput()
            selectInputSource(WorkspaceInputSource.POINTER)
        }
        if(scene.modelDragActive || scene.modelPlacement.hasGrab || scene.guestPointerCaptured)return false
        var held=capture
        if(held!=null && (held.device!=native.deviceId || held.source!=native.source)) {
            // This operation is held by another device. A new explicit Down is unambiguous:
            // terminate the old operation (release its buttons/view) before acquiring again.
            // Its own source is recorded before the new press takes a capture.
            if(!down)return false
            scene.cancelInput()
            event.workspaceInputSource()?.let(::selectInputSource)
            held=null
        }
        val pointerOwner=owner(native)
        if(native.actionMasked==MotionEvent.ACTION_HOVER_EXIT && hoverOwner!=null && hoverOwner!=pointerOwner)return false
        val navigation=scene.navigationBar
        val exiting=passive && held==null && masked==MotionEvent.ACTION_HOVER_EXIT
        val content=scene.content
        val eye=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}
        if(content==null || eye==null)return false
        fun point(p: com.pico.spatial.ui.geometry.Offset3D)=content.convertPosition(Vector3(p.x,p.y,p.z),coordinates,scene.owner)
        val touchpad=native.hasTouchpadScroll() || touchpadCapture?.let {it.owner==pointerOwner && it.downTime==native.downTime}==true
        val scrolling=native.actionMasked==MotionEvent.ACTION_SCROLL || touchpad
        // A wheel/touchpad sample during a press is a scroll, never part of a click.
        if(scrolling && held!=null)scene.memberClick.cancel(ShellInputOwner.CONTENT_HOST,native.getPointerId(0).toLong())
        // Passive mouse and wheel use the real current colliders, not undocumented drag data.
        val position = event.changes.first().position3d()
        val samplePoint=if(scrolling)pointerSample?.takeIf {it.owner==pointerOwner}?.point
            ?:point(position) else point(position)
        val delta=samplePoint-eye
        val lengthSquared=delta.x*delta.x+delta.y*delta.y+delta.z*delta.z
        val windowHover = passive && !scrolling && coordinates == ViewCoordinateSpace.Global
        val unavailable=!lengthSquared.isFinite() || lengthSquared<1e-10f ||
            (exiting || windowHover && pointerSample?.target?.chrome == true) && event.changes.first().extra==null
        if(passive && unavailable) {
            preservedHover=true
            return hovering!=null
        }
        val terminal=masked==MotionEvent.ACTION_UP || masked==MotionEvent.ACTION_CANCEL ||
            masked==MotionEvent.ACTION_BUTTON_RELEASE && native.buttonState==0
        val navigationHover=!scrolling && masked!=MotionEvent.ACTION_CANCEL &&
            (held==null || terminal && isNavigationKey(held.target.key))
        if(masked==MotionEvent.ACTION_MOVE && held?.target?.key is NavigationCardKey &&
            scene.navigationCardAt(held.target,eye,samplePoint)==null)navigation.clearCardPointer()
        val rayHit=if(held==null || scrolling || navigationHover)scene.entityOnRay(eye,samplePoint)else null
        val nativeTarget=scene.rasterByRayHit(rayHit,eye,samplePoint)
        val windowPoint=Offset(native.rawX,native.rawY)
        val support=scene.hitPlanes.pointerSupport(rayHit)
        val frameHit=scene.targets[rayHit]
        val targetWindow=nativeTarget?.inputOwner?:frameHit?.window?.id?:support?.window
        val chrome=nativeTarget?.inputOwner?.takeIf {scene.isChromeKey(nativeTarget.key,it)}
            ?:frameHit?.takeIf {it.control==ModelControl.DRAG}?.window?.id
        val regionBar=nativeTarget?.key==scene.region.barKey
        // A BUTTON_RELEASE and an UP can describe one release. An unpaired
        // terminal cannot start another hover on the button just left.
        if (terminal && held == null && regionBar) return true
        val capturedBar = held?.target?.key == scene.region.barKey
        val resizeOwner = frameHit?.panel?.entry?.key
            ?: nativeTarget?.key?.takeIf { scene.panels.entries[it]?.resizeController != null }
            ?: targetWindow
        val hoverTarget=rayHit?.let {
            val control=scene.isControl(it)
            ModelPointerHoverTarget(it.getUUID(),targetWindow,chrome!=null || regionBar,control,support?.kind,
                resize=control && frameHit?.control?.isResize==true,resizeOwner=resizeOwner)
        }
        // A positive Pointer interaction kind can arrive without Compose's Mouse tool type.
        // Track the approach on the way out as well, even when no action is under the cursor.
        if (passive && !scrolling && !exiting && event.changes.none { it.type == PointerType.Mouse })
            scene.observeMouseApproach(samplePoint)
        // A captured packet targets the original View, not a newly hit leaf.
        // Keep the Window's position through release instead of replacing it with a null hit.
        if(!scrolling && !capturedBar && masked!=MotionEvent.ACTION_HOVER_EXIT)
            pointerSample=PointerSample(pointerOwner,samplePoint,hoverTarget,windowPoint)
        if(touchpad && dispatchTouchpad(native,eye,samplePoint,nativeTarget))return true
        if(exiting) {
            val previous=pointerSample?.takeIf {it.owner==pointerOwner}
            // A Window or local SDK proxy path can exit while the actual Stage leaf
            // is still under the pointer. Only geometry can confirm that departure;
            // never enter a new target in response to an Exit, or invent an idle Move.
            if (retainCurrentHover(nativeTarget, eye, samplePoint)) {
                preservedHover = true
                return true
            }
            // Native controls have no UI raster. Preserve only an existing pointer's
            // actual control/chrome continuity; an Exit cannot invent a new UI hover.
            if(previous!=null && hoverTarget?.continues(previous.target)==true) {
                // Open chrome can cover the previous grid hit, replace a carved collider,
                // or hand over between title and buttons within the same semantic window.
                // Keep real geometric approach; Exit still cannot enter a different 2D UI.
                if(hoverTarget.resize)pointerSample=PointerSample(pointerOwner,samplePoint,hoverTarget)
                if(hovering!==nativeTarget)leave()
                scene.observeMouseApproach(samplePoint)
                preservedHover=true;return hovering!=null
            }
            val previousFrame=previous?.target?.takeUnless {it.support==ModelPointerSupport.TITLE_GAP}?.resizeOwner
            if(scene.continueMouseControlApproach(samplePoint,previousFrame,rayHit==null && previous!=null)) {
                // The prior frame can still own the approach as a native leaf is entered or retired.
                leave()
                preservedHover=true;return false
            }
            val leaving=hovering!=null
            pointerSample=null
            scene.clearMouseApproach()
            leave()
            return leaving
        }
        val picked=held?.target?:nativeTarget
        if(picked==null) {
            leave()
            if(support!=null)return true
            val scroll=if(scrolling)event.changes.first().scrollDelta else Offset.Zero
            return passive && rayHit!=null && scene.passivePointer(rayHit,eye,samplePoint,native.eventTime,scroll.x,scroll.y)
        }
        val owner=picked.inputOwner
        val contactAction=when {
            down -> MotionEvent.ACTION_DOWN
            terminal -> if(masked==MotionEvent.ACTION_CANCEL)MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
            else -> masked
        }
        val primaryMouse=native.isButtonPressed(MotionEvent.BUTTON_PRIMARY) ||
            masked==MotionEvent.ACTION_BUTTON_PRESS && native.actionButton==MotionEvent.BUTTON_PRIMARY
        if(focusOnlyContact(picked,native.deviceId,native.source,false,native.getPointerId(0).toLong(),
                native.downTime,native.eventTime,contactAction,primaryMouse))return true
        if(held==null && !scene.rasterInputEnabled(picked)) {
            scene.inputRejected("host_raster_not_interactive",owner)
            leave()
            if(down)owner?.let {scene.panels.dismissOutside(it,null)}
            if(terminal)cancel()
            return true
        }
        if(!picked.visible || picked.inputView?.isAttachedToWindow!=true) {cancel();return true}
        // A valid hit on a different leaf already ends the previous hover, even if the
        // new leaf cannot yet map its pixels. UI transport cannot veto pointer movement.
        if(held==null && hovering!==picked)leave()
        fun pixel(p: com.pico.spatial.ui.geometry.Offset3D): Offset? {
            return picked.hit(eye,if(scrolling)samplePoint else point(p),false)
        }
        val current=event.changes.map {pixel(it.position3d())?:run {
            if(passive)return hovering!=null
            cancel();return true
        }}
        if(down && capture==null) {
            if (!scene.interactions.begin(ShellInputOwner.CONTENT_HOST, owner, native.getPointerId(0).toLong())) {
                scene.inputRejected("content_capture_busy",owner)
                return true
            }
            val contact=nextContactId()
            capture=Capture(native.deviceId,native.source,picked,false,native.getPointerId(0).toLong(),native.downTime,contact)
            if(primaryMouse)recordResizeClick(picked)
            scene.keyboard.focus(picked.key)
            if (owner == null) scene.focusExpandedMenu(picked.key) else scene.activate(owner)
            if(capture?.target!==picked) { // Activation may synchronously retire/cancel this endpoint.
                scene.inputContact("host_mouse","down",contact,native.getPointerId(0).toLong(),owner,
                    mapOf("target" to "true","gate" to "activation_retired"))
                return true
            }
            val first=current.firstOrNull()
            val metres=first?.let(picked::inputPointMeters)
            if(owner!=null && first!=null && metres!=null && !scene.isSideControls(picked.key)) {
                scene.shell.pauseNavigationForPress()
                scene.memberClick.down(ShellInputOwner.CONTENT_HOST,owner,native.getPointerId(0).toLong(),metres.x,metres.y)
                scene.inputContact("host_mouse","down",contact,native.getPointerId(0).toLong(),owner,
                    mapOf("target" to "true","delivered" to "true"))
            }
        } else if(capture!=null) {
            val first=current.firstOrNull()
            val metres=first?.let(picked::inputPointMeters)
            if(metres!=null)scene.memberClick.move(ShellInputOwner.CONTENT_HOST,native.getPointerId(0).toLong(),metres.x,metres.y)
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
        // Guest axes are oriented at the compositor. Only real host wheels enter here.
        val wheelFactor = if (masked == MotionEvent.ACTION_SCROLL && !touchpad) scene.host.mouseWheelMode.factor else 1f
        if(held==null && masked==MotionEvent.ACTION_SCROLL) {
            val delta=decodePointerAxis(native.getAxisValue(MotionEvent.AXIS_VSCROLL) * wheelFactor,
                native.getAxisValue(MotionEvent.AXIS_HSCROLL) * wheelFactor,0f,0f)
            if(delta!=null && scene.routeDesktopScroll(picked.key,current.first(),delta))return true
        }
        val history=if(native.actionMasked==MotionEvent.ACTION_MOVE || native.actionMasked==MotionEvent.ACTION_HOVER_MOVE)
            (0 until native.historySize).mapNotNull {i ->
                val time=native.getHistoricalEventTime(i)
                val points=event.changes.map {c ->c.historical.firstOrNull {it.uptimeMillis==time}?.let {pixel(it.position3d)}}
                if(points.all {it!=null})time to points.filterNotNull()else null
            }else emptyList()
        // A wheel packet during a press must not replace the held button's cancellation sample.
        if(!scrolling || held==null) {last?.recycle();last=MotionEvent.obtain(native);lastPixels=current}
        val barRelease = if (terminal && capturedBar) RegionBarRelease.at(
            current.first() - picked.inputOrigin, picked.inputSize,
            held.outsideRegionBar, masked == MotionEvent.ACTION_CANCEL
        ) else null
        val outsideBar = barRelease != null && barRelease != RegionBarRelease.INSIDE
        // End capture before invoking onClick: it may synchronously hide/retire this UI.
        if(terminal) {
            capture=null;scene.interactions.finish(ShellInputOwner.CONTENT_HOST)
            if (held != null && (scene.region.isControlSurface(held.target.key) || held.target.inputOwner?.let {
                    scene.isChromeKey(held.target.key, it)
                } == true) && !unavailable && !outsideBar)
                scene.observeMouseApproach(samplePoint)
        }
        // A packet that still belongs to the held host capture is an owned sample, even when
        // it carries no spatial movement. Scroll during a press never replaces that pairing.
        else capture?.let {scene.interactions.refresh(ShellInputOwner.CONTENT_HOST,it.target.inputOwner,native.getPointerId(0).toLong())}
        val delivered = when {
            barRelease == RegionBarRelease.CANCEL -> MotionEvent.ACTION_CANCEL
            passive && masked == MotionEvent.ACTION_MOVE -> MotionEvent.ACTION_HOVER_MOVE
            else -> action
        }
        send(picked,native,current,history,delivered,motionPoint=samplePoint,wheelFactor=wheelFactor)
        if(terminal) {
            val cancelled=delivered==MotionEvent.ACTION_CANCEL
            // A captured Up goes to its original button even outside the plate. It must
            // finish that press before retiring the hover, without waiting for another Move.
            if (outsideBar) endRegionHover(picked)
            if(cancelled)scene.memberClick.cancel(ShellInputOwner.CONTENT_HOST,native.getPointerId(0).toLong())
            else scene.memberClick.up(ShellInputOwner.CONTENT_HOST,native.getPointerId(0).toLong())?.let(scene.shell::memberConfirmed)
            scene.inputContact("host_mouse","terminal",held?.contact ?: 0L,native.getPointerId(0).toLong(),owner,
                mapOf("cancelled" to cancelled.toString()))
        }
        return true
    }
    private fun send(target: ModelHostRaster,event: MotionEvent,points: List<Offset>,history: List<Pair<Long,List<Offset>>>,action: Int=event.action,motionPoint: Vector3?=null,wheelFactor: Float=1f): Boolean {
        val keyboardAction=when(action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_BUTTON_PRESS -> MotionEvent.ACTION_DOWN
            MotionEvent.ACTION_BUTTON_RELEASE -> if(event.buttonState==0)MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            else -> action and MotionEvent.ACTION_MASK
        }
        (motionPoint?:points.firstOrNull()?.let(target::stagePoint))?.let {
            if(keyboardAction==MotionEvent.ACTION_DOWN)scene.observeKeyboardTitlePress(event,target,it)
            if(scene.keyboard.handle(target.key,keyboardAction,it,pointer=true,timeMillis=event.eventTime))return true
        }
        val view=target.inputView?:return false
        if(points.size!=event.pointerCount)return false
        val location=IntArray(2);view.getLocationOnScreen(location)
        val mouseAction=(action and MotionEvent.ACTION_MASK) in listOf(MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT,MotionEvent.ACTION_SCROLL)
        val properties=Array(event.pointerCount){i ->MotionEvent.PointerProperties().also {
            event.getPointerProperties(i,it)
            if(mouseAction)it.toolType=MotionEvent.TOOL_TYPE_MOUSE
        }}
        fun coords(values: List<Offset>)=Array(event.pointerCount){i ->MotionEvent.PointerCoords().also {
            event.getPointerCoords(i,it);it.x=values[i].x+location[0];it.y=values[i].y+location[1]
            if (wheelFactor != 1f) {
                it.setAxisValue(MotionEvent.AXIS_VSCROLL, it.getAxisValue(MotionEvent.AXIS_VSCROLL) * wheelFactor)
                it.setAxisValue(MotionEvent.AXIS_HSCROLL, it.getAxisValue(MotionEvent.AXIS_HSCROLL) * wheelFactor)
            }
        }}
        val source=if(mouseAction)android.view.InputDevice.SOURCE_MOUSE else event.source
        val mapped=MotionEvent.obtain(event.downTime,history.firstOrNull()?.first?:event.eventTime,action,event.pointerCount,
            properties,coords(history.firstOrNull()?.second?:points),event.metaState,event.buttonState,event.xPrecision,event.yPrecision,
            event.deviceId,event.edgeFlags,source,event.flags)
        history.drop(1).forEach {mapped.addBatch(it.first,coords(it.second),event.metaState)}
        if(history.isNotEmpty())mapped.addBatch(event.eventTime,coords(points),event.metaState)
        mapped.offsetLocation(-location[0].toFloat(),-location[1].toFloat())
        try {return dispatchMapped(target,mapped)}finally {mapped.recycle()}
    }
    private fun dispatchMapped(target: ModelHostRaster,mapped: MotionEvent): Boolean {
        val view=target.inputView?:return false
        val previouslyDispatching=dispatching
        dispatching=true
        return try {
            val accepted=ModelRenderTrace.section("ss.host.input") {
                if(mapped.actionMasked in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP,MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_CANCEL))view.dispatchTouchEvent(mapped)
                    else view.dispatchGenericMotionEvent(mapped)
            }
            if(mapped.actionMasked in listOf(MotionEvent.ACTION_SCROLL,MotionEvent.ACTION_UP))target.requestFrame()
            accepted
        }finally {dispatching=previouslyDispatching}
    }
    private fun dispatchTouchpad(event: MotionEvent,eye: Vector3,point: Vector3,nativeTarget: ModelHostRaster?): Boolean {
        val identity=owner(event)
        var held=touchpadCapture
        if(held!=null && held.owner!=identity && held.downTime==event.downTime) {
            // Pointer index 0 changes when a finger lifts inside the same two-finger gesture. It
            // is still one operation, so keep its ownership and follow the current pointer.
            held=held.copy(owner=identity)
            touchpadCapture=held
        }
        if(held!=null && held.downTime!=event.downTime) {
            // A lost two-finger UP must not swallow the next physical gesture.
            touchpadCapture=null
            scene.endDesktopScroll()
            if(held.owns)scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,held.window)
            held=null
        }
        if(held==null) {
            val hit=scene.entityOnRay(eye,point)
            val raster=nativeTarget?:scene.rasterByRayHit(hit,eye,point)
            val guest=if(raster==null)hit?.let {scene.guestHit(it,eye,point)}else null
            val anchor=raster?.hit(eye,point)?:guest?.second
            if(anchor==null) {
                // A classified two-finger DOWN is never a click, even without a usable spatial hit.
                touchpadCapture=if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)null
                    else TouchpadCapture(identity,event.downTime,null,null,Offset.Zero,null,owns=false)
                return true
            }
            val target=raster?.inputOwner?:guest?.first?.id
            // The gesture enters the single arbiter only after a real raster/guest is locked.
            // If another transport owns the workspace, discard this whole operation: never
            // reroute it as a click elsewhere and never release that transport's capture.
            if(!scene.interactions.begin(ShellInputOwner.CONTENT_SCROLL,target,identity.pointer.toLong())) {
                touchpadCapture=TouchpadCapture(identity,event.downTime,null,null,Offset.Zero,null,owns=false)
                return true
            }
            held=TouchpadCapture(identity,event.downTime,raster,guest?.first,anchor,target)
            touchpadCapture=held
        }
        val terminal=event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL
        if(terminal) {
            touchpadCapture=null
            if(held.owns)scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,held.window)
        }
        val raster=held.raster
        val guest=held.guest
        if(raster!=null && (!raster.visible || raster.inputView?.isAttachedToWindow!=true ||
                !scene.rasterInputEnabled(raster)) ||
            guest!=null && (!guest.contentInteractive || guest.minimized || scene.windows[guest.id]!==guest)) {
            touchpadCapture=null
            scene.endDesktopScroll()
            if(held.owns)scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,held.window)
            return true
        }
        if(event.actionMasked==MotionEvent.ACTION_CANCEL) {
            scene.endDesktopScroll()
            if(held.owns)scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,held.window)
            return true
        }
        if(!held.owns)return true
        if(!terminal)scene.interactions.refresh(ShellInputOwner.CONTENT_SCROLL,held.window,held.leasePointer)
        val size=raster?.inputSize?:guest?.geometry?.let {androidx.compose.ui.unit.IntSize(it.widthPx,it.heightPx)}?:run {
            touchpadCapture=null;scene.endDesktopScroll();scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,held.window);return true
        }
        // Distance axes describe window content pixels. Stage's whole-screen viewport is not this window.
        val pixelScale=if(guest!=null)1f else raster?.owner?.let {scene.windows[it]?.hostDensityScale}?:1f
        for(sample in 0..event.historySize) {
            val index=if(sample==event.historySize)-1 else sample
            val delta=event.touchpadDelta(index,size.width,size.height,pixelScale,
                if(guest!=null)scene.touchpadScrollPercent else TouchpadScrollSpeed.DEFAULT)?:continue
            val time=if(index<0)event.eventTime else event.getHistoricalEventTime(index)
            if(guest!=null)scene.scrollGuest(guest,held.point,delta,time)
            else if(raster!=null) {
                if(scene.routeDesktopScroll(raster.key,held.point,delta))continue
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
        if(terminal)scene.endDesktopScroll()
        return true
    }
    private fun retainCurrentHover(target: ModelHostRaster?, eye: Vector3, point: Vector3): Boolean {
        val current = hovering ?: return false
        if (target !== current || !current.visible || current.inputView?.isAttachedToWindow != true ||
            !scene.rasterInputEnabled(current)) return false
        current.hoverPosition = current.hit(eye, point) ?: return false
        scene.observeMouseApproach(point)
        return true
    }

    private inline fun observeRegionButtonPosition(event: MotionEvent, point: () -> Vector3?) {
        val held = capture
        val region = scene.region
        if (held != null) {
            if (held.target.key != region.barKey || regionMouseCapture(event) !== held) return
        } else if (hoverOwner != owner(event) || hovering?.key != region.barKey) return
        val position = point() ?: return
        val origin = scene.head.latestData.hmdPose.position
        val outside = region.controlSample(position, origin, pointer = true) == null
        if (held != null) held.outsideRegionBar = outside
        else if (outside) clearPanelHover()
    }

    private fun clearPanelHover() {
        pointerSample = null
        scene.clearMouseApproach()
        leave()
    }

    private fun endRegionHover(target: ModelHostRaster) {
        if (hovering == null || hovering === target) clearPanelHover()
    }

    private fun regionMouseCapture(event: MotionEvent) = capture?.takeIf {
        !it.spatial && it.device == event.deviceId && it.source == event.source &&
            (event.pointerCount == 0 || it.pointer == event.getPointerId(0).toLong()) &&
            scene.region.isControlSurface(it.target.key)
    }

    /** Release the old press before routing the first passive packet. It may
     * be the only position outside the bar, so it must reach normal hover. */
    private fun resumeRegionHover(event: MotionEvent) {
        val held = regionMouseCapture(event) ?: return
        if (!held.awaitingRegionUp && event.actionMasked != MotionEvent.ACTION_HOVER_MOVE &&
            event.actionMasked != MotionEvent.ACTION_HOVER_ENTER) return
        finishHostContact(cancelled = true, time = event.eventTime, pixels = null)
        if (held.outsideRegionBar) endRegionHover(held.target)
    }

    /** A release outside the Stage may miss the original View. Cancel only an unpaired region press. */
    fun finishRegionMouse(event: MotionEvent) {
        val held = regionMouseCapture(event) ?: return
        when (event.actionMasked) {
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (event.buttonState != 0) return
                // Keep the paired View UP eligible for a normal in-bar click.
                if (!held.outsideRegionBar) {
                    held.awaitingRegionUp = true
                    return
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Unit
            else -> return
        }
        finishHostContact(cancelled = true, time = event.eventTime, pixels = null)
        endRegionHover(held.target)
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
    fun gaze(origin: Vector3?,point: Vector3?,hit: com.pico.spatial.core.ecs.Entity?) {
        val target=if((scene.gazeInteractionEnabled || scene.onboarding.active) && scene.host.workspace.inputSource==WorkspaceInputSource.SPATIAL && (scene.acceptsInput || scene.onboarding.active) && !scene.modelDragActive && origin!=null && point!=null)
            scene.rasterByRayHit(hit,origin,point)?.takeIf {it.visible && scene.rasterInputEnabled(it)}else null
        if(gazing!==target)gazing?.gazePosition=null
        gazing=target
        target?.gazePosition=if(origin!=null && point!=null)target?.hit(origin,point)else null
        if(scene.host.workspace.inputSource==WorkspaceInputSource.SPATIAL)
            scene.navigationBar.observeGazeCard(target?.key as? NavigationCardKey)
    }
    /** The raw held-title transport owns terminal delivery once the wheel starts. */
    fun finishKeyboardTitleCapture(cancelled: Boolean=false) {
        val held=capture?.takeIf {scene.keyboard.isHandle(it.target.key)}
        if(held!=null) {
            capture=null
            scene.memberClick.cancel(ShellInputOwner.CONTENT_HOST,held.pointer)
            scene.inputContact("host_mouse","terminal",held.contact,held.pointer,held.target.inputOwner,
                mapOf("cancelled" to cancelled.toString(),"reason" to "title_wheel_terminal"))
        }
        scene.interactions.finish(ShellInputOwner.CONTENT_HOST,null)
    }
    fun cancel() {
        val held=capture
        if(held?.navigationMiddle==true)
            finishedNavigationMiddle=ModelWindowPointerSample(held.device,held.pointer.toInt(),held.source,held.downTime)
        val target=hovering
        val event=last
        val pixels=lastPixels
        // Retire all owned state BEFORE calling a View. Its focus/disposal callbacks
        // may re-enter cancel/retire; they must not redispatch or recycle this event.
        capture=null;hovering=null;hoverOwner=null;windowSample=null;pointerSample=null;touchpadCapture=null
        navigationPointerSample=null
        scene.keyboard.cancelDrag()
        scene.navigationBar.clearMousePresence()
        scene.clearMouseApproach()
        scene.memberClick.cancelAll()
        if(held!=null)scene.inputContact(if(held.spatial)"host_spatial" else "host_mouse","terminal",
            held.contact,held.pointer,held.target.inputOwner,mapOf("cancelled" to "true","reason" to "global_cancel"))
        scene.endDesktopScroll()
        scene.interactions.finish(ShellInputOwner.CONTENT_HOST)
        scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL)
        last=null;lastPixels=emptyList()
        target?.hoverPosition=null
        gazing?.gazePosition=null;gazing=null
        try {
            if(held?.focusOnly!=true && held?.navigationMiddle!=true) {
                if(held?.spatial==true)sendSpatial(held.target,held.downTime,android.os.SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,held.point)
                else if(held!=null && event!=null)send(held.target,event,pixels,emptyList(),MotionEvent.ACTION_CANCEL)
            }
            if(target!=null && event!=null)send(target,event,pixels,emptyList(),MotionEvent.ACTION_HOVER_EXIT)
        } finally {event?.recycle()}
    }
    fun release(id: WindowId) {
        // Only the scroll operation belonging to this window is released; another host/guest
        // transport's capture (and its arbitration) stays untouched.
        touchpadCapture?.takeIf {it.guest?.id==id || it.raster?.inputOwner==id}?.let {scroll ->
            touchpadCapture=null
            scene.endDesktopScroll()
            scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,scroll.window)
        }
        if(gazing?.inputOwner==id){gazing?.gazePosition=null;gazing=null}
        // Release only the semantic owner's capture, never the region's raster resource host.
        if(capture?.target?.inputOwner==id)cancel()
        else if(hovering?.inputOwner==id)leave()
    }
    fun retire(raster: ModelHostRaster) {
        touchpadCapture?.takeIf {it.raster===raster}?.let {scroll ->
            touchpadCapture=null
            scene.endDesktopScroll()
            scene.interactions.finish(ShellInputOwner.CONTENT_SCROLL,scroll.window)
        }
        if(gazing===raster){raster.gazePosition=null;gazing=null}
        if(capture?.target===raster)cancel()
        else if(hovering===raster)leave()
    }
    override fun close()=cancel()
}
