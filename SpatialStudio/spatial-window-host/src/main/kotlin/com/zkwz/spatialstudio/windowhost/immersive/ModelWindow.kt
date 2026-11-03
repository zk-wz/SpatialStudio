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
    val previewMesh=MeshResource.createPlane(1f,1f,.012f).also {it.toGlobal()}
    val previewMaterial=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.48f,.50f,.53f,1f));setCullingMode(MaterialCullingMode.NONE)
        setOpacity(.58f);setDepthWrite(false);setDepthTest(false);toGlobal()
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
    override fun close() {previewMesh.close();previewMaterial.close();cursorMaterial.close();cursorTexture.close();cursorMesh.close()}
}

internal class ModelWindow(
    val id: WindowId,
    val scene: ImmersiveScene,
    var sizing: LinuxWindowSizing,
    val slot: Int,
    val hostContent: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    val persistent: Boolean = false,
    initialWidthM: Float = 1.2f,
) : AutoCloseable {
    val root = Entity()
    val plane = Entity()
    private val handle = Entity()
    private data class Corner(val entity: Entity,val visual: Entity,val side: Int,val control: ModelControl,val occlusion: ModelOcclusionVisual=ModelOcclusionVisual(),var scale: Float=1f,var reveal: Float=0f,var near: Boolean=false,var appliedAlpha: Float=-1f,var gpuVisual: ModelControlVisual?=null)
    private val corners = mutableListOf<Corner>()
    private val sink get() = scene.sink
    private val pixelsPerMeter=scene.host.workspace.placements[id]?.pixelsPerMeter?: (sizing.width/initialWidthM)
    private val distanceScale=ModelDistanceScale(scene.host.workspace.placements[id]?.referenceDistance)
    private var visualScale=scene.host.workspace.placements[id]?.visualScale?:1f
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
    var placed by androidx.compose.runtime.mutableStateOf((slot>=0 || persistent) && scene.host.workspace.placements.containsKey(id)); private set
    val contentInteractive get() = placed && !minimized && !resizeMotion.busy && pendingTarget==null && (hostContent!=null || firstContentFrame)
    val canResize get() = placed && !sizing.isFullyFixed && resizeMotion.canBegin && pendingTarget==null && (hostContent!=null || firstContentFrame)
    private class Target(val texture: SurfaceRenderTexture, val surface: Surface, val material: VideoMaterial,
        val mesh: MeshResource, val geometry: ModelGeometry) : AutoCloseable {
        override fun close() { surface.release(); texture.close(); material.close(); mesh.close() }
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
    private val previewOpacity = OpacityControllerComponent(0f)
    var minimized by androidx.compose.runtime.mutableStateOf(false)
        private set
    val occlusion=ModelOcclusionVisual()
    private var occlusionLease: AutoCloseable?=null
    private val controlLeases=mutableListOf<AutoCloseable>()
    private val hitLeases=mutableListOf<AutoCloseable>()
    private val handleOcclusion=ModelOcclusionVisual()
    private var handleVisual: ModelControlVisual?=null
    val closeOcclusion=ModelOcclusionVisual()
    val minimizeOcclusion=ModelOcclusionVisual()
    private var sentMask: ModelMaskImage?=null
    private var sentPreviousMask: ModelMaskImage?=null
    private var sentMaskBlend=-1f
    private var maskSent=false
    private var appliedHandleAlpha=-1f
    private var appliedContentAlpha=-1f
        private var closed = false
    private var dragMotion: ModelDragMotion? = null
    private var gesturePlane: ModelGesturePlane? = null
    private var mouseOrbit: ModelMouseOrbit?=null
    private var handOrbit: ModelHandOrbit?=null
    private var mouseRadius: Float?=null
    private val cursor=Entity()
    private var resizeStart: Pair<ModelGeometry, Vector3>? = null
    private var resizeDelta = Vector3.ZERO
    private var resizeSide = 1
    private var proposed: Pair<Int, Int>? = null
    private var finalRequested = false
    private var queuedSizing: LinuxWindowSizing? = null
    private var hoveredControl: ModelControl?=null
    private var handleScale=1f
    private var controlTime=0L
    private val sorters=mutableListOf<Pair<Entity,SortAsUIElementComponent>>()
    var dragging = false
        private set
    val contentOffset get() = if (!resizeMotion.busy) Vector3.ZERO else
        Vector3(resizeSide * (contentGeometry.widthM - geometry.widthM) / 2,
            (geometry.heightM - contentGeometry.heightM) / 2, 0f)

    init {
        scene.owner.addChild(root)
        root.addChild(plane)
        root.addChild(handle)
        root.addChild(preview)
        root.addChild(cursor)
        root.components.get<TransformComponent>()!!.scaleVector=Vector3(visualScale)
        cursor.components.set(ModelComponent(scene.resources.cursorMesh,scene.resources.cursorMaterial))
        cursor.enabled=false
        plane.components.set(contentOpacity)
        preview.components.set(ModelComponent(scene.resources.previewMesh, scene.resources.previewMaterial))
        preview.components.set(previewOpacity)
        preview.enabled = false
        val angle = if(slot<0)0f else listOf(0f,34f,-34f)[slot%3]
        val row = slot.coerceAtLeast(0)/3
        root.components.get<TransformComponent>()!!.apply {
            position = Vector3(sin(angle*PI.toFloat()/180f)*2f, 1.4f + row*.18f, -cos(angle*PI.toFloat()/180f)*2f - row*.22f)
            eulerAngles = EulerAngles(0f,-angle,0f)
        }
        handleVisual=ModelControlVisual(scene.occlusion.controlExecutor,handle,.054f,ModelContours.handle,android.graphics.Color.rgb(31,107,240))
        handle.components.set(OpacityControllerComponent(1f))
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
            corners.last().gpuVisual=ModelControlVisual(scene.occlusion.controlExecutor,visual,CORNER_HIT_SIZE,ModelContours.corner(side),android.graphics.Color.rgb(158,184,224))
        }
        scene.host.workspace.placements[id]?.let {saved ->
            root.components.get<TransformComponent>()!!.apply {position=saved.position;eulerAngles=saved.rotation}
        }
        layout()
        (listOf(plane,handle,preview,cursor)+corners.map {it.visual}).forEach {entity ->
            val sorting=SortAsUIElementComponent(0f);entity.components.set(sorting);sorters+=entity to sorting
        }
        root.enabled=placed
    }

    fun start() {
        sizing=normalizedSizing(sizing)
        geometry=ModelGeometry(sizing.width,sizing.height,geometry.revision+1,sizing.width/pixelsPerMeter)
        contentGeometry=if(hostContent==null)geometry else hostGeometry(geometry)
        if(hostContent==null) {
            activeTarget=createTarget(geometry)
            plane.components.set(VideoComponent(checkNotNull(activeTarget).mesh,checkNotNull(activeTarget).material))
            attachTarget(checkNotNull(activeTarget))
        }
        occlusionLease=scene.occlusion.register(id,id,null,root,{geometry},
            {!closed && !minimized && !resizeMotion.busy && root.enabled && (hostContent!=null || firstContentFrame)},occlusion,nativeMask=hostContent==null)
        scene.targets[root]=ModelHit(this,ModelControl.CONTENT)
        hitLeases+=scene.hitPlanes.register(id,id,root,{geometry},
            {!closed && placed && !minimized && root.enabled && (hostContent==null || scene.bodyRaster(id)?.visible==true || resizeMotion.busy)})
        hitLeases+=scene.hitPlanes.register("hit-handle-${id.raw}",id,handle,{ModelGeometry(64,64,1,.054f,.054f)},
            {!closed && placed && !minimized && root.enabled && handle.enabled},{2},
            fullShape={listOf(ShapeResource.createSphere(.027f),ShapeResource.createBox(Vector3(.054f,.054f,.001f)))})
        corners.forEach {corner ->
            hitLeases+=scene.hitPlanes.register("hit-corner-${corner.side}-${id.raw}",id,corner.entity,
                {ModelGeometry(64,64,1,CORNER_HIT_SIZE,CORNER_HIT_SIZE)},
                {!closed && placed && !minimized && root.enabled && corner.entity.enabled},{2},
                center=Vector3(-corner.side*CORNER_CENTER,CORNER_CENTER,0f))
        }
        fun control(key: Any,entity: Entity,width: Float,height: Float,visual: ModelOcclusionVisual,contours: List<List<Pair<Float,Float>>>,visible: ()->Boolean = {true}) {
            controlLeases+=scene.occlusion.register(key,id,id,entity,{ModelGeometry(64,64,1,width,height)},
                {!closed && placed && !minimized && root.enabled && entity.enabled && visible()},visual,contours=contours)
        }
        control("handle-${id.raw}",handle,.054f,.054f,handleOcclusion,ModelContours.handle)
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
        if (control!=ModelControl.CONTENT) e.components.set(HoverEffectComponent())
        scene.targets[e]=ModelHit(this,control)
    }
    private fun layout() {
        handle.components.get<TransformComponent>()!!.position=Vector3(0f,-geometry.heightM/2-.065f,0f)
        for (corner in corners) {
            // Invisible corners retain a small discoverable hit plane.
            corner.entity.enabled=!sizing.isFullyFixed
            corner.entity.components.get<TransformComponent>()!!.position=Vector3(corner.side*(geometry.widthM/2+.012f),-geometry.heightM/2-.012f,.004f)
        }
    }
    /** Project approach rays onto this window; proximity must not depend on a nearer plane's Z. */
    fun hoverControl(mouse: Vector3?,gaze: Vector3?,viewer: Vector3?,eye: Vector3?) {
        if(minimized || !placed || viewer==null) {hoveredControl=null;corners.forEach {it.near=false};return}
        fun project(point: Vector3?,source: Vector3?): Vector3? {
            if(point==null || source==null)return null
            val origin=root.convertPositionFrom(source,null)
            val ray=root.convertPositionFrom(point,scene.owner)-origin
            if(abs(ray.z)<.00001f)return null
            val t=-origin.z/ray.z
            return if(t>0f)origin+ray*t else null
        }
        val mouseLocal=project(mouse,viewer);val gazeLocal=project(gaze,eye)
        val handlePoint=handle.components.get<TransformComponent>()!!.position
        hoveredControl=mouseLocal?.let {val d=it-handlePoint;if(d.x*d.x+d.y*d.y<.035f*.035f)ModelControl.DRAG else null}
        for(corner in corners) {
            val center=corner.entity.components.get<TransformComponent>()!!.position+Vector3(-corner.side*CORNER_CENTER,CORNER_CENTER,0f)
            fun near(point: Vector3?): Boolean {
                if(point==null)return false
                val d=point-center
                // A 3cm approach margin surrounds the existing 6.4cm corner target.
                return abs(d.x)<=CORNER_HIT_SIZE/2+.03f && abs(d.y)<=CORNER_HIT_SIZE/2+.03f
            }
            corner.near=corner.entity.enabled && canResize && (near(mouseLocal)||near(gazeLocal))
            if(corner.near && near(mouseLocal))hoveredControl=corner.control
        }
    }
    private fun animateControls(now: Long) {
        val dt=if(controlTime==0L)0f else ((now-controlTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        controlTime=now
        val selected=if(dragging)if(resizeStart==null)ModelControl.DRAG else if(resizeSide<0)ModelControl.RESIZE_LEFT else ModelControl.RESIZE_RIGHT else hoveredControl
        fun next(value: Float,active: Boolean)=value+((if(active)1.12f else 1f)-value)*(1f-exp(-dt/if(active).055f else .09f))
        handleScale=next(handleScale,selected==ModelControl.DRAG)
        handle.components.get<TransformComponent>()!!.scaleVector=Vector3(handleScale)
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
        val texture=SurfaceRenderTexture(value.widthPx,value.heightPx).also {it.toGlobal()}
        val material=VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).also {it.toGlobal()}
        material.bindSurfaceRenderTexture(texture);material.setDepthWrite(false);material.setDepthTest(scene.focused!=id)
        val mesh=MeshResource.createPlane(value.widthM,value.heightM).also {it.toGlobal()}
        return Target(texture,checkNotNull(texture.acquireSurface()),material,mesh,value)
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
        plane.components.set(VideoComponent(target.mesh,target.material))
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
    private fun presentOcclusion() {
        val alpha=contentAlpha*occlusion.alpha
        if(appliedContentAlpha!=alpha) {contentOpacity.opacity=alpha;appliedContentAlpha=alpha}
        handleVisual?.draw(handleOcclusion.mask,handleOcclusion.previousMask,handleOcclusion.maskBlend)
        if(handleOcclusion.alpha!=appliedHandleAlpha) {
            appliedHandleAlpha=handleOcclusion.alpha;handle.components.get<OpacityControllerComponent>()?.let {it.opacity=appliedHandleAlpha}
        }
        corners.forEach {corner ->
            corner.gpuVisual?.draw(corner.occlusion.mask,corner.occlusion.previousMask,corner.occlusion.maskBlend)
            val value=corner.occlusion.alpha*corner.reveal
            if(value!=corner.appliedAlpha){corner.appliedAlpha=value;corner.visual.components.get<OpacityControllerComponent>()?.let {it.opacity=value}}
        }
        if(hostContent!=null)return
        val enabled=!resizeMotion.busy && !minimized && firstContentFrame
        val mask=if(enabled)occlusion.mask?.raster else null
        val previous=if(enabled)occlusion.previousMask?.raster else null
        val blend=if(enabled)occlusion.maskBlend else 1f
        if(!maskSent || sentMask!==mask || sentPreviousMask!==previous) {
            sentMask=mask;sentPreviousMask=previous;sentMaskBlend=blend;maskSent=true
            sink.onFeatherTransition(id,contentGeometry.widthPx,contentGeometry.heightPx,mask?.buffer,previous?.buffer,blend)
        } else if(sentMaskBlend!=blend) {
            sentMaskBlend=blend
            sink.onFeatherBlend(id,contentGeometry.widthPx,contentGeometry.heightPx,blend)
        }
    }
    fun focus(value: Boolean) {activeTarget?.material?.setDepthTest(!value);pendingTarget?.material?.setDepthTest(!value)}
    fun minimize(value: Boolean) {
        if(persistent)return
        if(minimized==value)return
        minimized=value
        if(value) {
            pausedAt=java.lang.System.nanoTime();root.enabled=false
            if(hostContent==null)sink.onVisibility(id,0)
        } else {
            pausedAt?.let {resizeMotion.shiftTime(java.lang.System.nanoTime()-it)};pausedAt=null;root.enabled=true
            if(frameWhilePaused) {frameWhilePaused=false;revealFrame()}
            if(hostContent==null)sink.onVisibility(id,1)
        }
        updateContentHit();scene.invalidateMasks()
    }
    fun begin(control: ModelControl,pointerStart: Vector3?=null,mouse: Boolean=false,handStart: Vector3?=null): Boolean {
        if(dragging || scene.panels.modal(id) || (control!=ModelControl.DRAG && !canResize))return false
        val viewer=viewerPosition()
        if(mouse && (pointerStart==null || viewer==null))return false
        dragging=true
        resizeStart=if(control==ModelControl.DRAG)null else geometry to root.components.get<TransformComponent>()!!.position
        resizeDelta=Vector3.ZERO;proposed=null;finalRequested=false
        val transform=checkNotNull(root.components.get<TransformComponent>())
        gesturePlane=if(mouse && control!=ModelControl.DRAG && pointerStart!=null && viewer!=null)
            ModelGesturePlane(transform.position,transform.quaternion.rotateVector(Vector3(0f,0f,1f)),pointerStart,viewer)else null
        mouseOrbit=if(mouse && control==ModelControl.DRAG && pointerStart!=null && viewer!=null)
            ModelMouseOrbit(transform.position,pointerStart,viewer) else null
        handOrbit=if(!mouse && control==ModelControl.DRAG && handStart!=null && viewer!=null)
            ModelHandOrbit(transform.position,handStart,viewer,java.lang.System.nanoTime())else null
        mouseRadius=mouseOrbit?.radius
        updateCursor()
        dragMotion=if(control==ModelControl.DRAG)ModelDragMotion(transform.position,transform.quaternion,java.lang.System.nanoTime()).also {
            it.targetRotation=facingViewer(it.targetPosition)?:it.targetRotation
        }else null
        if(control!=ModelControl.DRAG) {
            resizeSide=if(control==ModelControl.RESIZE_LEFT)-1 else 1
            resizeMotion.begin(java.lang.System.nanoTime())
            resizePhase=resizeMotion.phase
            if(hostContent==null)sink.onFeatherMask(id,contentGeometry.widthPx,contentGeometry.heightPx,null)
            updateContentHit()
        }
        return true
    }
    fun drag(control: ModelControl, delta: Vector3,handPosition: Vector3?=null) {
        if(!dragging)return
        val content=checkNotNull(scene.content)
        var parentDelta=content.convertPosition(delta,ViewCoordinateSpace.Local,scene.owner)-content.convertPosition(Vector3.ZERO,ViewCoordinateSpace.Local,scene.owner)
        gesturePlane?.let {plane ->viewerPosition()?.let {viewer ->parentDelta=plane.move(parentDelta,viewer)}}
        if(control==ModelControl.DRAG) {
            dragMotion?.let {motion ->
                val viewer=viewerPosition()
                if(handOrbit==null && mouseOrbit==null && handPosition!=null && viewer!=null)
                    handOrbit=ModelHandOrbit(motion.targetPosition,handPosition,viewer,java.lang.System.nanoTime())
                val target=if(viewer!=null)mouseOrbit?.move(parentDelta,viewer)
                    ?:handPosition?.let {handOrbit?.move(it,viewer,java.lang.System.nanoTime())}else null
                motion.move(target?.minus(motion.targetPosition)?:parentDelta,java.lang.System.nanoTime())
                viewer?.let {motion.constrain(it,MAX_DRAG_DISTANCE_M)}
                motion.targetRotation=facingViewer(motion.targetPosition)?:motion.targetRotation
            }
        } else {
            val start=resizeStart?:return
            resizeDelta+=root.convertPositionFrom(parentDelta,scene.owner)-root.convertPositionFrom(Vector3.ZERO,scene.owner)
            previewResize((start.first.widthPx+resizeSide*resizeDelta.x*pixelsPerMeter).toInt(),
                (start.first.heightPx-resizeDelta.y*pixelsPerMeter).toInt())
        }
        updateCursor()
        scene.invalidateMasks()
    }
    fun mousePoint(value: Vector3) {mouseOrbit?.point(value);updateCursor()}
    fun dragDepth(delta: Float) {
        if(!dragging || resizeStart!=null || !delta.isFinite())return
        val motion=dragMotion?:return
        val viewer=viewerPosition()?:return
        mouseOrbit?.let {orbit ->
            orbit.depth(delta);mouseRadius=orbit.radius
            motion.move(orbit.move(Vector3.ZERO,viewer)-motion.targetPosition,java.lang.System.nanoTime())
            motion.targetRotation=facingViewer(motion.targetPosition)?:motion.targetRotation
            updateCursor();return
        }
        val offset=motion.targetPosition-viewer
        val distance=sqrt(offset.x*offset.x+offset.y*offset.y+offset.z*offset.z)
        if(distance<.0001f)return
        val next=(distance+delta).coerceIn(.45f,MAX_DRAG_DISTANCE_M)
        motion.move(offset*((next-distance)/distance),java.lang.System.nanoTime())
        motion.constrain(viewer,MAX_DRAG_DISTANCE_M)
        motion.targetRotation=facingViewer(motion.targetPosition)?:motion.targetRotation
        updateCursor()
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
        animateControls(time)
        presentOcclusion()
        val observer=viewerPosition()
        if(observer!=null) {
            val transform=root.components.get<TransformComponent>()!!
            val offset=transform.position-observer;val d=distance(transform.position,observer)
            if(!initialDistanceChecked && d>MAX_DRAG_DISTANCE_M && dragMotion==null) {
                transform.position=observer+offset*(MAX_DRAG_DISTANCE_M/d)
                applyDistanceScale(observer);scene.invalidateMasks()
            }
            initialDistanceChecked=true
            distanceScale.capture(distance(transform.position,observer))
        }
        dragMotion?.let {motion ->
            val viewer=viewerPosition()
            val radius=mouseRadius
            if(viewer!=null && radius!=null)motion.projectToSphere(viewer,radius) else viewer?.let {motion.constrain(it,MAX_DRAG_DISTANCE_M)}
            motion.tick(time)
            if(viewer!=null && radius!=null)motion.projectToSphere(viewer,radius) else viewer?.let {motion.constrain(it,MAX_DRAG_DISTANCE_M)}
            val transform=root.components.get<TransformComponent>()!!
            val changed=transform.position!=motion.position || transform.quaternion!=motion.rotation
            val previousScale=visualScale
            transform.apply {position=motion.position;quaternion=motion.rotation}
            if(observer!=null)applyDistanceScale(observer)
            if(changed || previousScale!=visualScale)scene.invalidateMasks()
            if(!dragging && motion.settled) {dragMotion=null;mouseRadius=null}
        }
        if(gesturePlane!=null || mouseOrbit!=null)updateCursor()
        if(!resizeMotion.busy && retired.isEmpty() && proposed==null && queuedSizing==null)return
        frameNumber++
        retired.filter {it.second<=frameNumber}.toList().forEach {it.first.close();retired.remove(it)}
        previewLatest()
        if(gesturePlane!=null || mouseOrbit!=null)updateCursor()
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
        presentOcclusion()
        plane.components.get<TransformComponent>()!!.position=contentOffset
        plane.enabled=contentAlpha>0f && (hostContent!=null || firstContentFrame)
        updatePreview()
        if(previous!=resizeMotion.phase) {layout();updateContentHit();scene.invalidateMasks()}
        if(!resizeMotion.busy && pendingTarget==null)queuedSizing?.let {next ->queuedSizing=null;resize(next)}
    }
    fun end() {
        if(!dragging)return
        if(resizeStart==null) {
            dragMotion?.let {motion ->
                motion.tick(java.lang.System.nanoTime())
                viewerPosition()?.let {viewer ->mouseRadius?.let {motion.projectToSphere(viewer,it)}?:motion.constrain(viewer,MAX_DRAG_DISTANCE_M)}
                root.components.get<TransformComponent>()!!.apply {position=motion.position;quaternion=motion.rotation}
            }
            dragMotion?.release()
        }else {previewLatest();resizeMotion.release()}
        dragging=false
        gesturePlane=null;mouseOrbit=null;handOrbit=null;cursor.enabled=false
        // The last pointer target is applied before releasing; rendering is still committed by tick.
    }
    fun cancel() {
        if(!dragging)return
        resizeStart?.let {proposed=it.first.widthPx to it.first.heightPx}
        end()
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
        val pose=scene.head.latestData?.hmdPose?:return false
        // Tracking can initially expose an identity pose at the floor. Do not mount an invisible hit plane there.
        val eye=pose.position
        if(!eye.x.isFinite() || !eye.y.isFinite() || !eye.z.isFinite() || eye.y<.25f)return false
        val raw=pose.rotation.rotateVector(Vector3(0f,0f,-1f))
        val horizontal=sqrt(raw.x*raw.x+raw.z*raw.z)
        if(!horizontal.isFinite() || horizontal<.0001f)return false
        // Use heading at eye height: looking down while entering Stage must not spawn the launcher below view.
        val side=if(persistent)Vector3(raw.z/horizontal,0f,-raw.x/horizontal)*.9f else Vector3.ZERO
        val position=scene.owner.convertPositionFrom(eye+Vector3(raw.x/horizontal,0f,raw.z/horizontal)*2.2f+side,null)
        visualScale=1f;distanceScale.reset(distance(position,scene.owner.convertPositionFrom(pose.position,null)))
        root.components.get<TransformComponent>()!!.apply {this.position=position;quaternion=facingViewer(position)?:quaternion;scaleVector=Vector3(1f)}
        placed=true;root.enabled=!minimized;updateContentHit();scene.invalidateMasks()
        return true
    }
    private fun facingViewer(position: Vector3): Quat? {
        val viewer=viewerPosition()?:return null
        val d=viewer-position;val horizontal=sqrt(d.x*d.x+d.z*d.z)
        if(horizontal<.00001f)return null
        return EulerAngles(-atan2(d.y,horizontal)*180f/PI.toFloat(),atan2(d.x,d.z)*180f/PI.toFloat(),0f).toQuat()
    }
    fun syncDrawOrder() {
        sorters.forEach {(entity,sorter) ->
            val point=entity.convertPositionTo(Vector3.ZERO,scene.owner)
            sorter.distanceBias=scene.hostSortBias(id,if(entity===plane)"content-${id.raw}" else "control",point)
        }
    }
    private fun viewerPosition()=scene.head.latestData?.hmdPose?.position?.let {scene.owner.convertPositionFrom(it,null)}
    private fun updateCursor() {
        val pointer=mouseOrbit?.pointer?:gesturePlane?.pointer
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
        scene.host.workspace.placements[id]=WorkspaceController.Placement(transform.position,transform.eulerAngles,pixelsPerMeter,minimized,distanceScale.referenceDistance,visualScale)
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
        const val CORNER_HIT_SIZE=.064f
        const val CORNER_CENTER=.019f
    }
}
