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

/** Frozen for one size gesture, with the opposite corner as the planar grid origin. */
internal data class ShellResizeGrid(val pose: ShellPose,val x0: Double,val x1: Double,val y0: Double,val y1: Double)

/** One planar resize helper; no container surface, workspace input or movable component. */
internal class ShellResizeGridPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    val stackId=scene.nextRegionId()
    private val root=Entity().also {scene.owner.addChild(it)}
    private val visual=Entity().also {root.addChild(it)}
    private val material=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.48f,.50f,.53f,.34f));setOpacity(.34f)
        setCullingMode(MaterialCullingMode.NONE);setDepthWrite(false);setDepthTest(false);toGlobal()
    }
    private val draw=scene.drawLayers.register(visual,stackId,{null}) {0L}
    private data class Key(val x0: Double,val x1: Double,val y0: Double,val y1: Double)
    private var key: Key?=null
    private var mesh: MeshResource?=null
    private var pose: ShellPose?=null
    private var closed=false
    var visible=false;private set

    init {root.components.set(TransformComponent());visual.enabled=false}

    fun update(grid: ShellResizeGrid?) {
        if(closed)return
        visible=grid!=null
        if(grid==null) {visual.enabled=false;return}
        val next=Key(grid.x0,grid.x1,grid.y0,grid.y1)
        if(next!=key) {
            key=next
            visual.enabled=false
            val old=mesh
            val geometry=ShellPlanarGrid.planeLines(grid.x0,grid.x1,grid.y0,grid.y1,
                ShellDesktopDefaults.SNAP_STEP_M,.0015)
            mesh=geometry?.let {MeshResource.createWithMeshModel(MeshModel(it.positions,it.indices),
                name="resize-planar-grid").also {it.toGlobal()}}
            mesh?.let {visual.components.set(ModelComponent(it,material));scene.drawLayers.refresh(visual)}
            if(mesh==null)StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"desktop_grid",
                fields=mapOf("stage" to "budget","limit" to ShellPlanarGrid.MAX_QUADS.toString()))
            old?.close()
        }
        if(pose!=grid.pose) {
            pose=grid.pose
            root.components.get<TransformComponent>()!!.apply {
                position=grid.pose.position;quaternion=grid.pose.rotation;scaleVector=Vector3(grid.pose.scale)
            }
        }
        visual.enabled=mesh!=null
    }

    override fun close() {
        if(closed)return
        closed=true;visible=false;visual.enabled=false
        draw.close();mesh?.close();mesh=null;material.close();visual.destroy();root.destroy()
    }
}
