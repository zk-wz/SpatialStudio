package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog

/** Shared input-free grey lattice rendering for track resize helpers and the canopy reference surface. */
internal class ShellGridMeshPresentation(scene: ImmersiveScene,private val name: String,outline: Boolean = false) : AutoCloseable {
    val stackId=scene.nextRegionId()
    private val root=Entity().also {scene.owner.addChild(it);it.components.set(TransformComponent())}
    private val visual=Entity().also {root.addChild(it);it.enabled=false}
    private val baseAlpha=if(outline).55f else .34f
    private var opacity=1f
    private val material=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.48f,.50f,.53f,baseAlpha));setOpacity(baseAlpha)
        setCullingMode(MaterialCullingMode.NONE);setDepthWrite(false);setDepthTest(false);toGlobal()
    }
    private val layers=scene.drawLayers
    private val draw=layers.register(visual,stackId,{null}) {0L}
    private val deformable=outline
    private var mesh: MeshResource?=null
    private var geometryKey: Any?=null
    private var pose: ShellPose?=null
    private var closed=false
    var visible=false;private set

    fun update(key: Any?,pose: ShellPose?,opacity: Float=1f,geometry: ()->ShellPlanarMesh?) {
        if(closed)return
        if(key==null || pose==null) {visible=false;visual.enabled=false;return}
        if(key!=geometryKey) {
            val geometry=geometry()
            val current=mesh
            if(deformable && current!=null && geometry!=null) {
                if(current.replaceWithMeshModel(MeshModel(geometry.positions,geometry.indices))) {
                    visual.components.get<ModelComponent>()!!.mesh=current
                    layers.refresh(visual);geometryKey=key
                } else StructuredLog.event(LogLevel.ERROR,Component.WINDOW_HOST,"desktop_grid",
                    fields=mapOf("stage" to "update_failed"))
            } else {
                geometryKey=key;visual.enabled=false
                mesh=geometry?.let {MeshResource.createWithMeshModel(MeshModel(it.positions,it.indices),name=name).also {it.toGlobal()}}
                mesh?.let {visual.components.set(ModelComponent(it,material));layers.refresh(visual)}
                if(mesh==null)StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"desktop_grid",
                    fields=mapOf("stage" to "budget","limit" to ShellPlanarGrid.MAX_QUADS.toString()))
                current?.close()
            }
        }
        if(this.pose!=pose) {
            this.pose=pose
            root.components.get<TransformComponent>()!!.apply {
                position=pose.position;quaternion=pose.rotation;scaleVector=Vector3(pose.scale)
            }
        }
        updateOpacity(opacity)
    }
    fun updateOpacity(value: Float) {
        if(closed)return
        if(opacity!=value) {opacity=value;material.setOpacity(baseAlpha*value)}
        visible=mesh!=null && value>0f;visual.enabled=visible
    }
    fun clearGeometry() {
        visible=false;visual.enabled=false;mesh?.close();mesh=null;geometryKey=null
    }
    override fun close() {
        if(closed)return
        closed=true;visible=false;visual.enabled=false
        draw.close();mesh?.close();mesh=null;material.close();visual.destroy();root.destroy()
    }
}
