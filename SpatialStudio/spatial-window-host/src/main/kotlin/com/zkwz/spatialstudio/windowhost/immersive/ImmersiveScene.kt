@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.*
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialViewAttachments
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.pico.spatial.ui.input.pointer.position3d
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

internal data class ModelWindowLayout(val window: ModelWindow,val geometry: ModelGeometry,val minimized: Boolean,
    val contentGeometry: ModelGeometry,val resizePhase: ModelResizeMotion.Phase)
internal data class ModelPanelLayout(val entry: ModelPanelEntry,val size: androidx.compose.ui.unit.IntSize,val alpha: Float,val ownerAlpha: Float,val popupAnchor: androidx.compose.ui.unit.IntRect,val popupViewport: androidx.compose.ui.unit.IntSize,val visualProgress: Float)

internal class ImmersiveScene(val host: SpatialWindowHost, val activity: ComponentActivity,
    private val managementSize: androidx.compose.ui.unit.IntSize, private val dockSize: androidx.compose.ui.unit.IntSize,
    private val management: @Composable () -> Unit) : ImmersiveWindowPresenter, AutoCloseable {
    // Scene preparation is independent of the home UI: passthrough is ready before saved scenery.
    private var backdrop: PassthroughBackdrop? = null
    val environmentOwner: Entity get() = checkNotNull(backdrop).world
    val sink=checkNotNull(host.surfaceSink())
    val owner=Entity()
    val resources=ModelResources()
    internal val hostRasters=mutableMapOf<Any,ModelHostRaster>()
    fun chromeKey(id: WindowId,part: ModelChromePart)="chrome-${part.name.lowercase()}-${id.raw}"
    fun isChromeKey(key: Any,id: WindowId)=ModelChromePart.entries.any {key==chromeKey(id,it)}
    fun registerHostRaster(raster: ModelHostRaster): AutoCloseable {
        hostRasters.put(raster.key,raster)?.takeUnless {it===raster}?.close()
        raster.bind(mounted[raster.key])
        return AutoCloseable {if(hostRasters[raster.key]===raster)hostRasters.remove(raster.key)}
    }
    private var compositionCount=0L
    internal fun recordComposition() {ModelRenderTrace.counter("ss.compose.workspace",++compositionCount)}
    private var spatialContentCompositionCount=0L
    internal fun recordSpatialContentComposition() {ModelRenderTrace.counter("ss.compose.spatial_content",++spatialContentCompositionCount)}
    var presentationFrame=0L;private set
    private var sortViewer: Vector3?=null
    private var sortForward=Vector3(0f,0f,-1f)
    internal val drawLayers=ModelWindowLayers()
    private val familySortDistances=mutableMapOf<WindowId,Float>()
    internal fun inputOrderSnapshot(): List<Any> = drawLayers.stack.inputOrder.ifEmpty {occlusion.priority.snapshot()}
    private val environmentDrawOrders=mutableSetOf<EnvironmentDrawOrder>()
    fun registerEnvironmentDrawOrder(order: EnvironmentDrawOrder): AutoCloseable {
        environmentDrawOrders+=order
        try {sortViewer?.let {order.sync(it,maxOf(familySortDistances.values.maxOrNull()?:0f,drawLayers.maximumSortDistance))}}
        catch(failure: Exception) {environmentDrawOrders-=order;throw failure}
        return AutoCloseable {environmentDrawOrders-=order}
    }
    private fun updateDrawOrder(now: Long=java.lang.System.nanoTime()) {
        // Retain the last valid reference through a temporary tracking gap.
        head.latestData?.hmdPose?.position?.let {owner.convertPositionFrom(it,null)}?.takeIf {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        }?.let {sortViewer=it}
        val viewer=sortViewer?:return
        head.latestData?.hmdPose?.let {pose ->
            val direction=owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(Vector3(0f,0f,-1f)),null)-viewer
            val length=kotlin.math.sqrt(direction.x*direction.x+direction.y*direction.y+direction.z*direction.z)
            if(length.isFinite() && length>.00001f)sortForward=direction*(1f/length)
        }
        familySortDistances.clear()
        windows.values.forEach {window ->
            val d=window.root.convertPositionTo(Vector3.ZERO,owner)-viewer
            val distance=kotlin.math.sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
            if(distance.isFinite())familySortDistances[window.id]=distance
        }
        val visible=occlusion.priority.snapshot().mapNotNull {id ->
            (id as? WindowId)?.let(windows::get)?.takeIf {it.placed && !it.minimized && it.root.enabled}?.let {window ->
                val d=window.root.convertPositionTo(Vector3.ZERO,owner)-viewer
                ModelWindowStack.Window(window.id,window.pinned,familySortDistances[window.id]?:Float.NaN,
                    d.x*sortForward.x+d.y*sortForward.y+d.z*sortForward.z)
            }
        }
        val stack=drawLayers.stack
        stack.update(stack.desired(visible),visible.filter {it.pinned}.mapTo(hashSetOf()) {it.id},now) {a,b ->
            a is WindowId && b is WindowId && (overlaps(a,b) || drawLayers.overlaps(a,b,owner,viewer))
        }
    }
    private fun syncDrawLeaves() {sortViewer?.let {viewer ->
        drawLayers.sync(owner,viewer,sortForward)
        val maximum=maxOf(familySortDistances.values.maxOrNull()?:0f,drawLayers.maximumSortDistance)
        environmentDrawOrders.forEach {it.sync(viewer,maximum)}
    }}
    val head=HMDTrackingProvider()
    private class HeadSamples {
        @Volatile var latest: com.pico.spatial.tracking.hmd.HMDTrackingData?=null
        val listener=com.pico.spatial.tracking.DataProvider.DataListener<com.pico.spatial.tracking.hmd.HMDTrackingData> {latest=it}
    }
    private var headSamples: HeadSamples?=null
    private var reportedHeadState: com.pico.spatial.tracking.DataProvider.State?=null
    private var reportedHeadSupport: com.pico.spatial.tracking.DataProvider.SupportState?=null
    private var reportedHeadSample=false
    private var headReports=0
    internal fun headReadiness()=mapOf("state" to head.state.name,"support" to head.supportState.name,
        "callbackSample" to (headSamples?.latest!=null).toString(),"frames" to presentationFrame.toString())
    private fun reportHeadReadiness() {
        if(presentationReady || headReports>=4)return
        val state=head.state;val support=head.supportState;val sample=headSamples?.latest!=null
        if(state==reportedHeadState && support==reportedHeadSupport && sample==reportedHeadSample)return
        reportedHeadState=state;reportedHeadSupport=support;reportedHeadSample=sample;headReports++
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_tracking",result="entry_state",fields=headReadiness())
    }
    private fun startHeadTracking() {
        if(headSamples!=null)return
        val samples=HeadSamples()
        headSamples=samples
        head.addListener(samples.listener)
        head.start()
    }
    private fun stopHeadTracking() {
        val samples=headSamples
        headSamples=null
        if(samples!=null)head.removeListener(samples.listener)
        head.stop()
    }
    fun placementPose(): com.pico.spatial.tracking.hmd.HMDPose? {
        if(head.state!=com.pico.spatial.tracking.DataProvider.State.STARTED ||
            head.supportState!=com.pico.spatial.tracking.DataProvider.SupportState.SUPPORTED)return null
        return headSamples?.latest?.hmdPose
    }
    private val eyes=com.pico.spatial.tracking.eye.EyeTrackingProvider()
    private class EyeSamples {
        @Volatile var latest: com.pico.spatial.tracking.eye.EyeTrackingData?=null
        val listener=com.pico.spatial.tracking.DataProvider.DataListener<com.pico.spatial.tracking.eye.EyeTrackingData> {latest=it}
    }
    private var eyeSamples: EyeSamples?=null
    private var systemInputMode=WorkspaceInteractionMode.UNKNOWN
    val gazeInteractionEnabled get()=systemInputMode.allowsGaze
    fun inputSourceFor(eventSource: WorkspaceInputSource)=systemInputMode.inputSource(eventSource)
    private val inputModeObserver=WorkspaceInteractionModeObserver(activity.contentResolver) {mode ->
        val wasGaze=gazeInteractionEnabled
        systemInputMode=mode
        controlHover.clear()
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            "workspace_input_mode",result=mode.name.lowercase())
        mode.source?.let(uiInput::selectInputSource)
        if(!gazeInteractionEnabled) {
            uiInput.gaze(null,null)
            if(wasGaze)windows.values.forEach {it.clearGazeProximity()}
        }
        syncEyeTracking()
    }
    fun syncEyeTracking() {
        val allowed=!closed && active && gazeInteractionEnabled &&
            androidx.core.content.ContextCompat.checkSelfPermission(activity,EYE_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED
        if(allowed && eyeSamples==null) {
            val samples=EyeSamples();eyeSamples=samples
            eyes.addListener(samples.listener);eyes.start()
        } else if(!allowed)stopEyeTracking()
    }
    private fun stopEyeTracking() {
        val samples=eyeSamples?:return
        eyeSamples=null;eyes.removeListener(samples.listener);eyes.stop()
    }
    var clearNativeFocus: () -> Unit = {activity.currentFocus?.clearFocus()}
    val panels=ModelPanelRegistry(::activate,{if(focused==it)clearNativeFocus()},::hover)
    val windows=mutableStateMapOf<WindowId,ModelWindow>()
    val targets=mutableMapOf<Entity,ModelHit>()
    var focused by mutableStateOf<WindowId?>(null)
        private set
    var content: SpatialViewContent?=null
        private set
    private var binding: AutoCloseable?=null
    private var drag: ModelHit?=null
    private var controlPress: Pair<Long,ModelHit>?=null
    internal fun releaseControlPress() {controlPress?.second?.window?.chromePressed=false;controlPress=null}
    val modelDragActive get()=drag!=null || modelApplications.isDragging
    val guestPointerCaptured get()=capture!=null
    private var hoveredWindow: WindowId?=null
    private var mouseExited=false
    var mouseControl by mutableStateOf(false)
        private set
    private data class Metadata(val time: Long,val buttons: Set<Int>,val mouse: Boolean,val scrollX: Float,val scrollY: Float)
    private val metadata=mutableMapOf<Long,Metadata>()
    private var capture: Pair<Long,ModelWindow>?=null
    private val pressed=linkedSetOf<Int>()
    private val keys=linkedSetOf<Int>()
    private var closed=false
    private var active=true
    val occlusion: ModelOcclusionRegistry=ModelOcclusionRegistry {canPrepareRendering}
    val hitPlanes=ModelHitPlanes(this)
    var placementReady by mutableStateOf(false);private set
    var presentationReady by mutableStateOf(false);private set
    // Environment placement needs the scene and the first real tracking sample, not a UI texture.
    var environmentEyeHeight by mutableStateOf<Float?>(null);private set
    private fun captureEnvironmentOrigin() {
        if (environmentEyeHeight != null || content == null) return
        val position = placementPose()?.position ?: return
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return
        val height = owner.convertPositionFrom(position, null).y
        if (height.isFinite()) environmentEyeHeight = height
    }
    private var presentationWaitReason=""
    private var initialManagement: ModelWindow?=null
    private data class PanelOcclusion(val entity: Entity,val visual: ModelOcclusionVisual,val lease: AutoCloseable)
    private val panelOcclusion=mutableMapOf<Any,PanelOcclusion>()
    private val mounted=mutableMapOf<Any,Entity>()
    private val mountedParents=mutableMapOf<Any,Entity>()
    private val panelVisibility=mutableMapOf<Any,Boolean>()
    fun panelVisible(key: Any)=panelVisibility[key]==true
    fun bodyRaster(id: WindowId)=hostRasters[if(id==DOCK_ID)DOCK_KEY else "content-${id.raw}"]
    fun rasterByNativeHit(nativeUuid: Long): ModelHostRaster? {
        val uuid=hitPlanes.canonical(nativeUuid)
        windows.values.firstOrNull {it.root.getUUID()==uuid}?.let {return bodyRaster(it.id)}
        return hostRasters.values.firstOrNull {!it.nativeDrag && it.hitEntity.getUUID()==uuid}
    }
    private val hostPanelOwners=mutableMapOf<Entity,WindowId>()
    private val ime=ModelImeEndpoint(activity,this)
    val uiInput=ModelUiInput(this)
    val modelApplications=WorkspaceModelApplications(this).apply {
        register(WorkspaceModelApplicationDefinition("sandbox-duel", "沙盘", ::SandboxDuelDemo))
    }
    var touchpadScrollPercent=TouchpadScrollSpeed.DEFAULT
    fun scrollGuest(window: ModelWindow,point: androidx.compose.ui.geometry.Offset,delta: PointerAxisDelta,time: Long): Boolean {
        val id=window.id
        if(window.hostContent!=null || !window.contentInteractive || panels.modal(id))return false
        dispatchPointerAxisAt(
            motion={sink.onPointerMotion(id,point.x,point.y,time)},
            axis={sink.onPointerAxis(id,delta.vertical,delta.horizontal,delta.source,time)},
            frame={sink.onPointerFrame(id,time)})
        return true
    }
    val acceptsInput get()=!closed && active && !host.workspace.state.value.switching
    fun inputChildOrder(key: Any): Long=panels.entries[key]?.let {1_000_000L+it.order}?:if(key.toString().startsWith("chrome-"))1 else 0
    fun hostInputEnabled(key: Any,id: WindowId): Boolean {
        val window=windows[id]?:return false
        val entry=panels.entries[key]
        return if(entry!=null)!entry.retiring && entry.alpha>.15f && window.contentInteractive && !panels.blocked(entry)
            else if(key=="content-${id.raw}" || key==DOCK_KEY)window.contentInteractive && !panels.modal(id)
            else !panels.modal(id) && (!isChromeKey(key,id) || window.chromeVisible)
    }
    fun attach(value: SpatialViewContent) {
        check(content==null);content=value
        val prepared = host.environmentPreparation.takeBackdrop() ?: PassthroughBackdrop.create()
        backdrop = prepared
        prepared.attach(this)
        value.addEntity(owner)
        reportPresentation("attached")
        binding=host.workspace.bind(this)
        inputModeObserver.start();startHeadTracking();syncEyeTracking()
        captureEnvironmentOrigin()
        createManagement()
        val dock=ModelWindow(DOCK_ID,this,LinuxWindowSizing(dockSize.width,dockSize.height,
            minWidth=dockSize.width,maxWidth=dockSize.width,minHeight=dockSize.height,maxHeight=dockSize.height),-2,{},persistent=true,initialWidthM=.42f)
        windows[DOCK_ID]=dock;dock.start();if(!dock.placed)dock.placeInFrontOfViewer();activate(MANAGEMENT_ID)
        host.recreateImmersiveEndpoints()
    }
    fun defaultPixelsPerMeter(): Float {
        val view=checkNotNull(content)
        // Measure through the same public conversion used by input, over a long span for precision.
        val origin=view.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,owner)
        val end=view.convertPosition(Vector3(1024f,0f,0f),ViewCoordinateSpace.Local,owner)
        return ModelWindowPlacement.pixelsPerMeter(end-origin,1024f)
    }
    private fun createManagement(): ModelWindow {
        val sizing=LinuxWindowSizing(managementSize.width,managementSize.height,
            minWidth=managementSize.width*WindowContainerSpecs.LAUNCHER_MIN_WIDTH_DP/WindowContainerSpecs.LAUNCHER.widthDp,
            minHeight=managementSize.height*WindowContainerSpecs.LAUNCHER_MIN_HEIGHT_DP/WindowContainerSpecs.LAUNCHER.heightDp,
            maxWidth=managementSize.width*WindowContainerSpecs.LAUNCHER_MAX_WIDTH_DP/WindowContainerSpecs.LAUNCHER.widthDp,
            maxHeight=managementSize.height*WindowContainerSpecs.LAUNCHER_MAX_HEIGHT_DP/WindowContainerSpecs.LAUNCHER.heightDp).normalized()
        val manager=ModelWindow(MANAGEMENT_ID,this,sizing,-1,management)
        windows[MANAGEMENT_ID]=manager
        manager.start()
        manager.minimize(false)
        activate(MANAGEMENT_ID)
        if(!manager.placed && !manager.placeInFrontOfViewer()) {
            manager.root.enabled=false
            initialManagement=manager
        }else placementReady=true
        return manager
    }
    fun revision(id: WindowId)=host.registry.windows.value[id]?.presentationRevision?:0
    override fun placeDiagnostic(id: WindowId,lateral: Float): Boolean {
        if(!BuildConfig.DEBUG || !lateral.isFinite() || kotlin.math.abs(lateral)>1.5f)return false
        val window=windows[id]?:return false
        val pose=placementPose()?:return false
        if(!window.placeInFrontOfViewer())return false
        val point=pose.position+pose.rotation.rotateVector(Vector3(lateral,0f,-2.1f))
        window.root.components.get<TransformComponent>()!!.position=owner.convertPositionFrom(point,null)
        invalidateMasks()
        return true
    }
    override fun open(id: WindowId,sizing: LinuxWindowSizing) {
      ModelRenderTrace.section("ss.window.open") {
        if(windows.containsKey(id))return
        val slot=(0..windows.size).first { slot -> windows.values.none { it.slot==slot } }
        val window=ModelRenderTrace.section("ss.window.construct") {ModelWindow(id,this,sizing,slot)}
        windows[id]=window
        ModelRenderTrace.section("ss.window.start") {window.start()}
        if(!window.minimized)ModelRenderTrace.section("ss.window.activate") {activate(id)}
      }
    }
    override fun openHost(id: WindowId,sizing: LinuxWindowSizing,content: @Composable () -> Unit) {
        if(windows.containsKey(id))return
        val slot=(0..windows.size).first { slot -> windows.values.none { it.slot==slot } }
        val window=ModelWindow(id,this,sizing.normalized(),slot,content)
        windows[id]=window
        window.start()
        if(!window.minimized)activate(id)
    }
    override fun resize(id: WindowId,sizing: LinuxWindowSizing)=windows[id]?.resize(sizing)==true
    override fun remove(id: WindowId) {
        val value=windows[id]?:return
        if(value.persistent)return
        val modelApplication=modelApplications.onRemoved(id)
        val wasFocused=focused==id
        if(wasFocused)activate(null)
        windows.remove(id)
        value.close()
        if(modelApplication)host.workspace.forget(id)
        if(wasFocused)activate(windows.values.firstOrNull { !it.minimized }?.id)
        invalidateMasks()
    }
    override fun frameReady(id: WindowId) {ModelRenderTrace.section("ss.window.frame_ready") {windows[id]?.frameReady()}}
    override fun minimize(id: WindowId): Boolean {
        if(closed || host.workspace.state.value.switching)return false
        val window=windows[id]?:return false
        if(window.persistent)return false
        modelApplications.onMinimize(id)
        releaseInput(window);window.minimize(true)
        if(focused==id)activate(windows.values.firstOrNull { !it.minimized }?.id)
        return true
    }
    override fun restore(id: WindowId): Boolean {
        if(closed || host.workspace.state.value.switching)return false
        val window=windows[id] ?: if(id==MANAGEMENT_ID)createManagement()else return false
        modelApplications.onRestore(id)
        window.minimize(false);activate(id);return true
    }
    fun closeWindow(id: WindowId) {
        if(closed || host.workspace.state.value.switching)return
        val window=windows[id]?:return
        if(window.persistent)return
        when {
            modelApplications.contains(id) -> modelApplications.close(id)
            id==MANAGEMENT_ID -> remove(id)
            window.hostContent==null -> sink.requestApplicationClose(id)
            else -> host.closeWindow(id)
        }
    }
    fun togglePinned(id: WindowId) {
        if(closed || host.workspace.state.value.switching)return
        val window=windows[id]?:return
        window.updatePinned(!window.pinned);updateDrawOrder()
    }
    fun backWindow(id: WindowId) {
        if(!acceptsInput || windows[id]?.let {!it.minimized && !it.persistent}!=true)return
        activate(id);routeBack()
    }
    fun hover(id: WindowId) {if(windows[id]?.let {!it.minimized && it.root.enabled}==true)hoveredWindow=id}
    /** Public SDK query against the existing carved hit geometry, never a second priority picker. */
    fun entityOnRay(origin: Vector3,point: Vector3): Entity? {
        val delta=point-origin
        val length=kotlin.math.sqrt(delta.x*delta.x+delta.y*delta.y+delta.z*delta.z)
        if(!length.isFinite() || length<.00001f)return null
        val hit=owner.scene?.rayCast(origin,delta*(1f/length),16f,
            com.pico.spatial.core.ecs.simulation.CollisionCastHitMode.NEAREST,
            com.pico.spatial.core.ecs.simulation.CollisionGroup(),owner)?.results?.minByOrNull {it.distance}?:return null
        return hitPlanes.canonical(hit.entity)
    }
    fun rasterOnRay(origin: Vector3,point: Vector3)=entityOnRay(origin,point)?.let {rasterByNativeHit(it.getUUID())}
    /** Passive mouse motion/wheel must not wait for the SDK's press-started gesture detector. */
    fun guestHit(entity: Entity,origin: Vector3,point: Vector3): Pair<ModelWindow,androidx.compose.ui.geometry.Offset>? {
        if(!acceptsInput || modelDragActive || guestPointerCaptured)return null
        val window=targets[hitPlanes.canonical(entity)]?.takeIf {it.control==ModelControl.CONTENT}?.window?:return null
        if(window.hostContent!=null || !window.contentInteractive || window.minimized || panels.modal(window.id))return null
        val h=window.plane.convertPositionFrom(origin,owner)
        val q=window.plane.convertPositionFrom(point,owner)
        if(abs(q.z-h.z)<.00001f)return null
        val t=-h.z/(q.z-h.z)
        if(t<=0f)return null
        val p=h+(q-h)*t
        if(!window.geometry.contains(p))return null
        val (x,y)=window.geometry.pixels(p)
        return if(x.isFinite() && y.isFinite())window to androidx.compose.ui.geometry.Offset(x,y)else null
    }
    fun passivePointer(entity: Entity,origin: Vector3,point: Vector3,time: Long,scrollX: Float=0f,scrollY: Float=0f): Boolean {
        if(!acceptsInput || modelDragActive || guestPointerCaptured)return false
        val role=targets[hitPlanes.canonical(entity)]?.takeIf {it.control==ModelControl.CONTENT}?:return false
        val window=role.window
        if(window.hostContent!=null || !window.contentInteractive || window.minimized || panels.modal(window.id))return false
        val h=window.plane.convertPositionFrom(origin,owner)
        val q=window.plane.convertPositionFrom(point,owner)
        if(abs(q.z-h.z)<.00001f)return false
        val t=-h.z/(q.z-h.z)
        if(t<=0f)return false
        val p=h+(q-h)*t
        if(!window.geometry.contains(p))return false
        val (x,y)=window.geometry.pixels(p)
        if(!x.isFinite() || !y.isFinite())return false
        hover(window.id);sink.onPointerMotion(window.id,x,y,time);sink.onPointerFrame(window.id,time)
        if(scrollX.isFinite() && scrollY.isFinite() && (scrollX!=0f || scrollY!=0f)) {
            // SDK scrollDelta.y is already -AXIS_VSCROLL; x remains AXIS_HSCROLL.
            sink.onPointerAxis(window.id,androidScrollToWayland(-scrollY),androidScrollToWayland(scrollX),PointerAxisSource.WHEEL,time)
            sink.onPointerFrame(window.id,time)
        }
        return true
    }
    fun activate(id: WindowId?) {
        if(id!=null && drag?.window?.id?.let {it!=id}==true)return
        modelApplications.onFocus(id)
        hoveredWindow=null
        id?.takeIf {windows.containsKey(it)}?.let {occlusion.promote(it)}
        updateDrawOrder()
        if(focused==id)return
        clearNativeFocus()
        focused?.let { old ->
            keys.toList().forEach { sink.onKey(old,it,false,android.os.SystemClock.uptimeMillis()) };keys.clear()
            windows[old]?.let {window ->
                if(window.hostContent==null) {sink.onFocus(old,false);sink.onVisibility(old,if(window.minimized)0 else 1)}
            }
        }
        focused=id;ime.focus(id?.takeIf { windows[it]?.hostContent==null && !modelApplications.contains(it) })
        id?.let { value ->windows[value]?.takeIf {it.hostContent==null}?.let {sink.onFocus(value,true);sink.onVisibility(value,2)} }
        invalidateMasks()
    }
    private fun overlaps(first: WindowId,second: WindowId): Boolean {
        val a=windows[first]?:return false;val b=windows[second]?:return false
        val eye=sortViewer?:return false
        val g=b.geometry
        fun point(x: Float,y: Float)=a.root.convertPositionFrom(b.root.convertPositionTo(Vector3(x,y,0f),owner),owner)
        val origin=point(-g.widthM/2,-g.heightM/2)
        val projection=ModelOcclusionProjection(a.root.convertPositionFrom(eye,owner),origin,
            point(g.widthM/2,-g.heightM/2)-origin,point(-g.widthM/2,g.heightM/2)-origin,a.geometry.widthM/2,a.geometry.heightM/2)
        return projection.region(true).area+projection.region(false).area>.0001f
    }
    fun releaseInput(window: ModelWindow) {
        uiInput.release(window.id)
        if(controlPress?.second?.window===window)releaseControlPress()
        if(capture?.second===window) releaseButtons()
        if(drag?.window===window)cancelDrag()
    }
    private fun releaseButtons() {
        val id=capture?.second?.id?:return
        val now=android.os.SystemClock.uptimeMillis()
        pressed.toList().forEach { sink.onPointerButton(id,it,false,now) }
        if(pressed.isNotEmpty())sink.onPointerFrame(id,now)
        pressed.clear();capture=null
    }
    private var approachMouse: Vector3?=null
    private val controlHover=ModelControlHover()
    internal var controlHoverActive=false;private set
    private var mouseEventTimeMillis=0L
    private fun updateControlHover(point: Vector3?,origin: Vector3?,source: WorkspaceInputSource) {
        val captured=drag?:controlPress?.second
        controlHoverActive=point!=null && origin!=null || captured!=null || controlPress!=null || uiInput.hasCapture || guestPointerCaptured
        val selected=if(point!=null && origin!=null && captured==null && controlPress==null && !uiInput.hasCapture && !guestPointerCaptured) {
            val order=inputOrderSnapshot().withIndex().associate {it.value to it.index}
            val samples=windows.values.sortedByDescending {order[it.id]?:-1}.mapNotNull {it.controlSample(point,origin)}
            controlHover.update(source,samples)
        }else {controlHover.clear();null}
        windows.values.forEach {window ->
            val control=if(captured?.window===window)captured.control else selected?.takeIf {it.window==window.id}?.control
            window.hoverControl(control,source==WorkspaceInputSource.SPATIAL)
        }
    }
    fun raw(event: PointerEvent,contentEvents: Boolean=true,coordinates: ViewCoordinateSpace=ViewCoordinateSpace.Local) {
        val mouse=event.changes.firstOrNull {it.type==PointerType.Mouse}
        if(mouse!=null) {hoveredWindow=null;mouseExited=event.type==PointerEventType.Exit}
        val point=if(event.type==PointerEventType.Exit || mouse==null)null else content?.convertPosition(
            mouse.position3d().let {Vector3(it.x,it.y,it.z)},coordinates,owner)
        if(event.type==PointerEventType.Exit)approachMouse=null
        else if(mouse!=null && event.type in listOf(PointerEventType.Move,PointerEventType.Enter,PointerEventType.Scroll))approachMouse=point
        // Observe every accepted mouse sample, so an approach through a window between display frames is retained.
        if(mouse!=null && host.workspace.inputSource==WorkspaceInputSource.POINTER)
            updateControlHover(approachMouse,head.latestData?.hmdPose?.position,WorkspaceInputSource.POINTER)
        if(mouse!=null)mouseEventTimeMillis=mouse.uptimeMillis
        if(mouseControl && event.type in listOf(PointerEventType.Move,PointerEventType.Release) && mouse!=null && point!=null && drag?.control==ModelControl.DRAG)
            drag?.window?.mousePoint(point,mouse.uptimeMillis,event.type==PointerEventType.Release && !mouse.pressed)
        if(mouse!=null && drag?.control==ModelControl.DRAG && mouse.scrollDelta.y!=0f) {
            // Scroll belongs to the held window gesture, not to content under the pointer.
            drag?.window?.dragDepth(mouse.scrollDelta.y.coerceIn(-4f,4f)*.12f)
            mouse.consume()
        }
        val buttons=linkedSetOf<Int>()
        if(event.buttons.isPrimaryPressed)buttons+=LinuxEvdev.BTN_LEFT
        if(event.buttons.isSecondaryPressed)buttons+=LinuxEvdev.BTN_RIGHT
        if(event.buttons.isTertiaryPressed)buttons+=LinuxEvdev.BTN_MIDDLE
        if(event.buttons.isBackPressed)buttons+=LinuxEvdev.BTN_SIDE
        if(event.buttons.isForwardPressed)buttons+=LinuxEvdev.BTN_EXTRA
        if(contentEvents)event.changes.forEach { change -> metadata[change.id.value]=Metadata(change.uptimeMillis,buttons,change.type==PointerType.Mouse,change.scrollDelta.x,change.scrollDelta.y) }
    }
    fun finishRaw(event: PointerEvent) {
        if(capture!=null && event.changes.any { it.id.value==capture?.first && !it.pressed } &&
            !event.buttons.isPrimaryPressed && !event.buttons.isSecondaryPressed && !event.buttons.isTertiaryPressed &&
            !event.buttons.isBackPressed && !event.buttons.isForwardPressed)releaseButtons()
        event.changes.filter { !it.pressed && capture?.first!=it.id.value }.forEach {metadata.remove(it.id.value)}
    }
    fun pointer(infos: List<SpatialPointerInfo>): Boolean {
        if(closed || !active || host.workspace.state.value.switching)return false
        // A held control gesture must not synthesize a fresh guest press when hover crosses another plane.
        if(modelDragActive)return false
        for(info in infos) {
            if(capture!=null && capture?.first!=info.pointerId.value)continue
            val role=info.targetedEntity?.let(hitPlanes::canonical)?.let(targets::get)
            if(capture==null && role!=null && role.control!=ModelControl.CONTENT)continue
            var window=capture?.takeIf { it.first==info.pointerId.value }?.second?:role?.window
            if(window==null) {
                if(info.isDownEvent()) {
                    var entity=info.targetedEntity
                    var ownerId: WindowId?=null
                    while(entity!=null) {
                        ownerId=hostPanelOwners[entity]
                        if(ownerId!=null)break
                        entity=entity.getParent()
                    }
                    if(ownerId!=null)activate(ownerId)
                }
                continue
            }
            if(info.isDownEvent()) {
                val modal=panels.modal(window.id)
                if(panels.dismissOutside(window.id,null) && modal)continue
            }
            if(window.minimized || panels.modal(window.id))continue
            val metadata=metadata[info.pointerId.value]?.takeIf { it.time==info.uptimeMillis }?:continue
            val pOwner=checkNotNull(content).convertPosition(Vector3(info.x,info.y,info.z),ViewCoordinateSpace.Local,owner)
            var p=window.plane.convertPositionFrom(pOwner,owner)
            if(capture!=null)head.latestData?.hmdPose?.position?.let {viewer ->
                val h=window.plane.convertPositionFrom(viewer,null)
                if(abs(p.z-h.z)>.00001f) {val t=-h.z/(p.z-h.z);if(t>0f)p=h+(p-h)*t}
            }
            if(capture==null && !window.geometry.contains(p))continue
            if(metadata.mouse && !mouseExited)hover(window.id)
            val (x,y)=window.geometry.pixels(p)
            if(!x.isFinite() || !y.isFinite())continue
            val requested=metadata.buttons.toMutableSet()
            if(!metadata.mouse && info.pressed)requested+=LinuxEvdev.BTN_LEFT
            if(LinuxEvdev.BTN_SIDE in requested && host.registry.windows.value[window.id]?.backPolicy?.isGuestHistory != true) {
                if(info.isDownEvent())sink.requestApplicationClose(window.id)
                requested.remove(LinuxEvdev.BTN_SIDE)
            }
            if(requested.isNotEmpty() && capture==null) {clearNativeFocus();activate(window.id);capture=info.pointerId.value to window;ime.offer()}
            sink.onPointerMotion(window.id,x,y,info.uptimeMillis)
            (pressed-requested).forEach {sink.onPointerButton(window.id,it,false,info.uptimeMillis)}
            (requested-pressed).forEach {sink.onPointerButton(window.id,it,true,info.uptimeMillis)}
            pressed.clear();pressed.addAll(requested)
            sink.onPointerFrame(window.id,info.uptimeMillis)
            if(metadata.scrollX!=0f || metadata.scrollY!=0f) {
                sink.onPointerAxis(window.id,androidScrollToWayland(-metadata.scrollY),androidScrollToWayland(metadata.scrollX),PointerAxisSource.WHEEL,info.uptimeMillis)
                sink.onPointerFrame(window.id,info.uptimeMillis)
            }
            if(requested.isEmpty())capture=null
        }
        return false
    }
    fun isControl(entity: Entity)=!modelApplications.isDragging && !uiInput.handlesPointerFrame && capture==null && targets[hitPlanes.canonical(entity)]?.let { it.control!=ModelControl.CONTENT && it.window.placed && it.window.root.enabled && !it.window.minimized &&
        (it.control==ModelControl.DRAG || it.window.canResize && (!controlHoverActive || it.window.isControlHovered(it.control))) && !panels.modal(it.window.id) }==true
    fun isLinuxContent(entity: Entity)=!uiInput.handlesPointerFrame && (capture!=null || targets[hitPlanes.canonical(entity)]?.let {it.control==ModelControl.CONTENT && it.window.hostContent==null && it.window.contentInteractive}==true)
    fun controlPointer(infos: List<SpatialPointerInfo>): Boolean {
        if(closed || !active || host.workspace.state.value.switching)return false
        infos.forEach {info ->
            if(!info.pressed && controlPress?.first==info.pointerId.value)releaseControlPress()
            if(info.isDownEvent())info.targetedEntity?.let(hitPlanes::canonical)?.let(targets::get)?.takeIf {isControl(checkNotNull(info.targetedEntity))}?.let {
                if(controlPress==null) {
                    controlPress=info.pointerId.value to it
                    it.window.chromePressed=it.control==ModelControl.DRAG
                }
                activate(it.window.id)
            }
        }
        return false
    }
    fun beginDrag(start: com.pico.spatial.ui.geometry.Offset3D,value: SpatialDragValue) {
        if(drag!=null || modelApplications.isDragging)return
        val role=value.targetEntity?.let(hitPlanes::canonical)?.let(targets::get)?:return
        if(!isControl(checkNotNull(value.targetEntity)))return
        releaseButtons();activate(role.window.id)
        val mouse=value.interactionKind==com.pico.spatial.ui.foundation.gesture.data.InteractionKind.Pointer
        uiInput.selectInputSource(if(mouse)WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
        val point=checkNotNull(content).convertPosition(Vector3(start.x,start.y,start.z),ViewCoordinateSpace.Local,owner)
        if(role.window.begin(role.control,point,mouse,if(mouse)null else handPosition(value),role.window.isCollapsedHandle(value.targetEntity?.let(hitPlanes::canonical)),if(mouse)mouseEventTimeMillis.takeIf {it>0L}?:android.os.SystemClock.uptimeMillis() else android.os.SystemClock.uptimeMillis())) {drag=role;mouseControl=mouse}
    }
    private fun handPosition(value: SpatialDragValue): Vector3? {
        val raw=value.inputDevicePose.rawPosition
        if(!raw.x.isFinite() || !raw.y.isFinite() || !raw.z.isFinite() || (raw.x==0f && raw.y==0f && raw.z==0f))return null
        return content?.convertPosition(Vector3(raw.x,raw.y,raw.z),ViewCoordinateSpace.Global,owner)
    }
    fun drag(value: SpatialDragValue) {drag?.let {
        it.window.drag(it.control,Vector3(value.dragAmount.x,value.dragAmount.y,value.dragAmount.z),if(mouseControl)null else handPosition(value))
    }}
    fun activeResizeLeft()=drag?.control==ModelControl.RESIZE_LEFT
    fun endDrag() {
        val completed=drag?.window
        releaseControlPress()
        completed?.end();drag=null;mouseControl=false
        if(completed!=null && windows[completed.id]===completed && !completed.minimized)activate(completed.id)
    }
    fun cancelDrag() {releaseControlPress();drag?.window?.cancel();drag=null;mouseControl=false;modelApplications.endDrag(cancelled=true)}
    fun backFromPlatform() {
        if(closed || host.workspace.state.value.switching)return
        if(host.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis()))routeBack()
    }
    private fun routeBack() {
        // Physical controller buttons belong to the selected model's gameplay, including Swan's B/Back alias.
        if(modelApplications.contains(focused))return
        if(panels.dismiss(focused))return
        val window=windows[focused]
        if(window==null || window.id==MANAGEMENT_ID || window.persistent) {host.workspace.requestExit();return}
        if(window.hostContent!=null) {host.closeWindow(window.id);return}
        val policy=host.registry.windows.value[window.id]?.backPolicy?:LinuxBackPolicy.PICO_SYSTEM
        val now=android.os.SystemClock.uptimeMillis()
        when(policy) {
            LinuxBackPolicy.PICO_SYSTEM -> sink.requestApplicationClose(window.id)
            LinuxBackPolicy.HISTORY_ALT_LEFT -> {
                val altHeld=LinuxEvdev.KEY_LEFTALT in keys
                val leftHeld=LinuxEvdev.KEY_LEFT in keys
                if(!altHeld)sink.onKey(window.id,LinuxEvdev.KEY_LEFTALT,true,now)
                if(!leftHeld)sink.onKey(window.id,LinuxEvdev.KEY_LEFT,true,now)
                if(!leftHeld)sink.onKey(window.id,LinuxEvdev.KEY_LEFT,false,now)
                if(!altHeld)sink.onKey(window.id,LinuxEvdev.KEY_LEFTALT,false,now)
            }
            LinuxBackPolicy.HISTORY_BROWSER_BACK -> {
                sink.onKey(window.id,LinuxEvdev.KEY_BROWSER_BACK,true,now)
                sink.onKey(window.id,LinuxEvdev.KEY_BROWSER_BACK,false,now)
            }
        }
    }
    override fun key(event: KeyEvent): Boolean {
        if(closed || !active)return false
        if(event.keyCode==KeyEvent.KEYCODE_BACK) {
            if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0 &&
                host.backInputCoordinator.claimKeyDelivery(event.eventTime,android.os.SystemClock.uptimeMillis()))routeBack()
            return true
        }
        val id=focused?:return false
        if(modelApplications.contains(id))return false
        if(closed || !active || windows[id]?.hostContent!=null)return false
        if(host.workspace.state.value.switching || panels.modal(id) || LinuxKeycodes.isSystemKey(event.keyCode))return false
        if(event.action!=KeyEvent.ACTION_DOWN && event.action!=KeyEvent.ACTION_UP)return false
        val scan=LinuxKeycodes.resolve(event.scanCode,event.keyCode)
        if(scan==0)return false
        if(event.action==KeyEvent.ACTION_DOWN)keys+=scan else keys-=scan
        sink.onKey(id,scan,event.action==KeyEvent.ACTION_DOWN,event.eventTime);return true
    }
    fun visibility(visible: Boolean) {
        if(!visible)modelApplications.pauseAll()
        if(!visible)uiInput.cancel()
        if(closed)return
        active=visible
        if(visible)inputModeObserver.start()else inputModeObserver.stop()
        if(visible)hostRasters.values.toList().forEach {it.requestFrame()}
        if(!visible) {drawLayers.pause();presentationReady=false;host.workspace.markNotReady(this)}
        if(visible)startHeadTracking()else {approachMouse=null;controlHover.clear();controlHoverActive=false;releaseButtons();cancelDrag();windows.values.forEach {it.hoverControl(null,false);it.pauseMotion()};stopHeadTracking()}
        syncEyeTracking()
        for(window in windows.values.filter {it.hostContent==null}) {
            sink.onFocus(window.id,visible && focused==window.id && !window.minimized)
            sink.onVisibility(window.id,if(!visible || window.minimized)0 else if(focused==window.id)2 else 1)
        }
        if(!visible) {
            focused?.let {id ->keys.toList().forEach {sink.onKey(id,it,false,android.os.SystemClock.uptimeMillis())}}
            keys.clear()
        }
    }
    fun configureIme(mode: LinuxKeyboardMode, method: LinuxInputMethod, soft: Boolean) = ime.configure(mode,method,soft)
    fun ownsImeFocus(view: android.view.View?) = ime.owns(view)
    fun openKeyboard() = ime.openKeyboard()
    fun invalidateMasks() = occlusion.invalidate()
    fun tick(time: Long) = ModelRenderTrace.section("ss.stage.tick") {tickFrame(time)}
    private fun tickFrame(time: Long) {
        if(closed || !active)return
        presentationFrame++
        reportHeadReadiness()
        captureEnvironmentOrigin()
        initialManagement?.let {window ->
            if(windows[window.id]!==window)initialManagement=null
            else if(window.placeInFrontOfViewer()) {window.root.enabled=!window.minimized;placementReady=true;initialManagement=null}
        }
        windows.values.filter {!it.placed && it.id!=MANAGEMENT_ID}.forEach {it.placeInFrontOfViewer()}
        // Transient pose is used only for proximity, never retained, logged or exported.
        val eye=if(eyes.state==com.pico.spatial.tracking.DataProvider.State.STARTED &&
            eyes.supportState==com.pico.spatial.tracking.DataProvider.SupportState.SUPPORTED)eyeSamples?.latest?.eyePose else null
        val gaze=eye?.takeIf {it.rotation.isFinite() && it.position.x.isFinite() && it.position.y.isFinite() && it.position.z.isFinite()}?.let {
            owner.convertPositionFrom(it.position+it.rotation.rotateVector(Vector3(0f,0f,-1f)),null)
        }
        val pointerSource=host.workspace.inputSource==WorkspaceInputSource.POINTER
        updateControlHover(if(pointerSource)approachMouse else if(gazeInteractionEnabled)gaze else null,
            if(pointerSource)head.latestData?.hmdPose?.position else eye?.position,
            if(pointerSource)WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
        windows.values.toList().forEach {it.tick(time);if(panels.ownerGeometries[it.id]!=it.contentGeometry)panels.ownerGeometries[it.id]=it.contentGeometry}
        modelApplications.tick(time)
        ModelRenderTrace.counter("ss.chrome.animating",windows.values.count {it.chromeProgress>0f && it.chromeProgress<1f}.toLong())
        panels.tick(time)
        updateDrawOrder(time)
        // Chrome is already mounted at its fixed size. Visibility is an ECS presentation value,
        // not an input to the SpatialView attachment composition/layout transaction.
        windows.values.filterNot {it.persistent}.forEach {window ->ModelChromePart.entries.forEach {part ->
            panelVisibility[chromeKey(window.id,part)]=window.placed && !window.minimized && window.chromeVisible
        }}
        hostRasters.values.forEach {it.bind(mounted[it.key]);it.syncPose()}
        syncDrawLeaves()
        hitPlanes.tick(head.latestData?.hmdPose?.position)
        uiInput.gaze(eye?.position?.let {owner.convertPositionFrom(it,null)},gaze)
        occlusion.tick(time,head.latestData?.hmdPose?.position)
        windows.values.toList().forEach {it.presentOcclusion()}
        hostRasters.values.toList().forEach {it.presentEffects()}
        if(!presentationReady) {
            val home=windows[MANAGEMENT_ID]
            val reason=when {
                placementPose()==null -> "hmd_sample"
                home==null || !home.placed || home.minimized || !home.root.enabled -> "home_placement"
                home.hostFrames<=0 -> "home_frame"
                bodyRaster(MANAGEMENT_ID)?.visible!=true -> "home_texture"
                else -> "ready"
            }
            if(presentationWaitReason!=reason) {presentationWaitReason=reason;reportPresentation(reason)}
            if(reason=="ready") {
                presentationReady=true
                host.workspace.markReady(this)
            }
        }
        prepareRendering()
    }
    private var preparationFailed=false
    private val canPrepareRendering: Boolean get()=active && !closed && presentationReady && acceptsInput &&
        !modelDragActive && controlPress==null && !guestPointerCaptured && !uiInput.hasCapture && !occlusion.animating && drawLayers.stack.incoming==null &&
        windows.values.none {it.hasPresentationMotion || it.chromeProgress>0f && it.chromeProgress<1f}
    private fun prepareRendering() {
        if(preparationFailed || !canPrepareRendering)return
        try {
            // One unit per existing display tick; never create a second timer or delay real rendering.
            if(resources.prepareControlStep() || hitPlanes.prepareStep() || occlusion.prepareStep())return
            if(occlusion.busy)return
            val mask=occlusion.preparationMask?:return
            for(raster in hostRasters.values)if(raster.prepareStep(mask))return
        } catch(error: Exception) {
            preparationFailed=true
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "render_preparation",result="disabled",fields=mapOf("reason" to error.javaClass.simpleName))
        }
    }
    private fun reportPresentation(step: String) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            com.zkwz.spatialstudio.diagnostics.Events.WORKSPACE_PRESENTATION,result=step)
    }
    fun mount(attachments: SpatialViewAttachments,chromeSize: androidx.compose.ui.unit.IntSize,dockSize: androidx.compose.ui.unit.IntSize) =
        ModelRenderTrace.section("ss.attachments.mount") {mountAttachments(attachments,chromeSize,dockSize)}
    private fun mountAttachments(attachments: SpatialViewAttachments,chromeSize: androidx.compose.ui.unit.IntSize,dockSize: androidx.compose.ui.unit.IntSize) {
        val content=content?:return
        // SDK update observes these values without invalidating the attachment declaration/composition.
        // Read every dependency on each update: no cached geometry may hide resize, popup or proxy changes.
        val windowLayouts=windows.values.map {ModelWindowLayout(it,it.geometry,it.minimized,it.contentGeometry,it.resizePhase)}
        val panelLayouts=panels.entries.values.sortedBy {it.order}.map {entry ->ModelPanelLayout(entry,entry.size,entry.alpha,
            windows[entry.owner]?.contentAlpha?:1f,entry.popup?.anchor?:androidx.compose.ui.unit.IntRect.Zero,
            entry.popup?.viewport?:androidx.compose.ui.unit.IntSize.Zero,entry.visualProgress)}
        val changed=mutableSetOf<Any>()
        val current=windowLayouts.filter {windows[it.window.id]===it.window}
        val visible=current.filter {!it.minimized && it.window.placed}
        val live=panelLayouts.map {it.entry.key}.toSet()+
            current.filter {it.window.hostContent!=null && !it.window.persistent}.map {"content-${it.window.id.raw}"}+
            visible.filter {!it.window.persistent}.flatMap {layout ->ModelChromePart.entries.map {chromeKey(layout.window.id,it)}}+DOCK_KEY
        mounted.keys.filter {it !in live}.toList().forEach {key ->
            hostRasters[key]?.bind(null)
            panelVisibility.remove(key)
            mountedParents.remove(key)
            panelOcclusion.remove(key)?.lease?.close()
            mounted.remove(key)?.let {e -> hostPanelOwners.remove(e);e.enabled=false;e.removeFromParent()}
        }
        for(layout in current) {
            val window=layout.window
            if(window.hostContent!=null && window.placed && !window.persistent) {
                val key="content-${window.id.raw}"
                attachments.entity(key)?.let { panel ->
                    if(mountPanel(key,panel,window.root,window.id))changed+=key
                    if(setPanelVisibility(key,!layout.minimized))changed+=key
                    val scale=fittedScale(panel,layout.contentGeometry.widthPx,layout.contentGeometry.heightPx,layout.contentGeometry.widthM)
                    val rasterHeight=layout.contentGeometry.widthM*layout.contentGeometry.heightPx/layout.contentGeometry.widthPx
                    if(setPanelTransform(panel,window.contentOffset,
                        Vector3(scale.x,scale.y*layout.contentGeometry.heightM/rasterHeight,scale.z))) {
                        changed+=key;invalidateMasks()
                    }
                }
            }
            if(layout.minimized || !window.placed || window.persistent)continue
            for(part in ModelChromePart.entries) {
                val key=chromeKey(window.id,part)
                val partWidth=chromeSize.width*part.widthDp/ModelWindowChrome.WIDTH_DP
                attachments.entity(key)?.let {panel ->
                    if(mountPanel(key,panel,window.root,window.id))changed+=key
                    if(setPanelVisibility(key,androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {window.chromeVisible}))changed+=key
                    val position=Vector3(ModelWindowChrome.WIDTH_M*part.offsetDp/ModelWindowChrome.WIDTH_DP,-layout.geometry.heightM/2-ModelWindowChrome.GAP_M,.008f)
                    if(setPanelTransform(panel,position,fittedScale(panel,partWidth,chromeSize.height,
                        ModelWindowChrome.WIDTH_M*part.widthDp/ModelWindowChrome.WIDTH_DP))) {
                        changed+=key;invalidateMasks()
                    }
                    val local=content.convertSize(Vector3(partWidth.toFloat(),chromeSize.height.toFloat(),0f),ViewCoordinateSpace.Local,owner)
                    val visual=window.chromeOcclusions.getValue(part)
                    if(panelOcclusion[key]?.entity!==panel) {
                        panelOcclusion.remove(key)?.lease?.close()
                        val g=ModelGeometry(partWidth,chromeSize.height,1,abs(local.x),abs(local.y))
                        val lease=occlusion.register(key,window.id,window.id,panel,{g},
                            {panelVisible(key) && window.placed && !window.minimized && window.root.enabled},visual)
                        panelOcclusion[key]=PanelOcclusion(panel,visual,lease)
                    }
                }
            }
        }
        attachments.entity(DOCK_KEY)?.let {panel ->
            windows[DOCK_ID]?.let {dock ->
                if(mountPanel(DOCK_KEY,panel,dock.root,DOCK_ID))changed+=DOCK_KEY
                if(setPanelTransform(panel,Vector3.ZERO,fittedScale(panel,dockSize.width,dockSize.height,dock.geometry.widthM))) {
                    changed+=DOCK_KEY;invalidateMasks()
                }
                if(setPanelVisibility(DOCK_KEY,dock.placed && dock.root.enabled))changed+=DOCK_KEY
            }
        }
        for(layout in panelLayouts) {
            val entry=layout.entry
            if(panels.entries[entry.key]!==entry)continue
            val parent=entry.owner?.let {windows[it]?.root}?:owner
            val window=entry.owner?.let {windows[it]}
            if(entry.owner!=null && window==null)continue
            val panel=attachments.entity(entry.key)?:continue
            if(mountPanel(entry.key,panel,parent,entry.owner))changed+=entry.key
            if(layout.size.width<=0 || layout.size.height<=0) {
                if(setPanelVisibility(entry.key,false))changed+=entry.key
                continue
            }
            val meterPerPixel=window?.let {it.contentGeometry.widthM/it.contentGeometry.widthPx}?:.0005f
            val width=entry.widthM?: (layout.size.width*meterPerPixel)
            var baseScale=fittedScale(panel,layout.size.width,layout.size.height,width)
            var visible=window?.minimized!=true && window?.placed!=false && layout.alpha*layout.ownerAlpha>0f
            val height=width*layout.size.height/layout.size.width
            val parentWidth=window?.geometry?.widthM?:1.15f
            val parentHeight=window?.geometry?.heightM?:.73f
            var p=when(entry.anchor) {
                ModelPanelAnchor.LEFT -> Vector3(-parentWidth/2-width/2-.025f,0f,.015f)
                ModelPanelAnchor.RIGHT -> Vector3(parentWidth/2+width/2+.025f,0f,.015f)
                ModelPanelAnchor.TOP -> Vector3(0f,parentHeight/2+height/2+.03f,.015f)
                ModelPanelAnchor.BOTTOM -> Vector3(0f,-parentHeight/2-height/2-.12f,.015f)
                ModelPanelAnchor.CENTER -> Vector3(0f,0f,.025f+panels.entries.values.count {it.owner==entry.owner && it.modal && !it.retiring && it.order<entry.order}*.008f)
            }
            entry.placement?.let {place ->
                p=Vector3((place.anchor.x-.5f)*parentWidth+(.5f-place.alignment.x)*width+place.offsetPx.x*meterPerPixel,
                    (.5f-place.anchor.y)*parentHeight+(place.alignment.y-.5f)*height-place.offsetPx.y*meterPerPixel,
                    .015f+place.offsetPx.z*meterPerPixel)
            }
            var sourceRotation: com.pico.spatial.core.math.Quat?=null
            entry.popup?.let {popup ->
                val viewport=layout.popupViewport
                if(viewport.width<=0 || viewport.height<=0) {visible=false;return@let}
                val source=mounted[popup.sourceKey?:"content-${entry.owner?.raw}"]
                if(source==null) {visible=false;return@let}
                var top=popup.provider.calculatePosition(layout.popupAnchor,viewport,popup.direction,layout.size)
                if(popup.clipping)top=androidx.compose.ui.unit.IntOffset(
                    top.x.coerceIn(0,(viewport.width-layout.size.width).coerceAtLeast(0)),
                    top.y.coerceIn(0,(viewport.height-layout.size.height).coerceAtLeast(0)))
                val unit=abs(content.convertSize(Vector3(1f,1f,0f),ViewCoordinateSpace.Local,owner).x)
                val local=Vector3((top.x+layout.size.width/2f-viewport.width/2f)*unit,
                    (viewport.height/2f-top.y-layout.size.height/2f)*unit,.015f)
                p=parent.convertPositionFrom(local,source)
                val a=parent.convertPositionFrom(Vector3.ZERO,source)
                val b=parent.convertPositionFrom(Vector3(layout.size.width*unit,0f,0f),source)-a
                val sourceWidth=kotlin.math.sqrt(b.x*b.x+b.y*b.y+b.z*b.z)
                baseScale=fittedScale(panel,layout.size.width,layout.size.height,sourceWidth)
                sourceRotation=source.convertRotationTo(com.pico.spatial.core.math.Quat(),parent)
            }
            val rotation=entry.placement?.rotation
            val quaternion=sourceRotation?:rotation?.toQuaternion()?:com.pico.spatial.core.math.Quat()
            if(rotation!=null) {
                val pivot=Vector3((rotation.pivot.x-.5f)*width,(.5f-rotation.pivot.y)*height,0f)
                p=p+pivot-quaternion.rotateVector(pivot)
            }
            val scale=entry.motion.initialScale+(1f-entry.motion.initialScale)*layout.visualProgress
            if(setPanelTransform(panel,p+Vector3(0f,-entry.motion.slideDp*entry.pixelsPerDp*meterPerPixel*(1f-layout.visualProgress),0f),
                baseScale*scale,quaternion)) {
                changed+=entry.key;invalidateMasks()
            }
            if(setPanelVisibility(entry.key,visible))changed+=entry.key
            val localSize=content.convertSize(Vector3(layout.size.width.toFloat(),layout.size.height.toFloat(),0f),ViewCoordinateSpace.Local,owner)
            val previousGeometry=entry.occlusionGeometry
            if(previousGeometry==null || previousGeometry.widthPx!=layout.size.width || previousGeometry.heightPx!=layout.size.height ||
                previousGeometry.widthM!=abs(localSize.x) || previousGeometry.heightM!=abs(localSize.y)) {
                invalidateMasks()
                entry.occlusionGeometry=ModelGeometry(layout.size.width,layout.size.height,(previousGeometry?.revision?:0)+1,
                    abs(localSize.x).coerceAtLeast(.0001f),abs(localSize.y).coerceAtLeast(.0001f))
            }
            val registration=panelOcclusion[entry.key]
            if(registration?.entity!==panel || registration?.visual!==entry.occlusion) {
                registration?.lease?.close()
                val lease=occlusion.register(entry.key,entry.owner?:entry.key,entry.parentKey?:entry.owner,panel,
                    {checkNotNull(entry.occlusionGeometry)},
                    {panelVisible(entry.key) && !entry.retiring && entry.alpha>.15f && entry.owner?.let {windows[it]?.let {w -> !w.minimized && w.root.enabled && w.contentInteractive}}!=false},entry.occlusion)
                panelOcclusion[entry.key]=PanelOcclusion(panel,entry.occlusion,lease)
            }
        }
        changed.forEach {hostRasters[it]?.syncPose()}
        ModelRenderTrace.counter("ss.attachments.changed",changed.size.toLong())
    }
    private fun mountPanel(key: Any,panel: Entity,parent: Entity,window: WindowId?): Boolean {
        var changed=false
        if(mounted[key]!==panel) {
            mounted.remove(key)?.let {old ->hostPanelOwners.remove(old);old.enabled=false;old.removeFromParent()}
            mounted[key]=panel
            changed=true
        }
        if(window==null)hostPanelOwners.remove(panel)
        else if(hostPanelOwners[panel]!=window){hostPanelOwners[panel]=window;changed=true}
        if(changed || mountedParents[key]!==parent) {
            parent.addChild(panel);mountedParents[key]=parent;changed=true
        }
        hostRasters[key]?.bind(panel)
        // The SDK proxy retains measurement/recording; only Stage hit planes participate in native picking.
        if(panel.enabled){panel.enabled=false;changed=true}
        return changed
    }
    private fun fittedScale(entity: Entity,widthPx: Int,heightPx: Int,widthM: Float): Vector3 {
        val actual=abs(checkNotNull(content).convertSize(Vector3(widthPx.toFloat(),heightPx.toFloat(),0f),ViewCoordinateSpace.Local,owner).x)
        return if(actual>.00001f)Vector3(widthM/actual) else entity.components.get<TransformComponent>()!!.scaleVector
    }
    private fun setPanelVisibility(key: Any,value: Boolean): Boolean {
        if(panelVisibility[key]==value)return false
        panelVisibility[key]=value
        return true
    }
    private fun setPanelTransform(entity: Entity,position: Vector3,scale: Vector3,
        rotation: com.pico.spatial.core.math.Quat?=null): Boolean {
        val transform=entity.components.get<TransformComponent>()!!
        var changed=false
        if(transform.position!=position){transform.position=position;changed=true}
        if(transform.scaleVector!=scale){transform.scaleVector=scale;changed=true}
        if(rotation!=null && transform.quaternion!=rotation){transform.quaternion=rotation;changed=true}
        return changed
    }
    fun detachPanels(id: WindowId) {
        mounted.keys.filter { key -> mounted[key]?.let {hostPanelOwners[it]}==id }.toList().forEach {key ->
            hostRasters[key]?.bind(null)
            panelVisibility.remove(key)
            mountedParents.remove(key)
            panelOcclusion.remove(key)?.lease?.close()
            mounted.remove(key)?.let {panel ->hostPanelOwners.remove(panel);panel.enabled=false;panel.removeFromParent()}
        }
    }
    override fun close() {
        if(closed)return
        closed=true
        modelApplications.dispose()
        controlHover.clear();controlHoverActive=false
        inputModeObserver.close()
        uiInput.close();releaseButtons();cancelDrag();activate(null);ime.close()
        hostRasters.values.toList().forEach {it.close()};hostRasters.clear()
        mounted.values.toList().forEach {panel ->panel.enabled=false;panel.removeFromParent()}
        panelOcclusion.values.forEach {it.lease.close()};panelOcclusion.clear()
        initialManagement=null
        mounted.clear();mountedParents.clear();hostPanelOwners.clear();panelVisibility.clear()
        windows.values.toList().forEach {it.close()};windows.clear();hitPlanes.close();occlusion.clear();panels.entries.clear();panels.ownerGeometries.clear()
        binding?.close();stopEyeTracking();stopHeadTracking();backdrop?.close();backdrop=null;owner.destroy();resources.close();content=null
    }
    companion object {
        const val EYE_PERMISSION="com.picovr.permission.EYE_TRACKING"
        val MANAGEMENT_ID=WindowId("workspace-management")
        val DOCK_ID=WindowId("workspace-recovery")
        const val DOCK_KEY="workspace-window-list"
    }
}
