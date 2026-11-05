package com.zkwz.spatialstudio.windowhost

import android.graphics.HardwareRenderer
import android.graphics.RenderNode
import android.graphics.Paint
import android.graphics.BlendMode
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId

internal data class ModelHostEffect(val mask: ModelFeatherMask?,val previous: ModelFeatherMask?,val blend: Float,val alpha: Float)

/** GPU-only presentation of the actual recorded UI. AttachmentPanel retains all layout/input ownership. */
internal class ModelHostRaster(val scene: ImmersiveScene,val key: Any,owner: WindowId?) : AutoCloseable {
    var owner: WindowId?=owner;private set
    private val drawable=Entity()
    private val visual=Entity()
    private val handler=Handler(Looper.getMainLooper())
    private var parent: Entity?=null
    @Volatile private var target: Target?=null
    @Volatile private var closed=false
    var inputView: android.view.View?=null
    var inputOrigin=androidx.compose.ui.geometry.Offset.Zero
    var hoverPosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    var gazePosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    private val maskShader=ModelMaskShader()
    var effects: ()->ModelHostEffect = {ModelHostEffect(null,null,1f,1f)}
    private val opacity=OpacityControllerComponent(1f).also {drawable.components.set(it)}
    private var appliedAlpha=1f
    private var bindingGeneration=0L
    private data class Source(val bindingGeneration: Long,val layer: GraphicsLayer,val target: Target,val density: Density,
        val direction: LayoutDirection,val onCommit: ()->Unit)
    private var source: Source?=null
    private var appliedEffect: ModelHostEffect?=null
    private val redraw=mutableLongStateOf(0L)
    fun requestFrame() {if(!closed)redraw.longValue++}
    private fun registerDraw()=scene.drawLayers.register(visual,owner,
        {target?.takeIf {visible}?.let {ModelGeometry(it.width,it.height,1,1f,1f)}}) {scene.inputChildOrder(key)}
    private var drawLease=registerDraw()
    private val retired=mutableListOf<Pair<Target,Long>>()
    val hitEntity get()=drawable
    val visible get()=drawable.enabled && target?.framed==true
    val inputSize get()=target?.let {androidx.compose.ui.unit.IntSize(it.width,it.height)}
    private val body=key=="content-${owner?.raw}" || key==ImmersiveScene.DOCK_KEY
    val nativeDrag=(key as? ModelChromeKey)?.part==ModelChromePart.TITLE || owner!=null && key==scene.chromeKey(owner,ModelChromePart.TITLE)
    val hasCommittedFrame get()=target?.framed==true
    private var hitLease: AutoCloseable?=null
    private class Target(private val handler: Handler,val width: Int,val height: Int,val widthM: Float,val heightM: Float,val requestDraw: ()->Unit) {
        val texture=ModelRenderTrace.section("ss.host.texture_create") {SurfaceRenderTexture(width,height).also {it.toGlobal()}}
        val surface=ModelRenderTrace.section("ss.host.surface_acquire") {checkNotNull(texture.acquireSurface())}
        val material=ModelRenderTrace.section("ss.host.material_create") {VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).apply {
            bindSurfaceRenderTexture(texture);setDepthWrite(false);setDepthTest(false);toGlobal()
        }}
        private var renderer: HardwareRenderer?=null
        private var currentRoot: RenderNode?=null
        @Volatile var closed=false
        var framed=false
        var preparationStage=0
        var preparationPending=false
        fun render(node: RenderNode,commit: ()->Unit) {
            if(closed){node.discardDisplayList();return}
            val renderer=renderer?:HardwareRenderer().apply {setOpaque(false);setSurface(surface)}.also {renderer=it}
            val previous=currentRoot
            renderer.setContentRoot(node)
            currentRoot=node
            val flags=ModelRenderTrace.section("ss.host.sync") {renderer.createRenderRequest().setVsyncTime(java.lang.System.nanoTime()).setFrameCommitCallback(
                java.util.concurrent.Executor {handler.post(it)}) {
                // The current root remains the renderer's source for autonomous redraws (e.g. video).
                // Release only the root superseded by this committed frame.
                previous?.discardDisplayList();if(!closed)commit()
            }.syncAndDraw()}
            check(flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND)==0) {"Host GPU surface unavailable"}
            if(flags and (HardwareRenderer.SYNC_REDRAW_REQUESTED or HardwareRenderer.SYNC_FRAME_DROPPED)!=0)
                handler.post {if(!closed)requestDraw()}
        }
        fun discardIfUnused(node: RenderNode) {if(currentRoot!==node)node.discardDisplayList()}
        fun close() {
            if(closed)return
            closed=true
            handler.post {
                renderer?.destroy();renderer=null;currentRoot?.discardDisplayList();currentRoot=null;surface.release()
                texture.close();material.close()
            }
        }
    }
    private data class Frame(val source: Source,val effect: ModelHostEffect)
    private val lock=Any()
    private var latest: Frame?=null
    private var queued=false
    private var lastFailure=0L
    init {
        scene.owner.addChild(drawable);drawable.addChild(visual);drawable.enabled=false
        // The title is a visible child of the permanent drag owner, never a replacement input target.
        registerHit()
    }
    private fun registerHit() {
        if(!body && !nativeDrag)hitLease=scene.hitPlanes.register(key,owner?:key,drawable,
            {target?.let {ModelGeometry(it.width,it.height,1,it.widthM,it.heightM)}},{visible},{scene.inputChildOrder(key)})
    }
    /** Only unassigned spare chrome may acquire a family; never retarget an existing input identity. */
    fun assignOwner(id: WindowId) {
        if(owner==id)return
        check(owner==null && key is ModelChromeKey)
        scene.uiInput.retire(this)
        val previous=parent
        bind(null)
        drawLease.close();hitLease?.close();hitLease=null
        owner=id
        bindingGeneration++
        source=null;appliedEffect=null;target?.framed=false
        synchronized(lock){latest=null}
        requestFrame()
        drawLease=registerDraw();registerHit()
        bind(previous)
    }
    fun bind(entity: Entity?) {if(!closed && parent!==entity){
        parent=entity
        if(nativeDrag) {
            // Detach before ModelWindow destroys its root; raster disposal can follow composition later.
            val ownerEntity=if(entity!=null)owner?.let {scene.windows[it]?.dragHandleEntity}?:scene.owner else scene.owner
            if(drawable.getParent()?.getUUID()!=ownerEntity.getUUID())ownerEntity.addChild(drawable)
        }
        syncPose()
    }}
    fun syncPose() {
        if(closed)return
        retired.filter {it.second<=scene.presentationFrame}.toList().forEach {it.first.close();retired.remove(it)}
        val source=parent
        val window=owner?.let {scene.windows[it]}
        drawable.enabled=source!=null && scene.panelVisible(key) && (owner==null || window?.let {!it.minimized && it.root.enabled}==true)
        if(source==null || !drawable.enabled){hoverPosition=null;gazePosition=null;return}
        // Keep the visible drawable in the Stage model hierarchy, outside the SDK attachment RenderGroup.
        val coordinateParent=drawable.getParent()?:scene.owner
        val origin=source.convertPositionTo(Vector3.ZERO,coordinateParent)
        fun scale(axis: Vector3): Float {
            val p=source.convertPositionTo(axis,coordinateParent)-origin
            return kotlin.math.sqrt(p.x*p.x+p.y*p.y+p.z*p.z)
        }
        val rotation=source.convertRotationTo(com.pico.spatial.core.math.Quat(),coordinateParent)
        val size=Vector3(scale(Vector3(1f,0f,0f)),scale(Vector3(0f,1f,0f)),scale(Vector3(0f,0f,1f)))
        drawable.components.get<TransformComponent>()!!.let {
            if(it.position!=origin)it.position=origin
            if(it.quaternion!=rotation)it.quaternion=rotation
            if(it.scaleVector!=size)it.scaleVector=size
        }
    }
    fun hit(origin: Vector3,point: Vector3,inside: Boolean=true): androidx.compose.ui.geometry.Offset? {
        val source=parent?:return null
        val output=target?:return null
        // Selection follows the visible geometry. Temporary input readiness must not expose a lower family.
        if(closed || !drawable.enabled)return null
        val h=source.convertPositionFrom(origin,scene.owner)
        val q=source.convertPositionFrom(point,scene.owner)
        val dz=q.z-h.z
        if(kotlin.math.abs(dz)<.00001f)return null
        val t=-h.z/dz
        if(t<=0f)return null
        val p=h+(q-h)*t
        val x=(p.x/output.widthM+.5f)*output.width
        val y=(.5f-p.y/output.heightM)*output.height
        if(!x.isFinite() || !y.isFinite() || inside && (x<0 || y<0 || x>output.width || y>output.height))return null
        return androidx.compose.ui.geometry.Offset(x,y)+inputOrigin
    }
    /** PointerInputChange is already local to the root modifier, before any View-root pixel offset. */
    fun inputPoint(position: com.pico.spatial.ui.geometry.Offset3D): Vector3? {
        val source=parent?:return null
        val output=target?:return null
        if(closed || !source.enabled || !position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite())return null
        return source.convertPositionTo(Vector3((position.x/output.width-.5f)*output.widthM,
            (.5f-position.y/output.height)*output.heightM,position.z*output.widthM/output.width),scene.owner)
    }
    fun draw(layer: GraphicsLayer,width: Int,height: Int,density: Density,direction: LayoutDirection,onCommit: ()->Unit = {}) {
        if(closed || width<=0 || height<=0)return
        redraw.longValue
        val content=scene.content?:return
        val meters=content.convertSize(Vector3(width.toFloat(),height.toFloat(),0f),ViewCoordinateSpace.Local,scene.owner)
        val w=kotlin.math.abs(meters.x);val h=kotlin.math.abs(meters.y)
        if(w<=0 || h<=0)return
        var output=target
        if(output==null || output.width!=width || output.height!=height || output.widthM!=w || output.heightM!=h) {
            val previous=output
            output=Target(handler,width,height,w,h) {if(!closed)redraw.longValue++}
            target=output
            visual.components.get<TransformComponent>()!!.scaleVector=Vector3(w,h,1f)
            visual.components.set(VideoComponent(scene.resources.surfaceMesh,output.material));scene.drawLayers.refresh(visual)
            previous?.let {retired+=it to (scene.presentationFrame+2)}
        }
        // Copy scalar density: never retain a DrawScope/ContentDrawScope for a later callback.
        val captured=Source(bindingGeneration,layer,output,Density(density.density,density.fontScale),direction,onCommit)
        source=captured
        val effect=androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {effects()}
        applyOpacity(effect.alpha)
        present(captured,effect)
    }
    /** Stage effects invalidate the output only. The live Compose content is captured by drawWithContent. */
    fun presentEffects() {
        if(closed)return
        val effect=effects()
        applyOpacity(effect.alpha)
        val captured=source?:return
        val previous=appliedEffect
        if(previous!=null && previous.mask===effect.mask && previous.previous===effect.previous && previous.blend==effect.blend)return
        present(captured,effect)
    }
    /** Uses the real live source and existing visible target, entirely on Main. No content-ready event. */
    fun prepareStep(mask: ModelFeatherMask): Boolean {
        if(closed || !visible)return false
        val captured=source?:return false
        val output=captured.target
        if(target!==output || output.closed || captured.layer.isReleased || output.preparationStage>=3 || output.preparationPending)return false
        if(synchronized(lock){queued || latest!=null})return false
        val effect=effects()
        if(effect.mask!=null || effect.previous!=null)return false
        if(maskShader.prepareStep())return true
        val stage=output.preparationStage++
        val neutral=when(stage) {
            0 -> ModelHostEffect(mask,null,1f,effect.alpha)
            1 -> ModelHostEffect(null,mask,0f,effect.alpha)
            else -> ModelHostEffect(mask,mask,.5f,effect.alpha)
        }
        val node=record(captured,neutral)
        output.preparationPending=true
        try {output.render(node) {output.preparationPending=false}}
        catch(error: Exception){output.preparationPending=false;output.discardIfUnused(node);throw error}
        return true
    }
    private fun applyOpacity(alpha: Float) {
        val value=alpha.coerceIn(0f,1f)
        if(value!=appliedAlpha){opacity.opacity=value;appliedAlpha=value}
    }
    fun releaseSource(layer: GraphicsLayer) {
        if(source?.layer===layer) {
            source=null;appliedEffect=null
            synchronized(lock){latest=null}
        }
    }
    private fun present(source: Source,effect: ModelHostEffect) {
        if(closed || source.target.closed || target!==source.target || source.layer.isReleased)return
        appliedEffect=effect
        // Merge before recording the final node; a content draw and an effect tick may share one frame.
        synchronized(lock) {
            latest=Frame(source,effect)
            if(queued)return
            queued=true
        }
        handler.post(::drain)
    }
    private fun record(source: Source,effect: ModelHostEffect): RenderNode = ModelRenderTrace.section("ss.host.record") {recordFrame(source,effect)}
    private fun recordFrame(source: Source,effect: ModelHostEffect): RenderNode {
        val output=source.target
        val width=output.width;val height=output.height
        val mask=effect.mask;val previousMask=effect.previous;val maskBlend=effect.blend
        val node=RenderNode("host-ui-recording").apply {setPosition(0,0,width,height)}
        val canvas=node.beginRecording(width,height)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        val checkpoint=if(mask!=null || previousMask!=null)canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null)else canvas.save()
        // Recording a hardware layer into another hardware canvas does not read pixels back.
        CanvasDrawScope().draw(source.density,source.direction,Canvas(canvas),Size(width.toFloat(),height.toFloat())) {drawLayer(source.layer)}
        if(mask!=null || previousMask!=null)canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),Paint().apply {
            shader=maskShader.shader(mask,width.toFloat(),height.toFloat(),previous=previousMask,blend=maskBlend);blendMode=BlendMode.DST_OUT
        })
        canvas.restoreToCount(checkpoint)
        node.endRecording()
        return node
    }
    private fun drain() {
        val frame=synchronized(lock){val next=latest;latest=null;next}
        if(frame!=null && frame.source.bindingGeneration==bindingGeneration && !closed && target===frame.source.target && !frame.source.target.closed && !frame.source.layer.isReleased) {
            var node: RenderNode?=null
            try {
                val output=frame.source.target
                node=record(frame.source,frame.effect)
                output.render(node) {if(!closed && frame.source.bindingGeneration==bindingGeneration && target===output){output.framed=true;frame.source.onCommit()}}
            }
            catch(error: Exception) {
                node?.let {frame.source.target.discardIfUnused(it)}
                val now=java.lang.System.nanoTime()
                if(now-lastFailure>2_000_000_000L) {
                    lastFailure=now
                    com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                        com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                        "host_ui_raster",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
                }
            }
        }
        synchronized(lock) {
            if(latest==null){queued=false;return}
        }
        handler.post(::drain)
    }
    override fun close() {
        if(closed)return
        scene.uiInput.retire(this)
        hitLease?.close();hitLease=null
        closed=true;hoverPosition=null;gazePosition=null;source=null;appliedEffect=null;effects={ModelHostEffect(null,null,1f,1f)}
        synchronized(lock){latest=null}
        drawLease.close()
        drawable.removeFromParent();drawable.destroy();parent=null;inputView=null;maskShader.clear()
        target?.close();target=null;retired.forEach {it.first.close()};retired.clear()
    }
}

@Composable
internal fun rememberModelHostRaster(scene: ImmersiveScene,key: Any,owner: WindowId?): ModelHostRaster {
    val raster=remember(scene,key){ModelHostRaster(scene,key,owner)}
    val view=androidx.compose.ui.platform.LocalView.current
    DisposableEffect(raster,view) {raster.inputView=view;onDispose {
        if(raster.inputView===view){scene.uiInput.retire(raster);raster.inputView=null}
    }}
    DisposableEffect(scene,raster) {val lease=scene.registerHostRaster(raster);onDispose {lease.close();raster.close()}}
    return raster
}
