package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

internal enum class ModelControl { CONTENT, DRAG, RESIZE_LEFT, RESIZE_RIGHT }
internal data class ModelHit(val window: ModelWindow, val control: ModelControl)

/** One scene-owned resource pool; instance transforms and hit shapes remain independent. */
internal class ModelResources : AutoCloseable {
    val surfaceMesh=ModelRenderTrace.section("ss.surface.mesh_create") {MeshResource.createPlane(1f,1f).also {it.toGlobal()}}
    val previewMesh=MeshResource.createPlane(1f,1f,.012f).also {it.toGlobal()}
    val previewMaterial=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.48f,.50f,.53f,1f));setCullingMode(MaterialCullingMode.NONE)
        setOpacity(.58f);setDepthWrite(false);setDepthTest(false);toGlobal()
    }
    val controlHandleMesh=ModelRenderTrace.section("ss.control.mesh_create") {
        MeshResource.createPlane(ModelControlDimensions.HANDLE_WIDTH_M,ModelControlDimensions.HANDLE_HEIGHT_M).also {it.toGlobal()}
    }
    val controlCornerMesh=ModelRenderTrace.section("ss.control.mesh_create") {
        MeshResource.createPlane(ModelControlDimensions.CORNER_SIZE_M,ModelControlDimensions.CORNER_SIZE_M).also {it.toGlobal()}
    }
    private val cursorTexture=android.graphics.Bitmap.createBitmap(32,48,android.graphics.Bitmap.Config.ARGB_8888).let {bitmap ->
        val path=android.graphics.Path().apply {moveTo(3f,3f);lineTo(3f,36f);lineTo(11f,29f);lineTo(18f,44f);lineTo(24f,41f);lineTo(17f,27f);lineTo(29f,27f);close()}
        val canvas=android.graphics.Canvas(bitmap)
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color=android.graphics.Color.BLACK;paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=3f;canvas.drawPath(path,paint)
        paint.color=android.graphics.Color.WHITE;paint.style=android.graphics.Paint.Style.FILL;canvas.drawPath(path,paint)
        TextureResource.create(bitmap).also {it.toGlobal()}
    }
    val cursorMesh=MeshResource.createPlane(.022f,.033f).also {it.toGlobal()}
    val cursorMaterial=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColorTexture(cursorTexture);setCullingMode(MaterialCullingMode.NONE);setDepthTest(false);setDepthWrite(false);toGlobal()
    }
    private val spareControls=ArrayDeque<ModelControlTarget>()
    val spareControlCount get()=spareControls.size
    fun prepareControlStep(): Boolean {
        if(spareControls.size>=3)return false
        spareControls.addLast(ModelControlTarget())
        return true
    }
    fun takeControlTarget()=if(spareControls.isEmpty())ModelControlTarget() else spareControls.removeFirst()
    override fun close() {spareControls.forEach {it.close()};spareControls.clear();surfaceMesh.close();previewMesh.close();previewMaterial.close();controlHandleMesh.close();controlCornerMesh.close();cursorMaterial.close();cursorTexture.close();cursorMesh.close()}
}

internal class ModelWindow(
    val id: WindowId,
    val scene: ImmersiveScene,
    var sizing: LinuxWindowSizing,
    val slot: Int,
    val hostContent: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    val persistent: Boolean = false,
    initialWidthM: Float? = null,
) : AutoCloseable {
    val root = Entity()
    val plane = Entity()
    private val bodyVisual=Entity()
    private val handle = Entity()
    internal val dragHandleEntity get()=handle
    private val handleLeaf=Entity()
    private data class Corner(val entity: Entity,val visual: Entity,val side: Int,val control: ModelControl,val occlusion: ModelOcclusionVisual=ModelOcclusionVisual(),var scale: Float=1f,var reveal: Float=0f,var near: Boolean=false,var appliedAlpha: Float=-1f,var gpuVisual: ModelControlVisual?=null)
    private val corners = mutableListOf<Corner>()
    private val sink get() = scene.sink
    private val savedPlacement=scene.host.workspace.placements[id]?.takeIf {slot>=0 || persistent || scene.host.workspace.isEnvironmentRecreating}
    private val pixelsPerMeter=savedPlacement?.pixelsPerMeter?:initialWidthM?.let {sizing.width/it}?:scene.defaultPixelsPerMeter()
    private val distanceScale=ModelDistanceScale(savedPlacement?.referenceDistance)
    private var visualScale=savedPlacement?.visualScale?:1f
    private var initialDistanceChecked=false
    var geometry by androidx.compose.runtime.mutableStateOf(ModelGeometry(sizing.width, sizing.height, 1))
        private set
    /** Buffer geometry remains frozen while the lightweight outer geometry follows the pointer. */
    var contentGeometry by androidx.compose.runtime.mutableStateOf(geometry)
        private set
    var contentAlpha by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set
    var hostDensityScale by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set
    var resizePhase by androidx.compose.runtime.mutableStateOf(ModelResizeMotion.Phase.IDLE)
        private set
    val resizeMotion = ModelResizeMotion()
    internal var firstContentFrame=false; private set
    var placed by androidx.compose.runtime.mutableStateOf(savedPlacement!=null); private set
    val contentInteractive get() = placed && !minimized && !resizeMotion.busy && pendingTarget==null && (hostContent!=null || firstContentFrame)
    val canResize get() = placed && !sizing.isFullyFixed && resizeMotion.canBegin && pendingTarget==null && (hostContent!=null || firstContentFrame)
    private class Target(val texture: SurfaceRenderTexture, val surface: Surface, val material: VideoMaterial,
        val geometry: ModelGeometry) : AutoCloseable {
        override fun close() { surface.release(); texture.close(); material.close() }
    }
    private var activeTarget: Target? = null
    private var pendingTarget: Target? = null
    private val retired = mutableListOf<Pair<Target, Long>>()
    private var frameNumber = 0L
    var targetsCreated = 0; private set
    internal var hostDrawWidth=0
    internal var hostDrawHeight=0
    internal var hostBodyInitializations=0
    internal var hostFrames=0
    private var hostConfirmedRevision=-1L
    internal var hostUiView: android.view.View?=null
    internal var captureHostLayer: (suspend () -> android.graphics.Bitmap)?=null
    internal val resizeControlsVisible get()=corners.count {it.entity.enabled}
    private var pendingTicket = 0L
    private var pausedAt: Long? = null
    private var frameWhilePaused=false
    private val preview = Entity()
    private val contentOpacity = OpacityControllerComponent(1f)
    private val familyOpacity = OpacityControllerComponent(1f)
    private val previewOpacity = OpacityControllerComponent(0f)
    var minimized by androidx.compose.runtime.mutableStateOf(false)
        private set
    val occlusion=ModelOcclusionVisual()
    private var occlusionLease: AutoCloseable?=null
    private val controlLeases=mutableListOf<AutoCloseable>()
    private val hitLeases=mutableListOf<AutoCloseable>()
    private val handleOcclusion=ModelOcclusionVisual()
    private var handleVisual: ModelControlVisual?=null
    val chromeOcclusions=ModelChromePart.entries.associateWith {ModelOcclusionVisual()}
    var pinned by androidx.compose.runtime.mutableStateOf(scene.host.workspace.placements[id]?.pinned==true)
        private set
    var chromeProgress by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    private val chromeMotion=ModelChromeMotion()
    // Composition needs membership changes, not every intermediate opacity sample.
    private val chromeVisibility=androidx.compose.runtime.derivedStateOf {chromeProgress>0f}
    val chromeVisible get()=chromeVisibility.value
    private val titleDragReady get()=scene.hostRasters[scene.chromeKey(id,ModelChromePart.TITLE)]?.visible==true
    private var chromeNear=false
    private var chromeGazeNear=false
    private var chromeHeldByGaze=false
    private var chromeLastNear=0L
    var chromePressed=false
        internal set
    private var sentMask: ModelFeatherMask?=null
    private var sentPreviousMask: ModelFeatherMask?=null
    private var sentMaskBlend=-1f
    private var maskSent=false
    private var appliedHandleAlpha=-1f
    private var appliedContentAlpha=-1f
        private var closed = false
    private var gesturePlane: ModelGesturePlane? = null
    private var mouseDragging=false
    private var draggingCollapsedHandle=false
    fun isCollapsedHandle(entity: Entity?)=entity===handle && chromeProgress==0f
    private var mouseSample: Vector3?=null
    private var mouseSamplePending=false
    private var mouseSampleMillis=0L
    private var mouseVelocity: ModelMouseDragVelocity?=null
    private var mouseReleaseMillis: Long?=null
    private var spatialDrag: ModelSpatialDrag?=null
    internal val hasPresentationMotion get()=dragging || spatialDrag!=null || resizeMotion.busy
    private var presentationTime: Long?=null
    private var presentationDelta=0f
    private val cursor=Entity()
    private var resizeStart: Pair<ModelGeometry, Vector3>? = null
    private var resizeDelta = Vector3.ZERO
    private var resizeSide = 1
    private var proposed: Pair<Int, Int>? = null
    private var finalRequested = false
    private var queuedSizing: LinuxWindowSizing? = null
    private var hoveredControl: ModelControl?=null
    fun isControlHovered(control: ModelControl)=hoveredControl==control
    private var handleScale=1f
    private var controlTime=0L
    private val drawLeases=mutableListOf<AutoCloseable>()
    var dragging = false
        private set
    val contentOffset get() = if (!resizeMotion.busy) Vector3.ZERO else
        Vector3(resizeSide * (contentGeometry.widthM - geometry.widthM) / 2,
            (geometry.heightM - contentGeometry.heightM) / 2, 0f)

    init {
        scene.owner.addChild(root)
        root.components.set(familyOpacity)
        root.addChild(plane)
        plane.addChild(bodyVisual)
        root.addChild(handle)
        handle.addChild(handleLeaf)
        root.addChild(preview)
        root.addChild(cursor)
        root.components.get<TransformComponent>()!!.scaleVector=Vector3(visualScale)
        cursor.components.set(ModelComponent(scene.resources.cursorMesh,scene.resources.cursorMaterial))
        cursor.enabled=false
        plane.components.set(contentOpacity)
        preview.components.set(ModelComponent(scene.resources.previewMesh, scene.resources.previewMaterial))
        preview.components.set(previewOpacity)
        preview.enabled = false
        handleVisual=ModelControlVisual(scene.occlusion.controlExecutor,handleLeaf,scene.resources.controlHandleMesh,scene.resources.takeControlTarget(),ModelContours.handle,android.graphics.Color.argb(170,221,225,229))
        handleLeaf.components.set(OpacityControllerComponent(1f))
        interactive(handle,ModelControl.DRAG)
        // The same L contours feed both the small GPU visual and the group mask.
        for (side in listOf(-1,1)) {
            val control=if(side<0) ModelControl.RESIZE_LEFT else ModelControl.RESIZE_RIGHT
            val target=Entity();root.addChild(target)
            val visual=Entity();target.addChild(visual)
            visual.components.set(OpacityControllerComponent(0f))
            val pivot=Vector3(-side*CORNER_CENTER,CORNER_CENTER,0f)
            visual.components.get<TransformComponent>()!!.position=pivot
            interactive(target,control)
            corners+=Corner(target,visual,side,control)
            corners.last().gpuVisual=ModelControlVisual(scene.occlusion.controlExecutor,visual,scene.resources.controlCornerMesh,scene.resources.takeControlTarget(),ModelContours.corner(side),android.graphics.Color.rgb(158,184,224))
        }
        savedPlacement?.let {saved ->
            root.components.get<TransformComponent>()!!.apply {position=saved.position;eulerAngles=saved.rotation}
        }
        layout()
        (listOf(bodyVisual,handleLeaf,preview,cursor)+corners.map {it.visual}).forEach {entity ->
            drawLeases+=scene.drawLayers.register(entity,id,{
                when(entity) {
                    bodyVisual ->if(hostContent==null && firstContentFrame)ModelGeometry(contentGeometry.widthPx,contentGeometry.heightPx,1,1f,1f) else null
                    handleLeaf ->if(chromeProgress<1f || !titleDragReady)ModelGeometry(64,64,1,ModelControlDimensions.HANDLE_WIDTH_M,ModelControlDimensions.HANDLE_HEIGHT_M) else null
                    preview ->if(preview.enabled)geometry else null
                    cursor ->if(cursor.enabled)ModelGeometry(32,48,1,.022f,.033f) else null
                    else ->corners.firstOrNull {it.visual===entity && it.reveal>0f}?.let {ModelGeometry(64,64,1,CORNER_HIT_SIZE,CORNER_HIT_SIZE)}
                }
            }) {if(entity===bodyVisual)0L else if(entity===cursor)3_000_000L else if(entity===preview)2_000_000L else 2L}
        }
        root.enabled=placed
    }

    fun start() {
        sizing=normalizedSizing(sizing)
        geometry=ModelGeometry(sizing.width,sizing.height,geometry.revision+1,sizing.width/pixelsPerMeter)
        contentGeometry=if(hostContent==null)geometry else hostGeometry(geometry)
        if(hostContent==null) {
            activeTarget=createTarget(geometry)
            bindVisual(checkNotNull(activeTarget))
            attachTarget(checkNotNull(activeTarget))
        }
        occlusionLease=scene.occlusion.register(id,id,null,root,{geometry},
            {!closed && !minimized && !resizeMotion.busy && root.enabled && (hostContent!=null || firstContentFrame)},occlusion,nativeMask=hostContent==null)
        scene.occlusion.setPinned(id,pinned)
        scene.targets[root]=ModelHit(this,ModelControl.CONTENT)
        hitLeases+=scene.hitPlanes.register(id,id,root,{geometry},
            {!closed && placed && !minimized && root.enabled && (hostContent==null || scene.bodyRaster(id)?.visible==true || resizeMotion.busy)})
        hitLeases+=scene.hitPlanes.register("hit-handle-${id.raw}",id,handle,
            {ModelGeometry(64,64,1,if(chromeVisible)ModelWindowChrome.TITLE_WIDTH_M else .13f,if(chromeVisible)ModelWindowChrome.HEIGHT_M else .032f)},
            {!closed && placed && !minimized && root.enabled && handle.enabled},{2})
        corners.forEach {corner ->
            hitLeases+=scene.hitPlanes.register("hit-corner-${corner.side}-${id.raw}",id,corner.entity,
                {ModelGeometry(64,64,1,CORNER_HIT_SIZE,CORNER_HIT_SIZE)},
                {!closed && placed && !minimized && root.enabled && canResize && corner.entity.enabled &&
                    (!scene.controlHoverActive || corner.near || dragging && resizeSide==corner.side)},{2},
                center=Vector3(-corner.side*CORNER_CENTER,CORNER_CENTER,0f))
        }
        fun control(key: Any,entity: Entity,width: Float,height: Float,visual: ModelOcclusionVisual,contours: List<List<Pair<Float,Float>>>,visible: ()->Boolean = {true}) {
            controlLeases+=scene.occlusion.register(key,id,id,entity,{ModelGeometry(64,64,1,width,height)},
                {!closed && placed && !minimized && root.enabled && entity.enabled && visible()},visual,contours=contours)
        }
        control("handle-${id.raw}",handleLeaf,ModelControlDimensions.HANDLE_WIDTH_M,ModelControlDimensions.HANDLE_HEIGHT_M,handleOcclusion,ModelContours.handle) {chromeProgress<1f || !titleDragReady}
        corners.forEach {control("corner-${it.side}-${id.raw}",it.visual,CORNER_HIT_SIZE,CORNER_HIT_SIZE,it.occlusion,ModelContours.corner(it.side)) {it.reveal>0f}}
        updateContentHit()
        plane.enabled=hostContent!=null
        updatePreview()
        layout()
        if(!persistent && scene.host.workspace.placements[id]?.minimized==true)minimize(true)
        if(slot>=0 && !placed)placeInFrontOfViewer()
    }

    private fun interactive(e: Entity, control: ModelControl) {
        e.components.set(InteractableComponent())
        // All control feedback belongs to the scene-selected visual, never an independent native hover.
        scene.targets[e]=ModelHit(this,control)
    }
    private fun layout() {
        handle.components.get<TransformComponent>()!!.position=Vector3(0f,-geometry.heightM/2-ModelWindowChrome.GAP_M,.010f)
        for (corner in corners) {
            // Invisible corners retain a small discoverable hit plane.
            corner.entity.enabled=!sizing.isFullyFixed
            corner.entity.components.get<TransformComponent>()!!.position=Vector3(corner.side*(geometry.widthM/2+.012f),-geometry.heightM/2-.012f,.004f)
        }
    }
    /** Project approach rays onto this window; proximity must not depend on a nearer plane's Z. */
    fun controlSample(point: Vector3,source: Vector3): ModelControlHover.Sample? {
        if(closed || minimized || !placed || !root.enabled || scene.panels.modal(id))return null
        val origin=root.convertPositionFrom(source,null)
        val ray=root.convertPositionFrom(point,scene.owner)-origin
        if(!ray.x.isFinite() || !ray.y.isFinite() || !ray.z.isFinite() || abs(ray.z)<.00001f)return null
        val t=-origin.z/ray.z
        if(!t.isFinite() || t<=0f)return null
        val local=origin+ray*t
        val distance=(local-origin).let {sqrt(it.x*it.x+it.y*it.y+it.z*it.z)}
        if(!distance.isFinite() || distance<.00001f)return null
        val handlePoint=handle.components.get<TransformComponent>()!!.position
        val controls=buildList {
            val d=local-handlePoint
            val width=if(chromeVisible)ModelWindowChrome.WIDTH_M else .13f
            val height=if(chromeVisible)ModelWindowChrome.HEIGHT_M else .032f
            if(!persistent && abs(d.x)<=width/2+.025f && abs(d.y)<=height/2+.025f)
                add(ModelControlHover.Candidate(id,ModelControl.DRAG,(d.x*d.x+d.y*d.y)/(distance*distance)))
            for(corner in corners) {
                val center=corner.entity.components.get<TransformComponent>()!!.position+Vector3(-corner.side*CORNER_CENTER,CORNER_CENTER,0f)
                val delta=local-center
                if(corner.entity.enabled && canResize && abs(delta.x)<=CORNER_HIT_SIZE/2+.03f && abs(delta.y)<=CORNER_HIT_SIZE/2+.03f)
                    add(ModelControlHover.Candidate(id,corner.control,(delta.x*delta.x+delta.y*delta.y)/(distance*distance)))
            }
        }
        val dx=(abs(local.x)-geometry.widthM/2).coerceAtLeast(0f)
        val dy=(abs(local.y)-geometry.heightM/2).coerceAtLeast(0f)
        return ModelControlHover.Sample(id,(dx*dx+dy*dy)/(distance*distance),max(dx,dy)<=.18f,controls)
    }
    fun hoverControl(control: ModelControl?,gaze: Boolean) {
        chromeNear=control==ModelControl.DRAG
        chromeGazeNear=chromeNear && gaze
        hoveredControl=control
        for(corner in corners) {
            corner.near=control==corner.control
            // Clear the old visual in this frame, including its fade tail, before revealing another.
            if(!corner.near && !(dragging && resizeStart!=null && resizeSide==corner.side)) {
                if(corner.reveal>0f)scene.invalidateMasks()
                corner.reveal=0f;corner.scale=1f
            }
        }
    }
    private fun animateControls(now: Long) {
        val dt=if(controlTime==0L)0f else ((now-controlTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        controlTime=now
        val wasVisible=chromeVisible
        val holdingChrome=chromePressed || dragging && resizeStart==null || scene.uiInput.capturesChrome(id)
        if(chromeNear || holdingChrome) {
            chromeLastNear=now
            chromeHeldByGaze=chromeNear && chromeGazeNear && !holdingChrome
        }
        val expanded=!persistent && !minimized && !draggingCollapsedHandle && (chromeNear || holdingChrome || chromeLastNear!=0L && now-chromeLastNear<550_000_000L)
        chromeProgress=chromeMotion.update(expanded,now,holdingChrome)
        if(wasVisible!=chromeVisible)scene.invalidateMasks()
        val selected=if(dragging)if(resizeStart==null)ModelControl.DRAG else if(resizeSide<0)ModelControl.RESIZE_LEFT else ModelControl.RESIZE_RIGHT else hoveredControl
        fun next(value: Float,active: Boolean)=value+((if(active)1.12f else 1f)-value)*(1f-exp(-dt/if(active).055f else .09f))
        handleScale=if(chromeVisible)1f else next(handleScale,selected==ModelControl.DRAG)
        handleLeaf.components.get<TransformComponent>()!!.scaleVector=Vector3(handleScale)
        for(corner in corners) {
            val reveal=corner.near || dragging && selected==corner.control
            val target=if(reveal)1f else 0f
            val wasVisible=corner.reveal>0f
            corner.reveal+=(target-corner.reveal)*(1f-exp(-dt/if(reveal).085f else .14f))
            if(abs(corner.reveal-target)<.001f)corner.reveal=target
            if(wasVisible!=(corner.reveal>0f))scene.invalidateMasks()
            corner.scale=next(corner.scale,selected==corner.control)
            corner.visual.components.get<TransformComponent>()!!.scaleVector=Vector3(corner.scale)
        }
    }
    fun resize(value: LinuxWindowSizing): Boolean {
        if (closed) return false
        val normalized=normalizedSizing(value)
        // Accept and coalesce external requests; only the resize transaction may commit while hidden.
        if((resizeMotion.busy && !finalRequested) || pendingTarget!=null) {
            queuedSizing=normalized
            sizing=sizing.copy(minWidth=normalized.minWidth,minHeight=normalized.minHeight,maxWidth=normalized.maxWidth,maxHeight=normalized.maxHeight)
            return true
        }
        if(finalRequested)queuedSizing=null
        sizing=normalized
        val next=ModelGeometry(sizing.width,sizing.height,geometry.revision+1,sizing.width/pixelsPerMeter)
        geometry=next
        if(hostContent!=null)contentGeometry=hostGeometry(next)
        else if(activeTarget?.geometry?.let {it.widthPx!=next.widthPx || it.heightPx!=next.heightPx}!=false) {
            if(pendingTarget!=null)return false
            val target=createTarget(next)
            pendingTarget=target
            attachTarget(target)
        }
        updateContentHit();layout();scene.invalidateMasks()
        return true
    }
    private fun normalizedSizing(value: LinuxWindowSizing): LinuxWindowSizing {
        val normalized=value.normalized()
        if(hostContent==null)return normalized
        // The SDK clamps attachments to 2048dp; never wait for a larger impossible content frame.
        val maximum=(MAX_HOST_PANEL_DP*scene.activity.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        val minWidth=minOf(normalized.minWidth,maximum);val minHeight=minOf(normalized.minHeight,maximum)
        val maxWidth=minOf(normalized.maxWidth,maximum);val maxHeight=minOf(normalized.maxHeight,maximum)
        return normalized.copy(width=normalized.width.coerceIn(minWidth,maxWidth),height=normalized.height.coerceIn(minHeight,maxHeight),
            minWidth=minWidth,minHeight=minHeight,maxWidth=maxWidth,maxHeight=maxHeight)
    }
    private fun hostGeometry(value: ModelGeometry): ModelGeometry {
        val root=scene.activity.window.decorView
        val metrics=scene.activity.resources.displayMetrics
        val maxWidth=(root.width.takeIf {it>0}?:metrics.widthPixels).coerceAtLeast(1)
        val maxHeight=(root.height.takeIf {it>0}?:metrics.heightPixels).coerceAtLeast(1)
        val scale=minOf(1f,maxWidth.toFloat()/value.widthPx,maxHeight.toFloat()/value.heightPx)
        hostDensityScale=scale
        return ModelGeometry((value.widthPx*scale).toInt().coerceAtLeast(1),(value.heightPx*scale).toInt().coerceAtLeast(1),
            value.revision,value.widthM,value.heightM)
    }
    private fun createTarget(value: ModelGeometry): Target {
        targetsCreated++
        val texture=ModelRenderTrace.section("ss.window.texture_create") {SurfaceRenderTexture(value.widthPx,value.heightPx).also {it.toGlobal()}}
        val material=ModelRenderTrace.section("ss.window.material_create") {VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).also {it.toGlobal()}}
        // Workspace content is an overlay over scenery, for every family and every Surface generation.
        ModelRenderTrace.section("ss.window.material_bind") {material.bindSurfaceRenderTexture(texture);material.setDepthWrite(false);material.setDepthTest(false)}
        val surface=ModelRenderTrace.section("ss.window.surface_acquire") {checkNotNull(texture.acquireSurface())}
        return Target(texture,surface,material,value)
    }
    /** Only the visual child is normalized; input, resize offsets and occlusion stay in meters. */
    private fun bindVisual(target: Target) {
        bodyVisual.components.get<TransformComponent>()!!.scaleVector=Vector3(target.geometry.widthM,target.geometry.heightM,1f)
        bodyVisual.components.set(VideoComponent(scene.resources.surfaceMesh,target.material))
        scene.drawLayers.refresh(bodyVisual)
    }
    private fun attachTarget(target: Target) {
        sink.onSurfaceGone(id)
        scene.host.onLinuxSurfacePreparing(id,0,scene.revision(id))
        sink.onSurfaceReady(id,target.surface,target.geometry.widthPx,target.geometry.heightPx,8)
        scene.host.onLinuxSurfaceReady(id,0,scene.revision(id),target.geometry.widthPx,target.geometry.heightPx)
        sink.onSurfaceSizeChanged(id,target.geometry.widthPx,target.geometry.heightPx)
    }
    fun frameReady() {
        if(closed)return
        firstContentFrame=true
        val target=pendingTarget
        if(target==null) {
            plane.enabled=contentAlpha>0f
            updatePreview();layout();updateContentHit()
            return
        }
        pendingTarget=null
        activeTarget?.let {retired += it to (frameNumber+2)}
        activeTarget=target;contentGeometry=target.geometry
        bindVisual(target)
        plane.components.get<TransformComponent>()!!.position=contentOffset
        sentMask=null;maskSent=false;scene.invalidateMasks()
        revealFrame()
        updatePreview();layout();updateContentHit()
    }
    fun hostFrameReady(revision: Long,ticket: Long,width: Int,height: Int) {
        if(closed || ticket!=pendingTicket || revision!=contentGeometry.revision || width!=contentGeometry.widthPx || height!=contentGeometry.heightPx)return
        hostConfirmedRevision=revision
        hostFrames++
        revealFrame()
    }
    private fun revealFrame() {
        if(minimized)frameWhilePaused=true
        else resizeMotion.frame(pendingTicket,java.lang.System.nanoTime())
    }
    private fun updateContentHit() {
        // ModelHitPlanes owns the body collider on root, independently of the frozen content offset.
    }
    private fun updatePreview() {
        val loading=hostContent==null && !firstContentFrame
        preview.enabled=resizeMotion.busy || loading
        previewOpacity.opacity=if(loading)1f else 1f-contentAlpha
        // Keep the replacement above the faded producer, including producers with opaque depth/prepass state.
        preview.components.get<TransformComponent>()!!.apply {
            position=Vector3(0f,0f,.003f);scaleVector=Vector3(geometry.widthM,geometry.heightM,1f)
        }
    }
    fun presentOcclusion() {
        if(closed || minimized)return
        val alpha=contentAlpha*occlusion.alpha
        if(appliedContentAlpha!=alpha) {contentOpacity.opacity=alpha;appliedContentAlpha=alpha}
        handleVisual?.draw(handleOcclusion.mask,handleOcclusion.previousMask,handleOcclusion.maskBlend)
        val handleAlpha=handleOcclusion.alpha*(if(titleDragReady)1f-chromeProgress else 1f)
        if(handleAlpha!=appliedHandleAlpha) {
            appliedHandleAlpha=handleAlpha;handleLeaf.components.get<OpacityControllerComponent>()?.let {it.opacity=appliedHandleAlpha}
        }
        corners.forEach {corner ->
            corner.gpuVisual?.draw(corner.occlusion.mask,corner.occlusion.previousMask,corner.occlusion.maskBlend)
            val value=corner.occlusion.alpha*corner.reveal
            if(value!=corner.appliedAlpha){corner.appliedAlpha=value;corner.visual.components.get<OpacityControllerComponent>()?.let {it.opacity=value}}
        }
        if(hostContent!=null)return
        val enabled=!resizeMotion.busy && !minimized && firstContentFrame
        val mask=if(enabled)occlusion.mask else null
        val previous=if(enabled)occlusion.previousMask else null
        val blend=if(enabled)occlusion.maskBlend else 1f
        if(!maskSent || sentMask!==mask || sentPreviousMask!==previous) {
            sentMask=mask;sentPreviousMask=previous;sentMaskBlend=blend;maskSent=true
            sink.onFeatherContours(id,contentGeometry.widthPx,contentGeometry.heightPx,mask?.nativeSamples().orEmpty(),previous?.nativeSamples().orEmpty(),blend)
        } else if(sentMaskBlend!=blend) {
            sentMaskBlend=blend
            sink.onFeatherBlend(id,contentGeometry.widthPx,contentGeometry.heightPx,blend)
        }
    }
    fun minimize(value: Boolean) {
        if(persistent)return
        if(minimized==value)return
        minimized=value
        if(value) {
            scene.releaseInput(this);pauseMotion()
            pausedAt=java.lang.System.nanoTime();root.enabled=false
            if(hostContent==null)sink.onVisibility(id,0)
        } else {
            pausedAt?.let {resizeMotion.shiftTime(java.lang.System.nanoTime()-it)};pausedAt=null;root.enabled=true
            if(frameWhilePaused) {frameWhilePaused=false;revealFrame()}
            if(hostContent==null)sink.onVisibility(id,1)
        }
        updateContentHit();scene.invalidateMasks()
    }
    fun updatePinned(value: Boolean) {
        if(closed || persistent || pinned==value)return
        pinned=value;scene.occlusion.setPinned(id,value);scene.invalidateMasks()
    }
    fun begin(control: ModelControl,pointerStart: Vector3?=null,mouse: Boolean=false,hand: Vector3?=null,collapsedHandle: Boolean=false,inputTimeMillis: Long=android.os.SystemClock.uptimeMillis()): Boolean {
        if(dragging || scene.panels.modal(id) || (control!=ModelControl.DRAG && !canResize))return false
        val viewer=viewerPosition()
        if((mouse || control==ModelControl.DRAG) && (pointerStart==null || viewer==null))return false
        dragging=true
        draggingCollapsedHandle=control==ModelControl.DRAG && collapsedHandle
        resizeStart=if(control==ModelControl.DRAG)null else geometry to root.components.get<TransformComponent>()!!.position
        resizeDelta=Vector3.ZERO;proposed=null;finalRequested=false
        val transform=checkNotNull(root.components.get<TransformComponent>())
        gesturePlane=if(mouse && control!=ModelControl.DRAG && pointerStart!=null && viewer!=null)
            ModelGesturePlane(transform.position,transform.quaternion.rotateVector(Vector3(0f,0f,1f)),pointerStart,viewer)else null
        mouseDragging=mouse && control==ModelControl.DRAG
        mouseSample=if(mouseDragging)pointerStart else null
        mouseSamplePending=false
        mouseSampleMillis=inputTimeMillis
        mouseReleaseMillis=null
        spatialDrag=if(control==ModelControl.DRAG && pointerStart!=null)
            ModelSpatialDrag(transform.position,pointerStart,visualScale,if(mouse)null else depthSample(hand))else null
        mouseVelocity=spatialDrag?.takeIf {mouseDragging}?.let {ModelMouseDragVelocity(it,inputTimeMillis)}
        if(mouseDragging) {
            ModelRenderTrace.counter("ss.drag.mouse.cancel",0L)
            ModelRenderTrace.counter("ss.drag.mouse.follow_settled",0L)
            ModelRenderTrace.counter("ss.drag.inertia.stop",0L)
            ModelRenderTrace.counter("ss.drag.inertia.boundary_contacts",0L)
            ModelRenderTrace.counter("ss.drag.inertia.boundary_side",0L)
        }
        updateCursor()
        if(control!=ModelControl.DRAG) {
            resizeSide=if(control==ModelControl.RESIZE_LEFT)-1 else 1
            resizeMotion.begin(java.lang.System.nanoTime())
            resizePhase=resizeMotion.phase
            if(hostContent==null)sink.onFeatherMask(id,contentGeometry.widthPx,contentGeometry.heightPx,null)
            updateContentHit()
        }
        return true
    }
    fun drag(control: ModelControl, delta: Vector3,hand: Vector3?=null) {
        if(!dragging)return
        // raw() owns mouse samples; this SDK callback must not repeat conversion or mask invalidation.
        if(control==ModelControl.DRAG && mouseDragging)return
        val content=checkNotNull(scene.content)
        var parentDelta=content.convertPosition(delta,ViewCoordinateSpace.Local,scene.owner)-content.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,scene.owner)
        gesturePlane?.let {plane ->viewerPosition()?.let {viewer ->parentDelta=plane.move(parentDelta,viewer)}}
        if(control==ModelControl.DRAG) {
            // Mouse absolute samples are submitted by raw(); never add the SDK's same-packet delta.
            if(!mouseDragging)spatialDrag?.let {motion ->viewerPosition()?.let {
                motion.move(parentDelta,it,visualScale,presentationDelta,depthSample(hand))
                presentSpatialDrag(motion,it)
            }}
        } else {
            val start=resizeStart?:return
            resizeDelta+=root.convertPositionFrom(parentDelta,scene.owner)-root.convertPositionFrom(Vector3.ZERO,scene.owner)
            previewResize((start.first.widthPx+resizeSide*resizeDelta.x*pixelsPerMeter).toInt(),
                (start.first.heightPx-resizeDelta.y*pixelsPerMeter).toInt())
        }
        updateCursor()
        scene.invalidateMasks()
    }
    fun mousePoint(value: Vector3,timeMillis: Long,released: Boolean=false) {
        if(!dragging || !mouseDragging)return
        if(!value.x.isFinite() || !value.y.isFinite() || !value.z.isFinite())return
        if(timeMillis<mouseSampleMillis)return
        if(released) {mouseReleaseMillis=timeMillis;return}
        mouseSampleMillis=timeMillis
        val viewer=viewerPosition()?:return
        mouseVelocity?.sample(value,viewer,visualScale,timeMillis,presentationDelta)
        mouseSamplePending=true
        mouseSample=value
        ModelRenderTrace.counter("ss.drag.mouse.follow_settled",0L)
    }
    private fun presentMouseSample(followWeight: Float=.3f) {
        val motion=spatialDrag?:return
        val viewer=viewerPosition()?:return
        val sample=mouseSample?:return
        motion.point(sample,viewer,visualScale,presentationDelta,followWeight)
        mouseSamplePending=false
        if(motion.followSettled) {
            mouseVelocity?.reset(mouseSampleMillis)
            ModelRenderTrace.counter("ss.drag.mouse.follow_settled",1L)
        }
        presentSpatialDrag(motion,viewer)
    }
    fun dragDepth(delta: Float) {
        if(!dragging || !mouseDragging || resizeStart!=null || !delta.isFinite())return
        val motion=spatialDrag?:return
        val viewer=viewerPosition()?:return
        if(mouseSamplePending)presentMouseSample()
        motion.depth(delta,viewer)
        mouseVelocity?.reset(android.os.SystemClock.uptimeMillis())
        presentSpatialDrag(motion,viewer);updateCursor()
    }
    internal fun previewResize(width: Int,height: Int): Boolean {
        if(!dragging || resizeStart==null || width<=0 || height<=0)return false
        proposed=width.coerceIn(sizing.minWidth,sizing.maxWidth) to height.coerceIn(sizing.minHeight,sizing.maxHeight)
        return true
    }
    private fun previewLatest() {
        val size=proposed?:return
        proposed=null
        val start=resizeStart?:return
        geometry=ModelGeometry(size.first,size.second,geometry.revision+1,size.first/pixelsPerMeter)
        val local=Vector3(resizeSide*(geometry.widthM-start.first.widthM)/2,-(geometry.heightM-start.first.heightM)/2,0f)
        val shift=scene.owner.convertPositionFrom(local,root)-scene.owner.convertPositionFrom(Vector3.ZERO,root)
        root.components.get<TransformComponent>()!!.position=start.second+shift
        layout();scene.invalidateMasks()
    }
    /** Runs on each presentation frame, independently of the slower overlap policy. */
    fun tick(time: Long) {
        if(closed || minimized)return
        presentationDelta=presentationTime?.let {((time-it).coerceAtLeast(0)/1_000_000_000f)}?:0f
        presentationTime=time
        animateControls(time)
        val observer=viewerPosition()
        if(observer!=null) {
            val transform=root.components.get<TransformComponent>()!!
            val offset=transform.position-observer;val d=distance(transform.position,observer)
            if(!initialDistanceChecked && d>MAX_DRAG_DISTANCE_M && spatialDrag==null) {
                transform.position=observer+offset*(MAX_DRAG_DISTANCE_M/d)
                applyDistanceScale(observer);scene.invalidateMasks()
            }
            initialDistanceChecked=true
            distanceScale.capture(distance(transform.position,observer))
        }
        // Mouse packet cadence is independent of presentation: consume the latest absolute state once per frame.
        if(dragging && mouseDragging && presentationDelta>0f)presentMouseSample()
        spatialDrag?.let {motion ->
            if(!dragging && observer!=null) {
                val wasSettled=motion.settled
                val previousContacts=motion.boundaryContacts
                motion.tick(presentationDelta,observer);presentSpatialDrag(motion,observer)
                if(previousContacts!=motion.boundaryContacts) {
                    ModelRenderTrace.counter("ss.drag.inertia.boundary_contacts",motion.boundaryContacts.toLong())
                    ModelRenderTrace.counter("ss.drag.inertia.boundary_side",motion.lastBoundarySide.toLong())
                }
                ModelRenderTrace.counter("ss.drag.inertia.speed_mm_s",(motion.speedMetersPerSecond*1000f).toLong())
                if(!wasSettled && motion.settled)ModelRenderTrace.counter("ss.drag.inertia.stop",motion.stopReason.ordinal.toLong())
            }
            if(!dragging && motion.settled)spatialDrag=null
        }
        if(gesturePlane!=null || mouseDragging)updateCursor()
        if(!resizeMotion.busy && retired.isEmpty() && proposed==null && queuedSizing==null)return
        frameNumber++
        retired.filter {it.second<=frameNumber}.toList().forEach {it.first.close();retired.remove(it)}
        previewLatest()
        if(gesturePlane!=null || mouseDragging)updateCursor()
        val previous=resizeMotion.phase
        resizeMotion.advance(time)
        if(resizeMotion.needsCommit) {
            pendingTicket=resizeMotion.commit(time)
            finalRequested=true
            if(hostContent!=null) {
                if(sizing.width==geometry.widthPx && sizing.height==geometry.heightPx && hostConfirmedRevision==contentGeometry.revision)resizeMotion.frame(pendingTicket,time)
                else resize(sizing.copy(width=geometry.widthPx,height=geometry.heightPx))
            }
            else if(activeTarget?.geometry?.let {it.widthPx==geometry.widthPx && it.heightPx==geometry.heightPx}==true)resizeMotion.frame(pendingTicket,time)
            else scene.host.resizeWindow(id,geometry.widthPx,geometry.heightPx)
            finalRequested=false
        }
        resizePhase=resizeMotion.phase
        contentAlpha=resizeMotion.alpha
        plane.components.get<TransformComponent>()!!.position=contentOffset
        plane.enabled=contentAlpha>0f && (hostContent!=null || firstContentFrame)
        updatePreview()
        if(previous!=resizeMotion.phase) {layout();updateContentHit();scene.invalidateMasks()}
        if(!resizeMotion.busy && pendingTarget==null)queuedSizing?.let {next ->queuedSizing=null;resize(next)}
    }
    fun end() {
        if(!dragging)return
        if(resizeStart==null) {
            if(mouseDragging) {
                val releasedAt=mouseReleaseMillis?:android.os.SystemClock.uptimeMillis()
                // Commit a deferred real MOVE once. The terminal packet itself never advances onDragging.
                if(mouseSamplePending)presentMouseSample()
                val measured=mouseVelocity?.releaseVelocity()?:Vector3.ZERO
                val rawSpeed=sqrt(measured.x*measured.x+measured.y*measured.y+measured.z*measured.z)
                ModelRenderTrace.counter("ss.drag.mouse.release.raw_mm_s",(rawSpeed*1000f).toLong())
                ModelRenderTrace.counter("ss.drag.mouse.release.age_ms",mouseVelocity?.sampleAgeMillis(releasedAt)?:0L)
                spatialDrag?.release(measured)
                ModelRenderTrace.counter("ss.drag.mouse.release.used_mm_s",((spatialDrag?.speedMetersPerSecond?:0f)*1000f).toLong())
                ModelRenderTrace.counter("ss.drag.inertia.stop",spatialDrag?.stopReason?.ordinal?.toLong()?:0L)
            }else spatialDrag?.release()
        }else {previewLatest();resizeMotion.release()}
        dragging=false
        draggingCollapsedHandle=false
        gesturePlane=null;mouseDragging=false;mouseSample=null;mouseSamplePending=false;mouseVelocity=null;mouseReleaseMillis=null;cursor.enabled=false
        // The last pointer target is applied before releasing; rendering is still committed by tick.
    }
    fun cancel() {
        if(!dragging)return
        if(mouseDragging)ModelRenderTrace.counter("ss.drag.mouse.cancel",1L)
        mouseSamplePending=false
        spatialDrag?.cancel()
        resizeStart?.let {proposed=it.first.widthPx to it.first.heightPx}
        end()
    }
    fun clearGazeProximity() {
        if(chromeGazeNear || chromeHeldByGaze) {
            chromeNear=false;chromeLastNear=0L
            if(!dragging && !scene.uiInput.capturesChrome(id)) {chromeMotion.reset();chromeProgress=0f}
        }
        chromeGazeNear=false;chromeHeldByGaze=false
        hoveredControl=null;corners.forEach {it.near=false}
        scene.invalidateMasks()
    }
    fun pauseMotion() {chromeMotion.reset();spatialDrag=null;mouseSample=null;mouseSamplePending=false;mouseVelocity=null;mouseReleaseMillis=null;presentationTime=null;presentationDelta=0f;chromeNear=false;chromeGazeNear=false;chromeHeldByGaze=false;chromeLastNear=0L;chromeProgress=0f}
    private fun depthSample(hand: Vector3?): ModelSpatialDepth.Sample? {
        if(hand==null)return null
        val pose=scene.head.latestData?.hmdPose?:return null
        // Firmware math::ForwardVector is +Z (SDK visual forward is -Z).
        val pivot=scene.owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(Vector3(0f,-.02f,.08f)),null)
        if(!pivot.x.isFinite() || !pivot.y.isFinite() || !pivot.z.isFinite())return null
        return ModelSpatialDepth.Sample(hand,pivot)
    }
    private fun distance(a: Vector3,b: Vector3): Float {
        val d=a-b
        return sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
    }
    private fun applyDistanceScale(viewer: Vector3) {
        if(resizeMotion.busy)return
        val transform=root.components.get<TransformComponent>()!!
        val factor=distanceScale.factor(distance(transform.position,viewer))
        if(abs(factor-visualScale)<.0001f)return
        visualScale=factor;transform.scaleVector=Vector3(factor)
    }
    fun placeInFrontOfViewer(): Boolean {
        val pose=scene.placementPose()?:return false
        // Wait for a real sample, not the SDK's initial identity. A Stage origin may be at eye height.
        val eye=pose.position
        if(!eye.x.isFinite() || !eye.y.isFinite() || !eye.z.isFinite() || !pose.rotation.isFinite())return false
        val forward=pose.rotation.rotateVector(Vector3(0f,0f,-1f))
        val up=pose.rotation.rotateVector(Vector3(0f,1f,0f))
        val side=if(persistent)pose.rotation.rotateVector(Vector3(-.9f,0f,0f))else Vector3.ZERO
        val position=scene.owner.convertPositionFrom(ModelWindowPlacement.position(eye,forward)+side,null)
        visualScale=1f;distanceScale.reset(distance(position,scene.owner.convertPositionFrom(pose.position,null)))
        val viewer=scene.owner.convertPositionFrom(eye,null)
        val headForward=scene.owner.convertPositionFrom(eye+forward,null)-viewer
        val headUp=scene.owner.convertPositionFrom(eye+up,null)-viewer
        root.components.get<TransformComponent>()!!.apply {
            this.position=position
            quaternion=ModelSpatialDrag.facing(position,viewer,headForward,headUp)?:facingViewer(position)?:quaternion
            scaleVector=Vector3(1f)
        }
        placed=true;root.enabled=!minimized;updateContentHit();scene.invalidateMasks()
        return true
    }
    private fun facingViewer(position: Vector3): Quat? {
        val viewer=viewerPosition()?:return null
        val d=viewer-position;val horizontal=sqrt(d.x*d.x+d.z*d.z)
        if(horizontal<.00001f)return null
        return EulerAngles(-atan2(d.y,horizontal)*180f/PI.toFloat(),atan2(d.x,d.z)*180f/PI.toFloat(),0f).toQuat()
    }
    private fun viewerPosition()=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}
    private fun presentSpatialDrag(motion: ModelSpatialDrag,viewer: Vector3) {
        val transform=root.components.get<TransformComponent>()!!
        val rotation=spatialFacing(motion.position)?:transform.quaternion
        val changed=transform.position!=motion.position || transform.quaternion!=rotation
        val previousScale=visualScale
        transform.apply {position=motion.position;quaternion=rotation}
        applyDistanceScale(viewer)
        if(changed || previousScale!=visualScale)scene.invalidateMasks()
    }
    private fun spatialFacing(position: Vector3): Quat? {
        val pose=scene.head.latestData?.hmdPose?:return null
        val viewer=scene.owner.convertPositionFrom(pose.position,null)
        fun direction(local: Vector3)=scene.owner.convertPositionFrom(pose.position+pose.rotation.rotateVector(local),null)-viewer
        return ModelSpatialDrag.facing(position,viewer,direction(Vector3(0f,0f,-1f)),direction(Vector3(0f,1f,0f)))
    }
    private fun updateCursor() {
        val pointer=if(mouseDragging)spatialDrag?.inputPoint else gesturePlane?.pointer
        val viewer=viewerPosition()
        if(pointer==null || viewer==null) {cursor.enabled=false;return}
        val h=root.convertPositionFrom(viewer,scene.owner)
        val p=root.convertPositionFrom(pointer,scene.owner)
        val hit=ModelGesturePlane.intersect(Vector3.ZERO,Vector3(0f,0f,1f),p,h)
        cursor.enabled=hit!=null
        hit?.let {cursor.components.get<TransformComponent>()!!.position=it+Vector3(.009f,-.014f,.004f)}
    }
    override fun close() {
        if(closed)return
        closed=true;scene.releaseInput(this);if(hostContent==null)sink.onSurfaceGone(id)
        scene.targets.keys.filter { scene.targets[it]?.window===this }.forEach(scene.targets::remove)
        scene.detachPanels(id)
        scene.panels.removeOwner(id)
        hitLeases.forEach {it.close()};hitLeases.clear()
        val transform=root.components.get<TransformComponent>()!!
        scene.host.workspace.placements[id]=WorkspaceController.Placement(transform.position,transform.eulerAngles,pixelsPerMeter,minimized,distanceScale.referenceDistance,visualScale,pinned)
        drawLeases.forEach {it.close()};drawLeases.clear()
        root.destroy()
        hostUiView=null
        captureHostLayer=null
        occlusionLease?.close();occlusionLease=null
        controlLeases.forEach {it.close()};controlLeases.clear()
        handleVisual?.close();handleVisual=null;corners.forEach {it.gpuVisual?.close()}
        activeTarget?.close();pendingTarget?.close()
        retired.forEach {it.first.close()};retired.clear()
    }
    private companion object {
        const val MAX_HOST_PANEL_DP=2048
        const val MAX_DRAG_DISTANCE_M=ModelWindowLimits.MAX_DISTANCE_M
        const val CORNER_HIT_SIZE=ModelControlDimensions.CORNER_SIZE_M
        const val CORNER_CENTER=.019f
    }
}
