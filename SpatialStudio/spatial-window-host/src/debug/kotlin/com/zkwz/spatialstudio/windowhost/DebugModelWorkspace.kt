package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.json.JSONArray
import org.json.JSONObject
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * Debug-only metadata, typed desktop commands and bounded resize controls. No input text, pixels,
 * titles, private file paths or head/eye samples.
 */
object DebugModelWorkspace {
    fun state(host: SpatialWindowHost): JSONObject {
        val scene=host.workspace.presenter as? ImmersiveScene
        return JSONObject().put("newWindowPreparation",JSONObject().put("spareControls",scene?.resources?.spareControlCount?:0))
            .put("stageMode",host.workspace.state.value.mode.name).put("attached",scene!=null)
            .put("presentationReady",scene?.presentationReady==true)
            .put("head",scene?.let {JSONObject(it.headReadiness())})
            .put("desktop",desktopState(host,scene))
            .put("handProximity",scene?.let {JSONObject(it.handProximity.status())})
            .put("hostInput",scene?.let {JSONObject().put("captured",it.uiInput.hasCapture)
                .put("arbiter",it.interactions.capture?.owner?.name).put("focused",it.focused?.raw)})
            .put("hostRasterKeys",JSONArray().apply {scene?.hostRasters?.keys?.forEach {put(it.toString())}})
            .put("ownerTrackedSurfaceTargets",scene?.let(::surfaceTargets))
            .put("windows",JSONArray().apply {scene?.windows?.values?.forEach {w ->
                put(JSONObject().put("windowId",w.id.raw)
                    .put("host",w.hostContent!=null).put("minimized",w.minimized).put("phase",w.resizePhase.name)
                    .put("alpha",w.contentAlpha.toDouble()).put("width",w.geometry.widthPx).put("height",w.geometry.heightPx)
                    .put("contentWidth",w.contentGeometry.widthPx).put("contentHeight",w.contentGeometry.heightPx)
                    .put("geometryRevision",w.geometry.revision).put("contentRevision",w.contentGeometry.revision)
                    .put("prepared",w.currentContentPrepared)
                    .put("desktopAlpha",w.desktopAlpha.toDouble()).put("titleFrameReady",w.titleDragReady)
                    .put("chromeVisible",w.chromeVisible).put("chromeState",JSONObject(w.chromeState())).put("rootEnabled",w.root.enabledInHierarchy)
                    .put("title",scene.hostRasters[scene.chromeKey(w.id,ModelChromePart.TITLE)]?.let {title ->
                        JSONObject().put("bound",title.presentationPlane!=null).put("panelVisible",scene.panelVisible(title.key))
                            .put("enabled",title.hitEntity.enabledInHierarchy).put("hasTarget",title.presentationGeometry!=null).put("framePrepared",title.framePrepared)
                    })
                    .put("handoffBlocked",scene.shell.presentationBlocked(w.id))
                    .put("transitionAffected",scene.shell.transitions.affects(w.id)).put("desktopInputEnabled",scene.shell.isInteractive(w.id))
                    .put("targetsCreated",w.targetsCreated).put("contentFrame",w.hostContent!=null || w.firstContentFrame).put("hostDrawWidth",w.hostDrawWidth).put("hostDrawHeight",w.hostDrawHeight).put("panels",scene.panels.entries.values.count {it.owner==w.id})
                    .put("canResize",w.canResize).put("fixed",w.sizing.isFullyFixed).put("resizeControls",w.resizeControlsVisible)
                    .put("hitLeases",w.frame.activeHitLeases).put("occlusionLeases",w.frame.activeOcclusionLeases)
                    .put("drawLeases",w.frame.activeDrawLeases).put("gpuLeaves",w.frame.activeGpuLeaves)
                    .put("hostBodyInitializations",w.hostBodyInitializations).put("hostFrames",w.hostFrames)
                    .put("bodyKey",scene.contentKey(w.id)).put("bodyRaster",scene.bodyRaster(w.id)!=null)
                    .put("placed",w.placed).put("contentInteractive",w.contentInteractive)
                    .put("bodyVisible",scene.bodyRaster(w.id)?.visible==true)
                    .put("bodyInputEnabled",scene.bodyRaster(w.id)?.let(scene::rasterInputEnabled)==true)
                    .put("bodyInputAttached",scene.bodyRaster(w.id)?.inputView?.isAttachedToWindow==true)
                    .put("blocked",scene.panels.modal(w.id) || w.resizePhase!=ModelResizeMotion.Phase.IDLE || !w.contentInteractive)
                    .put("hostDensityScale",w.hostDensityScale.toDouble())
                    .put("uiViewWidth",w.hostUiView?.width?:0).put("uiViewHeight",w.hostUiView?.height?:0))
            }}).put("panels",JSONArray().apply {scene?.panels?.entries?.values?.forEach {p ->
                put(JSONObject().put("key",p.key.toString()).put("width",p.size.width).put("height",p.size.height)
                    .put("alpha",p.alpha.toDouble()).put("progress",p.visualProgress.toDouble()))
            }})
    }

    private fun surfaceTargets(scene: ImmersiveScene): JSONObject {
        val linux=ModelSurfaceTargets()
        val host=ModelSurfaceTargets()
        scene.windows.values.forEach {it.countSurfaceTargets(linux)}
        scene.hostRasters.values.forEach {it.countSurfaceTargets(host)}
        fun bucket(value: ModelSurfaceTargets.Bucket)=JSONObject().put("count",value.count).put("pixels",value.pixels)
        fun census(value: ModelSurfaceTargets)=JSONObject().put("active",bucket(value.active))
            .put("candidate",bucket(value.candidate)).put("awaitingRetirement",bucket(value.awaitingRetirement))
        return JSONObject().put("linuxBodies",census(linux)).put("hostRasters",census(host))
    }

    private fun poseJson(value: ShellPose)=JSONObject()
        .put("position",JSONArray(listOf(value.position.x,value.position.y,value.position.z)))
        .put("rotation",JSONArray(listOf(value.rotation.x,value.rotation.y,value.rotation.z,value.rotation.w)))
        .put("scale",value.scale.toDouble())

    private fun protectionNames(bits: Int)=ShellResidencyProtection.entries.filter {bits and (1 shl it.ordinal)!=0}.map {it.name}

    /** desktopSchemaVersion 3 (one window per column): topology, real facts, components, transition, residency and real lease counts. */
    private fun desktopState(host: SpatialWindowHost,scene: ImmersiveScene?): JSONObject {
        val snapshot=host.workspace.desktop.state.value
        val registry=host.registry.windows.value
        val facts=if(scene==null) emptyMap() else registry.keys.mapNotNull {id ->scene.shell.facts(id)?.let {id to it}}.toMap()
        val components=scene?.components?.snapshot().orEmpty()
        val componentsByWindow=components.groupBy {(it.first as? ShellTargetId.Window)?.id}
        val windows=scene?.windows?.values?.toList().orEmpty()
        val scheduler=scene?.scheduler
        val rows=JSONArray().apply {snapshot.rows.forEach {row ->
            put(JSONObject().put("workspace",row.id.raw).put("focusU",row.focusU).put("columns",JSONArray().apply {row.columns.forEach {column ->
                val slot = column.slot
                put(JSONObject().put("column", column.id.raw).put("windowId", slot.id.raw)
                    .put("heightCells", slot.heightCells).put("widthCells", slot.widthCells))
            }}))
        }}
        val tasks=JSONArray().apply {snapshot.tasks.forEach {task ->
            put(JSONObject().put("task",task.id.raw).put("members",JSONArray().apply {task.members.forEach {member ->
                put(JSONObject().put("windowId",member.id.raw).put("xM",member.xM).put("yM",member.yM))
            }}))
        }}
        val members=JSONArray().apply {registry.forEach {(id,record) ->
            val membership=snapshot.membership[id]
            val tiled=membership as? ShellMembership.Tiled
            val focus=membership as? ShellMembership.Focus
            val canopy=snapshot.canopy.firstOrNull {it.id==id}
            val column=tiled?.let {owner ->snapshot.rows.firstOrNull {it.id==owner.workspace}?.columns?.firstOrNull {it.id==owner.column}}
            val slot=column?.slot
            val taskMember=focus?.let {owner ->snapshot.tasks.firstOrNull {it.id==owner.task}?.members?.firstOrNull {it.id==id}}
            val fact=facts[id]
            val window=scene?.windows?.get(id)
            put(JSONObject().put("windowId",id.raw).put("registryState",record.state.name)
                .put("generation",record.generation).put("presentationRevision",record.presentationRevision)
                .put("membership",when(membership) {is ShellMembership.Tiled->"tiled";is ShellMembership.Focus->"focus";is ShellMembership.Canopy->"canopy";null->"freeform"})
                .put("workspace",tiled?.workspace?.raw?:JSONObject.NULL).put("column",tiled?.column?.raw?:JSONObject.NULL)
                .put("heightCells",slot?.heightCells?:JSONObject.NULL).put("task",focus?.task?.raw?:JSONObject.NULL)
                .put("xM",taskMember?.xM?:JSONObject.NULL).put("yM",taskMember?.yM?:JSONObject.NULL)
                .put("canopyWorkspace",canopy?.workspace?.let {it.ordinal+1}?:JSONObject.NULL).put("canopyX",canopy?.x?:JSONObject.NULL).put("canopyY",canopy?.y?:JSONObject.NULL)
                .put("canopyWidth",canopy?.width?:JSONObject.NULL).put("canopyHeight",canopy?.height?:JSONObject.NULL)
                .put("realWidth",fact?.sizing?.width?:JSONObject.NULL).put("realHeight",fact?.sizing?.height?:JSONObject.NULL)
                .put("minWidth",fact?.sizing?.minWidth?:JSONObject.NULL).put("maxWidth",fact?.sizing?.maxWidth?:JSONObject.NULL)
                .put("minHeight",fact?.sizing?.minHeight?:JSONObject.NULL).put("maxHeight",fact?.sizing?.maxHeight?:JSONObject.NULL)
                .put("pixelsPerMeter",fact?.pixelsPerMeter?.toDouble()?:JSONObject.NULL)
                .put("pose",fact?.let {poseJson(it.pose)}?:JSONObject.NULL)
                .put("minimized",fact?.minimized?:(record.visibility==0))
                .put("contentReady",fact?.contentReady?:false).put("instanceReady",record.contentReady)
                .put("instanceFrame",window?.let {it.hostContent!=null || it.firstContentFrame}?:false)
                .put("resizePhase",window?.resizePhase?.name?:JSONObject.NULL)
                .put("preparation",window?.let {JSONObject(it.preparationDiagnostics())})
                .put("modal",fact?.modal?:false).put("captured",fact?.captured?:false)
                .put("guestDrag",fact?.guestDrag?:false).put("resizing",fact?.resizing?:false)
                .put("componentRole",window?.let {scene?.shell?.componentContext(it)?.role?.name}?:JSONObject.NULL)
                .put("media",host.contentSessions.mediaSnapshot(id)?.let {media ->
                    JSONObject().put("state",media.state.name).put("positionMs",media.positionMs).put("durationMs",media.durationMs)
                        .put("width",media.width).put("height",media.height)
                })
                .put("components",JSONArray().apply {componentsByWindow[id].orEmpty().forEach {entry ->
                    put(JSONObject().put("kind",entry.second.name).put("exposure",entry.third.name))
                }}))
        }}
        val residency=JSONArray().apply {scene?.shell?.residency?.snapshot()?.forEach {(id,value) ->
            put(JSONObject().put("windowId",id.raw).put("state",value.first.name).put("protectionBits",value.second)
                .put("protection",JSONArray(protectionNames(value.second))))
        }}
        val transitions=scene?.shell?.transitions
        return JSONObject().put("desktopSchemaVersion",3)
            .put("mode",snapshot.mode.name).put("revision",snapshot.revision)
            .put("canopyBounds",if(snapshot.mode==ShellDesktopMode.CANOPY)JSONObject()
                .put("left",ShellCanopyBounds.LEFT).put("right",ShellCanopyBounds.RIGHT)
                .put("bottom",ShellCanopyBounds.BOTTOM).put("top",ShellCanopyBounds.TOP)
                .put("width",ShellCanopyBounds.WIDTH).put("height",ShellCanopyBounds.HEIGHT) else JSONObject.NULL)
            .put("activeRow",snapshot.activeRow?.raw?:JSONObject.NULL).put("activeTask",snapshot.activeTask?.raw?:JSONObject.NULL)
            .put("activeCanopy",if(snapshot.mode==ShellDesktopMode.CANOPY)snapshot.activeCanopy.ordinal+1 else JSONObject.NULL)
            .put("selected",snapshot.selected?.raw?:JSONObject.NULL)
            .put("rows",rows).put("tasks",tasks).put("windows",members).put("residency",residency)
            .put("transition",JSONObject().put("phase",transitions?.phase?.name?:"IDLE")
                .put("id",transitions?.transitionId?:0L).put("failure",transitions?.failure?.name?:JSONObject.NULL)
                .put("detail",transitions?.failureDetail?:JSONObject.NULL)
                .put("windowId",transitions?.failureWindow?.raw?:JSONObject.NULL))
            .put("frozenFrames",JSONObject().put("cached",scene?.frozenFrames?.count?:0)
                .put("allocatedImages",scene?.frozenFrames?.allocatedImages?:0)
                .put("transfers",scene?.frozenFrames?.transferCount?:0)
                .put("reservedBytes",scene?.frozenFrames?.bytes?:0L).put("queueBufferLimit",2)
                .put("allocationMeasured",false)
                .put("images",JSONArray().apply {scene?.frozenFrames?.cachedImages()?.forEach {(id,width,height) ->
                    put(JSONObject().put("windowId",id.raw).put("width",width).put("height",height))
                }}))
            .put("components",JSONArray().apply {components.forEach {entry ->
                val target=entry.first
                put(JSONObject().put("owner",when(target) {is ShellTargetId.Window->target.id.raw;is ShellTargetId.Region->"region:${target.id.raw}"})
                    .put("ownerKind",if(target is ShellTargetId.Region)"region" else "window")
                    .put("kind",entry.second.name).put("exposure",entry.third.name))
            }})
            .put("counts",JSONObject().put("schedulerTargets",scheduler?.targetCount?:0).put("schedulerLeases",scheduler?.leaseCount?:0)
                .put("schedulerMotions",scheduler?.motionCount?:0).put("schedulerObservers",scheduler?.observerCount?:0)
                .put("directLeases",scheduler?.leases(ShellPoseDriver.DIRECT)?:0)
                .put("resizeLeases",scheduler?.leases(ShellPoseDriver.RESIZE)?:0)
                .put("accessoryLeases",scheduler?.leases(ShellPoseDriver.ACCESSORY)?:0)
                .put("desktopLeases",scheduler?.leases(ShellPoseDriver.DESKTOP)?:0)
                .put("componentLeases",scene?.components?.leaseCount?:0)
                .put("hitOwners",scene?.targets?.size?:0)
                .put("frameHitLeases",windows.sumOf {it.frame.activeHitLeases})
                .put("frameOcclusionLeases",windows.sumOf {it.frame.activeOcclusionLeases})
                .put("frameDrawLeases",windows.sumOf {it.frame.activeDrawLeases})
                .put("frameGpuLeaves",windows.sumOf {it.frame.activeGpuLeaves})
                .put("windows",windows.size).put("panels",scene?.panels?.entries?.size?:0)
                .put("residents",scene?.shell?.residency?.residentCount?:0)
                .put("residencyFailures",scene?.shell?.residency?.failures?.size?:0))
    }

    private fun rejected(reason: ShellPlanRejection)=JSONObject().put("status","rejected").put("accepted",false).put("reason",reason.name)
    private fun invalid(detail: String)=JSONObject().put("status","rejected").put("accepted",false).put("reason","INVALID_COMMAND").put("detail",detail)

    private fun commandResult(host: SpatialWindowHost,scene: ImmersiveScene,result: ShellCommandResult): JSONObject {
        val body=when(result) {
            is ShellCommandResult.Preview->JSONObject().put("status","preview").put("accepted",false).put("previewId",result.id)
                .put("mode",result.plan.topology.mode.name).put("affected",JSONArray(result.plan.affected.map {it.raw}))
                .put("planned",JSONArray().apply {result.plan.windows.values.forEach {window ->
                    put(JSONObject().put("windowId",window.id.raw).put("width",window.size.width).put("height",window.size.height)
                        .put("interactive",window.interactive).put("preview",window.preview).put("pose",window.pose?.let(::poseJson)?:JSONObject.NULL))
                }})
            is ShellCommandResult.Accepted->JSONObject().put("status","accepted").put("accepted",true).put("id",result.id)
            is ShellCommandResult.Rejected->rejected(result.reason).put("windows",JSONArray(result.windows.map {it.raw}))
            ShellCommandResult.Unchanged->JSONObject().put("status","unchanged").put("accepted",false)
        }
        return body.put("desktopRevision",host.workspace.desktop.state.value.revision)
            .put("transitionPhase",scene.shell.transitions.phase.name)
    }

    /**
     * Typed desktop entry point. Every external string is parsed/validated once here; no arbitrary
     * command names or IDs reach the controller. `accepted` only ever means "queued".
     */
    fun desktopCommand(host: SpatialWindowHost,args: android.os.Bundle?): JSONObject {
        val scene=host.workspace.presenter as? ImmersiveScene?:return rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE)
        val registry=host.registry.windows.value
        val snapshot=host.workspace.desktop.state.value
        val action=args?.getString("action").orEmpty()
        fun windowArg(raw: String?): WindowId? {
            val value=raw?.trim().orEmpty()
            if(value.isEmpty())return null
            return registry.keys.firstOrNull {it.raw==value}
        }
        fun windows(raw: String?): List<WindowId>? {
            if(raw.isNullOrBlank())return emptyList()
            val parsed=raw.split(',').filter {it.isNotBlank()}.map {windowArg(it)?:return null}
            return parsed.takeIf {it.distinct().size==it.size}
        }
        fun intArg(name: String,default: Int): Int? {
            val raw=args?.getString(name)?:return default
            if(raw.isBlank())return default
            return raw.toIntOrNull()?.takeIf {it>=0}
        }
        fun doubleArg(name: String): Double? =
            args?.getString(name)?.trim()?.toDoubleOrNull()?.takeIf {it.isFinite()}
        fun longArg(name: String): Long? =args?.getString(name)?.takeIf {it.isNotBlank()}?.toLongOrNull()
        fun destination(): ShellDestination? {
            val task=longArg("task")
            val workspace=longArg("workspace")
            if(args?.getString("task")?.isNotBlank()==true) {
                task?:return null
                if(snapshot.tasks.none {it.id.raw==task})return null
                return ShellDestination.Task(ShellTaskId(task),intArg("index",Int.MAX_VALUE)?:return null)
            }
            val workspaceId=if(workspace==null) null else {
                if(snapshot.rows.none {it.id.raw==workspace})return null
                ShellWorkspaceId(workspace)
            }
            val index=intArg("index",Int.MAX_VALUE)?:return null
            return ShellDestination.Workspace(workspaceId,index)
        }
        val command=when(action) {
            "join" -> {
                val ids=windows(args?.getString("ids"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                if(ids.isEmpty())return rejected(ShellPlanRejection.EMPTY_SELECTION)
                ShellDesktopCommand.Join(ids,destination()?:return invalid("destination"))
            }
            "remove" -> {
                val ids=windows(args?.getString("ids"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                if(ids.isEmpty())return rejected(ShellPlanRejection.EMPTY_SELECTION)
                ShellDesktopCommand.Remove(ids)
            }
            "create-task" -> {
                val ids=windows(args?.getString("ids"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                if(ids.isEmpty())return rejected(ShellPlanRejection.EMPTY_SELECTION)
                ShellDesktopCommand.CreateTask(ids)
            }
            "move" -> {
                val ids=windows(args?.getString("ids"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                if(ids.isEmpty())return rejected(ShellPlanRejection.EMPTY_SELECTION)
                ShellDesktopCommand.Move(ids,destination()?:return invalid("destination"))
            }
            "move_focus_member" -> {
                val id=windowArg(args?.getString("windowId"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val x=doubleArg("xM")?:return invalid("xM")
                val y=doubleArg("yM")?:return invalid("yM")
                ShellDesktopCommand.MoveFocusMember(id,x,y)
            }
            "select" -> ShellDesktopCommand.Select(windowArg(args?.getString("windowId"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW))
            "navigate" -> {
                val direction=DesktopAction.entries.firstOrNull {it.name==args?.getString("direction")}?:return invalid("direction")
                ShellDesktopCommand.Navigate(direction)
            }
            "minimize" -> ShellDesktopCommand.Minimize(windowArg(args?.getString("windowId"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW))
            "restore" -> ShellDesktopCommand.Restore(windowArg(args?.getString("windowId"))?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW))
            "apply" -> ShellDesktopCommand.Apply(longArg("previewId")?:return invalid("previewId"))
            "cancel" -> {
                scene.shell.cancelPreview()
                return commandResult(host,scene,scene.shell.result).put("status","cancelled").put("accepted",false)
            }
            else -> return invalid("action")
        }
        return commandResult(host,scene,scene.shell.request(command))
    }

    private fun raster(host: SpatialWindowHost,id: String,panel: String?): ModelHostRaster? {
        val scene=host.workspace.presenter as? ImmersiveScene?:return null
        return if(panel.isNullOrEmpty())scene.bodyRaster(WindowId(id)) else scene.hostRasters[panel]
    }
    private fun view(host: SpatialWindowHost,id: String,panel: String?): android.view.View? {
        val scene=host.workspace.presenter as? ImmersiveScene?:return null
        return raster(host,id,panel)?.inputView
            ?:scene.panels.entries.values.firstOrNull {it.key.toString()==panel}?.view
    }
    fun input(host: SpatialWindowHost,id: String,panel: String?,x: Float,y: Float,hover: String?): Boolean {
        val scene=host.workspace.presenter as? ImmersiveScene?:return false
        val raster=raster(host,id,panel)
        val view=view(host,id,panel)?:return false
        if(raster?.owner?.let {scene.hostInputEnabled(raster.key,it)}==false)return false
        val size=raster?.inputSize
        if(!view.isAttachedToWindow || x<0 || y<0 || x>=(size?.width?:view.width) || y>=(size?.height?:view.height))return false
        val origin=raster?.inputOrigin?:androidx.compose.ui.geometry.Offset.Zero
        val localX=x+origin.x
        val localY=y+origin.y
        val now=android.os.SystemClock.uptimeMillis()
        fun send(action: Int): Boolean {
            val event=if(hover==null)android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,localX,localY,0)
            else android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,1,
                arrayOf(android.view.MotionEvent.PointerProperties().apply {this.id=0;toolType=android.view.MotionEvent.TOOL_TYPE_MOUSE}),
                arrayOf(android.view.MotionEvent.PointerCoords().apply {this.x=localX;this.y=localY}),0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_MOUSE,0)
            try {
                if(hover!=null)event.source=android.view.InputDevice.SOURCE_MOUSE
                return if(hover!=null)view.dispatchGenericMotionEvent(event)else view.dispatchTouchEvent(event)
            }finally {event.recycle()}
        }
        if(hover!=null) {
            send(if(hover=="exit")android.view.MotionEvent.ACTION_HOVER_EXIT else android.view.MotionEvent.ACTION_HOVER_ENTER)
            return true
        }
        send(android.view.MotionEvent.ACTION_DOWN)
        view.postDelayed({if(view.isAttachedToWindow)send(android.view.MotionEvent.ACTION_UP)},25)
        return true
    }

    /** Geometric contact fixture exercises the production transport, not physical pinch recognition. */
    fun spatialInput(host: SpatialWindowHost,id: String,panel: String?,x: Float,y: Float,complete: (JSONObject)->Unit) {
        val result=JSONObject().put("accepted",false)
        fun reject(reason: String) {complete(result.put("reason",reason))}
        val scene=host.workspace.presenter as? ImmersiveScene?:return reject("no_scene")
        val raster=raster(host,id,panel)?:return reject("no_raster")
        val geometry=raster.presentationGeometry?:return reject("no_geometry")
        val plane=raster.presentationPlane?:return reject("no_plane")
        if(x<0 || y<0 || x>=geometry.widthPx || y>=geometry.heightPx)return reject("outside")
        val point=plane.convertPositionTo(Vector3(
            (x/geometry.widthPx-.5f)*geometry.widthM,(.5f-y/geometry.heightPx)*geometry.heightM,0f),scene.owner)
        val pose=scene.placementPose()?:return reject("no_placement")
        val entity=scene.entityOnRay(scene.owner.convertPositionFrom(pose.position,null),point)?:return reject("no_hit")
        if(scene.rasterByNativeHit(entity.getUUID())!==raster)return reject("occluded")
        val pixels=raster.pixelsAt(point)
        result.put("visible",raster.visible).put("attached",raster.inputView?.isAttachedToWindow==true)
            .put("inputEnabled",raster.owner?.let {scene.hostInputEnabled(raster.key,it)}!=false)
            .put("mappedX",pixels?.x?.toDouble()).put("mappedY",pixels?.y?.toDouble())
        result.put("originX",raster.inputOrigin.x.toDouble()).put("originY",raster.inputOrigin.y.toDouble())
        val now=android.os.SystemClock.uptimeMillis()
        val accepted=scene.uiInput.spatialContact(-80L,true,false,entity,point,now)
        result.put("accepted",accepted).put("capturedAfterDown",scene.uiInput.hasCapture)
            .put("arbiterAfterDown",scene.interactions.capture?.owner?.name).put("focusedAfterDown",scene.focused?.raw)
        val view=raster.inputView?:return complete(result.put("reason","no_view"))
        view.postDelayed({
            result.put("capturedBeforeUp",scene.uiInput.hasCapture)
            // Explicit Up with stale pressed=true and no entity/coordinate must still release.
            result.put("upAccepted",scene.uiInput.spatialContact(-80L,true,true,null,null,android.os.SystemClock.uptimeMillis()))
                .put("capturedAfterUp",scene.uiInput.hasCapture)
            complete(result)
        },35)
    }

    fun capture(host: SpatialWindowHost,id: String,panel: String?,file: java.io.File,complete: (JSONObject)->Unit) {
        if(id=="shell-gaze-appearance") {
            val scene=host.workspace.presenter as? ImmersiveScene
            if(scene==null) {complete(JSONObject().put("result","no_scene"));return}
            val entity=com.pico.spatial.core.ecs.Entity().also {scene.owner.addChild(it);it.enabled=false}
            val appearance=ModelControlAppearance.GAZE_DOT
            val visual=ModelControlVisual(scene.occlusion.controlExecutor,entity,scene.resources.controlSquareMesh(.016f),scene.resources.takeControlTarget(appearance),
                emptyList(),appearance)
            visual.captureFrame {bitmap,code ->
                try {
                    check(code==android.view.PixelCopy.SUCCESS && bitmap!=null)
                    file.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
                    complete(JSONObject().put("result","ok").put("png",file.relativeTo(java.io.File(scene.activity.applicationInfo.dataDir)).invariantSeparatorsPath)
                        .put("width",bitmap.width).put("height",bitmap.height).put("captureSource","control-gpu-output-pixelcopy"))
                }catch(error: Exception) {
                    complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))
                }finally {bitmap?.recycle();visual.close();entity.removeFromParent();entity.destroy()}
            }
            return
        }
        // Debug-only inspection of our own target; no Android/SDK hidden API or production readback.
        val guestScene=host.workspace.presenter as? ImmersiveScene
        val guest=guestScene?.windows?.get(WindowId(id))?.takeIf {panel==null && it.hostContent==null}
        if(guestScene!=null && guest!=null) {
            guest.captureFrame {bitmap,code ->
                guestScene.activity.lifecycleScope.launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    try {
                        check(code==android.view.PixelCopy.SUCCESS && bitmap!=null) {"PixelCopy=$code"}
                        val width=bitmap.width;val height=bitmap.height
                        withContext(Dispatchers.IO) {file.outputStream().use {
                            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
                        }}
                        complete(JSONObject().put("result","ok")
                            .put("png",file.relativeTo(java.io.File(guestScene.activity.applicationInfo.dataDir)).invariantSeparatorsPath)
                            .put("width",width).put("height",height).put("captureSource","guest-gpu-output-pixelcopy"))
                    }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
                    finally {bitmap?.recycle()}
                }
            }
            return
        }
        try {
            val view=checkNotNull(view(host,id,panel));check(view.isAttachedToWindow && view.width>0 && view.height>0)
            val raster=raster(host,id,panel)
            if(raster!=null) {
                checkNotNull(view.findViewTreeLifecycleOwner()).lifecycleScope.launch {
                    try {
                        val bitmap=withTimeout(3_000) {
                            kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap> {continuation ->
                                raster.captureFrame {bitmap,code ->
                                    if(!continuation.isActive)bitmap?.recycle()
                                    else if(bitmap!=null && code==android.view.PixelCopy.SUCCESS)
                                        continuation.resume(bitmap) {_,value,_ ->value.recycle()}
                                    else {
                                        bitmap?.recycle()
                                        continuation.resumeWith(Result.failure(IllegalStateException("PixelCopy=$code")))
                                    }
                                }
                            }
                        }
                        val width=bitmap.width;val height=bitmap.height
                        try {withContext(Dispatchers.IO) {
                            file.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
                        }}finally {bitmap.recycle()}
                        complete(JSONObject().put("result","ok").put("png",file.relativeTo(java.io.File(view.context.applicationInfo.dataDir)).invariantSeparatorsPath)
                            .put("width",width).put("height",height).put("captureSource","host-gpu-output-pixelcopy"))
                    }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
                }
                return
            }
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            val xy=IntArray(2);view.getLocationInWindow(xy)
            val request=android.view.PixelCopy.Request.Builder.ofWindow(view)
                .setSourceRect(android.graphics.Rect(xy[0],xy[1],xy[0]+view.width,xy[1]+view.height)).setDestinationBitmap(bitmap).build()
            android.view.PixelCopy.request(request,view.context.mainExecutor) {result ->
                try {
                    check(result.status==android.view.PixelCopy.SUCCESS)
                    file.outputStream().use {check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
                    complete(JSONObject().put("result","ok").put("png",file.relativeTo(java.io.File(view.context.applicationInfo.dataDir)).invariantSeparatorsPath)
                        .put("width",view.width).put("height",view.height).put("captureSource","host-view-root-pixelcopy"))
                }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
                finally {bitmap.recycle()}
            }
        }catch(error: Exception) {complete(JSONObject().put("result","error").put("reason",error.javaClass.simpleName))}
    }

    /** Real PICO physics queries, not injected gestures; never exports the head/eye sample. */
    fun frameHits(host: SpatialWindowHost,id: String): JSONObject {
        val scene=host.workspace.presenter as? ImmersiveScene?:return JSONObject().put("result","no_scene")
        val window=scene.windows[WindowId(id)]?:return JSONObject().put("result","no_window")
        val pose=scene.placementPose()?:return JSONObject().put("result","no_hmd_sample")
        val origin=scene.owner.convertPositionFrom(pose.position,null)
        val metrics=ShellFrameLayout.metrics(window.geometry.widthM,window.geometry.heightM,window.sizing.isFullyFixed)
        val points=linkedMapOf<ModelControl,Vector3>(ModelControl.CONTENT to Vector3.ZERO)
        if(window.frame.exposure(ModelControl.DRAG)!=ShellComponentExposure.NONE)points[ModelControl.DRAG]=window.frame.dragHandleCenter
        for((control,rect) in metrics.corners)
            if(window.frame.exposure(control)!=ShellComponentExposure.NONE)
                points[control]=Vector3(rect.centerX,rect.centerY,0f)
        val rows=JSONArray()
        for((control,local) in points) {
            val point=window.root.convertPositionTo(local,scene.owner)
            val hit=scene.entityOnRay(origin,point)?.let(scene.targets::get)
            rows.put(JSONObject().put("control",control.name).put("exposure",window.frame.exposure(control).name)
                .put("hitWindow",hit?.window?.id?.raw).put("hitControl",hit?.control?.name)
                .put("match",hit?.window===window && hit.control==control))
        }
        return JSONObject().put("result","ok").put("windowId",id).put("queries",rows)
    }
    fun resize(host: SpatialWindowHost,id: String,action: String,width: Int,height: Int): Boolean {
        val scene=host.workspace.presenter as? ImmersiveScene?:return false
        val window=scene.windows[WindowId(id)]?:return false
        return when(action) {
            "begin" -> {scene.activate(window.id);window.begin(ModelControl.RESIZE_RIGHT)}
            "preview" -> window.previewResize(width,height)
            "end" -> {window.end();true}
            "cancel" -> {window.cancel();true}
            else -> false
        }
    }
}
