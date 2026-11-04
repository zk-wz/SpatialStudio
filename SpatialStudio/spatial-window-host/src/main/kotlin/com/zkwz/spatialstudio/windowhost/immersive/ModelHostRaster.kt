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

/** GPU-only presentation of the actual recorded UI. AttachmentPanel retains all layout/input ownership. */
internal class ModelHostRaster(val scene: ImmersiveScene,val key: Any,val owner: WindowId?) : AutoCloseable {
    private val drawable=Entity()
    private val handler=Handler(Looper.getMainLooper())
    private var parent: Entity?=null
    @Volatile private var target: Target?=null
    @Volatile private var closed=false
    private var focused=false
    var inputView: android.view.View?=null
    var inputOrigin=androidx.compose.ui.geometry.Offset.Zero
    var hoverPosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    var gazePosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    private val maskShader=ModelMaskShader()
    private val redraw=mutableLongStateOf(0L)
    fun requestFrame() {if(!closed)redraw.longValue++}
    private val sorting=SortAsUIElementComponent(0f).also {drawable.components.set(it)}
    private val retired=mutableListOf<Pair<Target,Long>>()
    val hitEntity get()=drawable
    val visible get()=drawable.enabled && target?.framed==true
    val inputSize get()=target?.let {androidx.compose.ui.unit.IntSize(it.width,it.height)}
    private val body=key=="content-${owner?.raw}" || key==ImmersiveScene.DOCK_KEY
    private var hitLease: AutoCloseable?=null
    private class Target(val scene: ImmersiveScene,val width: Int,val height: Int,val widthM: Float,val heightM: Float,val requestDraw: ()->Unit) {
        val texture=SurfaceRenderTexture(width,height).also {it.toGlobal()}
        val surface=checkNotNull(texture.acquireSurface())
        val material=VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).apply {
            bindSurfaceRenderTexture(texture);setDepthWrite(false);toGlobal()
        }
        val mesh=MeshResource.createPlane(widthM,heightM).also {it.toGlobal()}
        private var renderer: HardwareRenderer?=null
        private var currentRoot: RenderNode?=null
        @Volatile var closed=false
        var framed=false
        fun render(node: RenderNode,commit: ()->Unit) {
            if(closed){node.discardDisplayList();return}
            val renderer=renderer?:HardwareRenderer().apply {setOpaque(false);setSurface(surface)}.also {renderer=it}
            val previous=currentRoot
            renderer.setContentRoot(node)
            currentRoot=node
            val flags=renderer.createRenderRequest().setVsyncTime(java.lang.System.nanoTime()).setFrameCommitCallback(
                java.util.concurrent.Executor {Handler(Looper.getMainLooper()).post(it)}) {
                // The current root remains the renderer's source for autonomous redraws (e.g. video).
                // Release only the root superseded by this committed frame.
                previous?.discardDisplayList();if(!closed)commit()
            }.syncAndDraw()
            check(flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND)==0) {"Host GPU surface unavailable"}
            if(flags and (HardwareRenderer.SYNC_REDRAW_REQUESTED or HardwareRenderer.SYNC_FRAME_DROPPED)!=0)
                Handler(Looper.getMainLooper()).post {if(!closed)requestDraw()}
        }
        fun discardIfUnused(node: RenderNode) {if(currentRoot!==node)node.discardDisplayList()}
        fun close() {
            if(closed)return
            closed=true
            scene.hostRasterExecutor.execute {
                renderer?.destroy();renderer=null;currentRoot?.discardDisplayList();currentRoot=null;surface.release()
                Handler(Looper.getMainLooper()).post {texture.close();material.close();mesh.close()}
            }
        }
    }
    private data class Frame(val target: Target,val node: RenderNode,val commit: ()->Unit)
    private val lock=Any()
    private var latest: Frame?=null
    private var queued=false
    private var lastFailure=0L
    init {
        scene.owner.addChild(drawable);drawable.enabled=false
        if(!body)hitLease=scene.hitPlanes.register(key,owner?:key,drawable,
            {target?.let {ModelGeometry(it.width,it.height,1,it.widthM,it.heightM)}},{visible},{scene.inputChildOrder(key)})
    }
    fun bind(entity: Entity?) {if(!closed && parent!==entity){parent=entity;syncPose()}}
    fun syncPose() {
        if(closed)return
        retired.filter {it.second<=scene.presentationFrame}.toList().forEach {it.first.close();retired.remove(it)}
        val source=parent
        val window=owner?.let {scene.windows[it]}
        drawable.enabled=source!=null && scene.panelVisible(key) && (owner==null || window?.let {!it.minimized && it.root.enabled}==true)
        if(source==null || !drawable.enabled){hoverPosition=null;gazePosition=null;return}
        // Keep the visible drawable in the Stage model hierarchy, outside the SDK attachment RenderGroup.
        val origin=source.convertPositionTo(Vector3.ZERO,scene.owner)
        fun scale(axis: Vector3): Float {
            val p=source.convertPositionTo(axis,scene.owner)-origin
            return kotlin.math.sqrt(p.x*p.x+p.y*p.y+p.z*p.z)
        }
        val rotation=source.convertRotationTo(com.pico.spatial.core.math.Quat(),scene.owner)
        val size=Vector3(scale(Vector3(1f,0f,0f)),scale(Vector3(0f,1f,0f)),scale(Vector3(0f,0f,1f)))
        drawable.components.get<TransformComponent>()!!.let {
            if(it.position!=origin)it.position=origin
            if(it.quaternion!=rotation)it.quaternion=rotation
            if(it.scaleVector!=size)it.scaleVector=size
        }
        sorting.distanceBias=scene.hostSortBias(owner,key,origin)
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
    fun focus(value: Boolean) {
        if(focused==value)return
        focused=value;target?.material?.setDepthTest(!value)
    }
    fun draw(layer: GraphicsLayer,width: Int,height: Int,density: Density,direction: LayoutDirection,
        mask: ModelFeatherMask?=null,alpha: Float=1f,previousMask: ModelFeatherMask?=null,maskBlend: Float=1f,onCommit: ()->Unit = {}) {
        if(closed || width<=0 || height<=0)return
        redraw.longValue
        val content=scene.content?:return
        val meters=content.convertSize(Vector3(width.toFloat(),height.toFloat(),0f),ViewCoordinateSpace.Local,scene.owner)
        val w=kotlin.math.abs(meters.x);val h=kotlin.math.abs(meters.y)
        if(w<=0 || h<=0)return
        var output=target
        if(output==null || output.width!=width || output.height!=height || output.widthM!=w || output.heightM!=h) {
            val previous=output
            output=Target(scene,width,height,w,h) {if(!closed)redraw.longValue++}
            output.material.setDepthTest(!focused)
            target=output;drawable.components.set(VideoComponent(output.mesh,output.material))
            previous?.let {retired+=it to (scene.presentationFrame+2)}
        }
        val node=RenderNode("host-ui-recording").apply {setPosition(0,0,width,height)}
        val canvas=node.beginRecording(width,height)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        val checkpoint=if(mask!=null || previousMask!=null || alpha<1f)canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),
            Paint().apply {this.alpha=(alpha.coerceIn(0f,1f)*255).toInt()})else canvas.save()
        // Recording a hardware layer into another hardware canvas does not read pixels back.
        CanvasDrawScope().draw(density,direction,Canvas(canvas),Size(width.toFloat(),height.toFloat())) {drawLayer(layer)}
        if(mask!=null || previousMask!=null)canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),Paint().apply {
            shader=maskShader.shader(mask,width.toFloat(),height.toFloat(),previous=previousMask,blend=maskBlend);blendMode=BlendMode.DST_OUT
        })
        canvas.restoreToCount(checkpoint)
        node.endRecording()
        val frame=Frame(output,node) {if(!closed && target===output){output.framed=true;onCommit()}}
        synchronized(lock) {
            latest?.node?.discardDisplayList();latest=frame
            if(queued)return
            queued=true
        }
        scene.hostRasterExecutor.execute(::drain)
    }
    private fun drain() {
        val frame=synchronized(lock){val next=latest;latest=null;next}
        if(frame!=null) {
            try {frame.target.render(frame.node) {handler.post(frame.commit)}}
            catch(error: Exception) {
                frame.target.discardIfUnused(frame.node)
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
        scene.hostRasterExecutor.execute(::drain)
    }
    override fun close() {
        if(closed)return
        scene.uiInput.retire(this)
        hitLease?.close();hitLease=null
        closed=true;hoverPosition=null;gazePosition=null
        synchronized(lock){latest?.node?.discardDisplayList();latest=null}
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
