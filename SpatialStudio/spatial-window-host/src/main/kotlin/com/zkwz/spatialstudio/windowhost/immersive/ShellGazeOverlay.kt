package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Authorized gaze presentation only. The delayed point is never read by input dispatch. */
internal class ShellGazeOverlay(private val scene: ImmersiveScene) : AutoCloseable {
    private val node=Entity().also {scene.owner.addChild(it);it.enabled=false}
    private val opacity=OpacityControllerComponent(0f).also {node.components.set(it)}
    private val visual=ModelControlVisual(scene.occlusion.controlExecutor,node,scene.resources.controlSquareMesh(CURSOR_SIZE_M),
        scene.resources.takeControlTarget(ModelControlAppearance.GAZE_DOT),emptyList(),Color.BLACK,ModelControlAppearance.GAZE_DOT)
    private val geometry=ModelGeometry(64,64,1,CURSOR_SIZE_M,CURSOR_SIZE_M)
    private var drawLease: AutoCloseable?=null
    private var drawFamily: Any?=null
    private val motion=ShellGazeMotion()
    private var targetKey: Any?=null
    private var targetPlane: Entity?=null
    private var lastTime=0L
    private var closed=false

    fun update(hit: ModelHit?,raster: ModelHostRaster?,origin: Vector3?,point: Vector3?,time: Long,sampledAt: Long) {
        if(closed)return
        val window=hit?.window?:raster?.owner?.let(scene.windows::get)
        if(origin==null || point==null || hit?.control?.let {it!=ModelControl.CONTENT}==true ||
            window?.let {it.minimized || !it.contentInteractive || !scene.shell.isInteractive(it.id)}==true ||
            raster?.let {!it.visible || it.owner?.let {id ->!scene.hostInputEnabled(it.key,id)}==true}==true) {
            hide();return
        }
        val plane=raster?.presentationPlane?:window?.plane
        val geometry=raster?.presentationGeometry?:window?.contentGeometry
        val key=raster?.key?:window?.id
        if(plane==null || geometry==null || key==null) {hide();return}
        val a=plane.convertPositionFrom(origin,scene.owner)
        val b=plane.convertPositionFrom(point,scene.owner)
        val dz=b.z-a.z
        if(!dz.isFinite() || abs(dz)<.00001f) {hide();return}
        val t=-a.z/dz
        val local=a+(b-a)*t
        if(t<=0f || !geometry.contains(local)) {hide();return}
        // The plane is the full texture; only the committed visible body may show the cursor.
        if(window!=null) {
            val (px,py)=geometry.pixels(local)
            if(!window.visiblePixels(androidx.compose.ui.geometry.Offset(px,py))) {hide();return}
        }
        if(targetKey!=key || targetPlane!==plane) {
            motion.reset();targetKey=key;targetPlane=plane;opacity.opacity=0f
        }
        val delta=local-a
        val distance=sqrt(delta.x*delta.x+delta.y*delta.y+delta.z*delta.z)
        motion.sample(local.x,local.y,distance,sampledAt)
        motion.advance(time)
        if(!motion.visible) {node.enabled=false;return}
        val position=plane.convertPositionTo(Vector3(
            motion.x.coerceIn(-geometry.widthM/2f,geometry.widthM/2f),
            motion.y.coerceIn(-geometry.heightM/2f,geometry.heightM/2f),.005f),scene.owner)
        val rotation=plane.convertRotationTo(Quat(),scene.owner)
        val transform=checkNotNull(node.components.get<TransformComponent>())
        if(transform.position!=position)transform.position=position
        if(transform.quaternion!=rotation)transform.quaternion=rotation
        val worldDelta=position-origin
        val scale=(sqrt(worldDelta.x*worldDelta.x+worldDelta.y*worldDelta.y+worldDelta.z*worldDelta.z)/2f).coerceIn(.5f,4f)
        if(transform.scaleVector.x!=scale)transform.scaleVector=Vector3(scale)
        val dt=if(lastTime==0L).016f else ((time-lastTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        opacity.opacity+=(.92f-opacity.opacity)*(1f-exp(-dt/.06f))
        node.enabled=true
        if(drawLease==null || drawFamily!=window?.id) {
            drawLease?.close();drawFamily=window?.id
            drawLease=scene.drawLayers.register(node,drawFamily,{if(node.enabled)geometry else null}) {3_000_001L}
        }
        lastTime=time
    }

    fun hide() {
        node.enabled=false;opacity.opacity=0f
        targetKey=null;targetPlane=null;lastTime=0L;motion.reset()
    }

    override fun close() {
        if(closed)return
        hide();closed=true;drawLease?.close();drawLease=null;visual.close()
        node.removeFromParent();node.destroy()
    }

    private companion object {
        const val CURSOR_SIZE_M=.020f // Quad and its local-plane geometry must stay the same physical size.
    }
}
