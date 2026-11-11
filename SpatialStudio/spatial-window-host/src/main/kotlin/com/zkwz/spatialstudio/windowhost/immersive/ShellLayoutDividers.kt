package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

/** Finite visible-layout controls; no per-cell entities and no content resize before release. */
internal class ShellLayoutDividers(private val scene: ImmersiveScene, private val region: ShellRegionPresentation) : AutoCloseable {
    private sealed interface Edit {
        data class Width(val row: ShellWorkspaceId, val column: ShellColumnId, val cells: Int) : Edit
        data class Height(val id: WindowId, val cells: Int) : Edit
    }
    private data class Spec(val key: Any, val edit: Edit, val pose: ShellPose, val vertical: Boolean)
    private inner class Divider(val spec: Spec) : AutoCloseable {
        val entity = Entity()
        private val visual = Entity()
        private val geometry = ModelGeometry(64, 64, 1, if(spec.vertical).024f else .16f, if(spec.vertical).16f else .024f)
        private val visualGeometry = ModelGeometry(64,64,1,.16f,.16f)
        private var gpu: ModelControlVisual? = null
        private var hit: AutoCloseable? = null
        private var draw: AutoCloseable? = null
        private val component: ShellComponentLease
        val hitActive get()=hit!=null
        init {
            region.root.addChild(entity); entity.addChild(visual)
            entity.components.get<TransformComponent>()!!.apply {position=spec.pose.position;quaternion=spec.pose.rotation}
            visual.components.get<TransformComponent>()!!.scaleVector=Vector3(geometry.widthM/.16f,geometry.heightM/.16f,1f)
            visual.components.set(OpacityControllerComponent(.65f))
            component=scene.components.register(ShellComponentSpec("divider-${spec.key}",region.target,ShellComponentKind.SHARED_SEPARATOR,
                {scene.regionDividerContext(region)}) { exposure ->
                entity.enabled=exposure!=ShellComponentExposure.NONE
                if(exposure==ShellComponentExposure.INTERACTIVE) {
                    if(hit==null)hit=scene.hitPlanes.register("divider-hit-${spec.key}",region.id,entity,{geometry},{entity.enabled && gpu?.prepared==true},
                        order={3L},depthM=ShellFrameLayout.GRAB_DEPTH_M)
                } else {hit?.close();hit=null}
                if(exposure!=ShellComponentExposure.NONE) {
                    if(draw==null)draw=scene.drawLayers.register(visual,region.id,{visualGeometry}) {3L}
                    if(gpu==null)gpu=ModelControlVisual(scene.occlusion.controlExecutor,visual,
                        scene.resources.controlSquareMesh(.16f),scene.resources.takeControlTarget(ModelControlAppearance.GLOW_CORNER),ModelContours.rectangle,
                        Color.rgb(216,224,236),ModelControlAppearance.GLOW_CORNER)
                } else {draw?.close();draw=null;gpu?.close();gpu=null}
            })
        }
        fun tick() {
            gpu?.draw(null,grabbed=held===this)
            visual.components.get<OpacityControllerComponent>()?.opacity=if(held===this)1f else .65f
        }
        override fun close() {component.close();hit?.close();draw?.close();gpu?.close();entity.destroy()}
    }
    private val entries=LinkedHashMap<Any,Divider>()
    private var lastPlan: ShellDesktopPlan?=null
    private var arranging=false
    private var held: Divider?=null
    private var delta=Vector3.ZERO
    private var lastCells=0
    val hitCount get()=entries.values.count {it.hitActive}
    fun owns(entity: Entity)=entries.values.any {it.entity===entity}
    fun sync(plan: ShellDesktopPlan?) {
        val state=scene.shell.desktop.state.value
        if(held!=null && (state.mode!=ShellDesktopMode.TILED || !state.arranging ||
                when(val edit=held!!.spec.edit) {
                    is Edit.Width->state.rows.none {row ->row.id==edit.row && row.columns.any {it.id==edit.column}}
                    is Edit.Height->edit.id !in state.membership
                }))end(true)
        if(held!=null || lastPlan===plan && arranging==state.arranging)return
        lastPlan=plan;arranging=state.arranging
        entries.values.forEach {it.close()};entries.clear()
        if(plan==null || state.mode!=ShellDesktopMode.TILED || !state.arranging)return
        val projected=(plan.windows as? ShellProjectedWindows)?.projected?.values?:plan.windows.values
        val visible=projected.filter {it.interactive}.associateBy {it.id}
        val row=state.rows.firstOrNull {it.id==state.activeRow}?:return
        for(column in row.columns) {
            val members=column.members.mapNotNull {slot ->visible[slot.id]?.let {slot to it}}
            if(members.isEmpty())continue
            val first=members.first().second
            val fact=scene.shell.facts(first.id)?:continue
            val windowPose=checkNotNull(first.pose)
            val widthPose=plan.reference.relative(windowPose.compose(ShellPose(Vector3(fact.widthM.toFloat()/2+.02f,0f,.006f))))
            val widthSpec=Spec("width-${column.id.raw}",Edit.Width(row.id,column.id,column.widthCells),widthPose,true)
            entries[widthSpec.key]=Divider(widthSpec)
            for((slot,window) in members) {
                val memberFact=scene.shell.facts(slot.id)?:continue
                val pose=plan.reference.relative(checkNotNull(window.pose).compose(
                    ShellPose(Vector3(0f,-memberFact.heightM.toFloat()/2-.02f,.006f))))
                val spec=Spec("height-${slot.id.raw}",Edit.Height(slot.id,slot.heightCells),pose,false)
                entries[spec.key]=Divider(spec)
            }
        }
    }
    fun begin(entity: Entity): Boolean {
        val divider=entries.values.firstOrNull {it.entity===entity}?:return false
        held=divider;delta=Vector3.ZERO
        lastCells=when(val edit=divider.spec.edit) {is Edit.Width->edit.cells;is Edit.Height->edit.cells}
        return true
    }
    fun drag(amount: Vector3): Boolean {
        val divider=held?:return false
        delta+=divider.spec.pose.rotation.conjugate().rotateVector(region.pose.rotation.conjugate().rotateVector(amount))
        val edit=divider.spec.edit
        val cells=when(edit) {
            is Edit.Width->{
                val range=scene.shell.legalWidthCells(edit.row,edit.column) ?: edit.cells..edit.cells
                (edit.cells+(delta.x/ShellDesktopDefaults.CELL_M).roundToInt()).coerceIn(range.first,range.last)
            }
            is Edit.Height->{
                val range=scene.shell.legalHeightCells(edit.id) ?: edit.cells..edit.cells
                (edit.cells-(delta.y/ShellDesktopDefaults.CELL_M).roundToInt()).coerceIn(range.first,range.last)
            }
        }
        if(cells!=lastCells) {
            lastCells=cells
            scene.shell.request(when(edit) {
                is Edit.Width->ShellDesktopCommand.ResizeColumn(edit.row,edit.column,cells)
                is Edit.Height->ShellDesktopCommand.ResizeMember(edit.id,cells)
            })
            if(scene.shell.result is ShellCommandResult.Rejected)scene.shell.cancelPreview()
        }
        return true
    }
    fun end(cancelled: Boolean): Boolean {
        if(held==null)return false
        held=null;lastPlan=null
        if(cancelled)scene.shell.cancelPreview()
        else if(scene.shell.applyPreview() is ShellCommandResult.Rejected)scene.shell.cancelPreview()
        return true
    }
    fun tick() {entries.values.forEach {it.tick()}}
    override fun close() {held=null;entries.values.forEach {it.close()};entries.clear()}
}
