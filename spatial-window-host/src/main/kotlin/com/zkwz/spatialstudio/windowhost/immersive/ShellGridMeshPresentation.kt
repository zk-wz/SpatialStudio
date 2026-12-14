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

/** Draws input-free grid lines and curved outlines on the common Stage draw stack. */
internal class ShellGridMeshPresentation(scene: ImmersiveScene,private val name: String,
    private val deformable: Boolean = false,
    private val glassFace: Boolean = false) : AutoCloseable {
    val stackId=scene.nextRegionId()
    private val root=Entity().also {scene.owner.addChild(it);it.components.set(TransformComponent())}
    private val visual=Entity().also {root.addChild(it);it.enabled=false}
    private var opacity=1f
    private val appliedAlpha = if (glassFace) 1f else ShellPreviewAppearance.gridAlpha
    private val material = if (glassFace) scene.resources.createCanopyGlassMaterial()
        else UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            val color = ShellPreviewAppearance.grid
            setBaseColor(Color4(color.red, color.green, color.blue, 1f))
            setOpacity(appliedAlpha)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE);setDepthWrite(false);setDepthTest(false);toGlobal()
        }
    private val layers=scene.drawLayers
    private val draw=layers.register(visual,stackId,{null}) {0L}
    private var mesh: MeshResource?=null
    private var geometryKey: Any?=null
    private var pose: ShellPose?=null
    private var closed=false
    var visible=false;private set

    fun update(key: Any?,pose: ShellPose?,opacity: Float=1f,geometry: ()->ShellPlanarMesh?) {
        if(closed)return
        if(key==null || pose==null) {setVisible(false);return}
        if(key!=geometryKey) {
            val geometry=geometry()
            val current=mesh
            val model=geometry?.let {
                val uv = it.uv0
                if (uv == null) MeshModel(it.positions,it.indices) else MeshModel(it.positions,it.indices,uv0=uv)
            }
            if (deformable && current != null && model != null && current.replaceWithMeshModel(model)) {
                visual.components.get<ModelComponent>()!!.mesh=current
                layers.refresh(visual)
            } else {
                setVisible(false)
                mesh=model?.let {MeshResource.createWithMeshModel(it,name=name).also {it.toGlobal()}}
                mesh?.let {visual.components.set(ModelComponent(it,material));layers.refresh(visual)}
                if(mesh==null)StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"desktop_grid",
                    fields=mapOf("stage" to "budget","limit" to ShellPlanarGrid.MAX_QUADS.toString()))
                current?.close()
            }
            geometryKey=key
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
        if(opacity!=value) {opacity=value;material.setOpacity(appliedAlpha*value)}
        setVisible(mesh!=null && value>0f)
    }
    private fun setVisible(value: Boolean) {
        if(visible==value)return
        visual.enabled=value
        visible=value
    }
    fun hasGeometry(key: Any) = key == geometryKey
    override fun close() {
        if(closed)return
        closed=true;visible=false;visual.enabled=false
        draw.close();mesh?.close();mesh=null;material.close();visual.destroy();root.destroy()
    }
}
