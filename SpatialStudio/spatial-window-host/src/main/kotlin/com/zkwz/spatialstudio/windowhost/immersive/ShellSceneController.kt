package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlin.math.*

/**
 * One resize gesture's fixed corner. The dragged corner follows the hand while the corner opposite
 * to it stays exactly where the gesture started, so a single-axis drag only moves one edge.
 */
internal class ShellSpanAnchor(
    private val control: ModelControl,
    private val startPose: ShellPose,
    private val startWidthM: Float,
    private val startHeightM: Float,
) {
    val valid get() = startPose.scale.isFinite() && startPose.scale > 0f &&
        startWidthM.isFinite() && startWidthM > 0f && startHeightM.isFinite() && startHeightM > 0f

    /** Owner-space pose of the body centre for one size; rotation and scale stay the gesture's. */
    fun pose(widthM: Float, heightM: Float): ShellPose {
        val shift = ShellFrameLayout.anchorShift(control, startWidthM, startHeightM, widthM, heightM)
        return ShellPose(startPose.position + startPose.rotation.rotateVector(shift * startPose.scale),
            startPose.rotation, startPose.scale)
    }

    /** Owner-space pose of the fixed corner: the local origin of the resize lattice. */
    fun gridPose(): ShellPose {
        val local = Vector3(-control.resizeX * startWidthM / 2f, -control.resizeY * startHeightM / 2f, 0f)
        return ShellPose(startPose.position + startPose.rotation.rotateVector(local * startPose.scale),
            startPose.rotation, startPose.scale)
    }
}

/**
 * Continuous managed-size draft in window-local metres. The gesture reports incremental travel;
 * keeping the accumulated absolute size makes one frame and a hundred frames agree, and clamping
 * happens on the accumulated value so reversing direction responds immediately.
 */
internal class ShellSpanDraft(
    private val control: ModelControl,
    private val startWidthM: Float,
    private val startHeightM: Float,
    private val widthRangeM: ClosedFloatingPointRange<Float>,
    private val heightRangeM: ClosedFloatingPointRange<Float>,
) {
    var widthM = startWidthM; private set
    var heightM = startHeightM; private set

    fun addLocalDelta(dxM: Float, dyM: Float) {
        if (!dxM.isFinite() || !dyM.isFinite()) return
        if (control.resizeX != 0) widthM = (widthM + dxM * control.resizeX).coerceIn(widthRangeM)
        if (control.resizeY != 0) heightM = (heightM + dyM * control.resizeY).coerceIn(heightRangeM)
    }
}

/** One Stage adapter: pure desktop state survives it; its endpoints, clocks and leases do not. */
internal class ShellSceneController(private val scene: ImmersiveScene) : AutoCloseable, ShellTransitionPort, ShellResidencyPort {
    val desktop = scene.host.workspace.desktop
    private val metadata = scene.host.workspace.metadata
    private val provider get() = scene.activity.applicationContext as SpatialWindowHostProvider
    val transitions = ShellTransitionCoordinator(desktop, metadata, this)
    val controller = ShellDesktopController(desktop, metadata, ::allFacts,
        {if(desktop.state.value.mode==ShellDesktopMode.FREEFORM)freshReference()else anchor},
        { provider.desktopPreferences }, transitions,{!geometryDirty})
    val residency = ShellResidency(this)
    private val accessoryMotion = ShellAccessoryMotion(scene)
    private var anchor: ShellPose? = null
    private var plan: ShellDesktopPlan? = null
    private var appliedPreferences = provider.desktopPreferences
    /**
     * Debug surface panel: a preference change applies immediately instead of waiting in a preview.
     * The settings page keeps the existing preview/Apply contract.
     */
    var immediatePreferenceApply=false
    private var restorePlanned = false
    private var closed = false
    private var nextInternal = -1L
    private var pendingKey: DesktopAction? = null
    private var openingForDesktop: WindowId?=null
    private val preparedHidden=LinkedHashSet<WindowId>()
    internal val preparedHiddenIds: Set<WindowId> get() = preparedHidden
    private val outgoing=LinkedHashSet<WindowId>()
    private var pendingFocus: WindowId?=null
    private var pendingFocusTransition: Long?=null
    private var previewFocus: WindowId?=null
    /**
     * One presentation contract for a drag candidate. The dragged body follows the hand; every other
     * member that stays visible moves to its candidate target, and members the previous candidate
     * moved but this one does not are restored to the committed plan. A combination additionally
     * hides the target column bodies, because their old picture cannot represent the new size.
     */
    private data class DragFeedback(
        val previewId: Long,
        val dragged: WindowId,
        val ghosts: Set<WindowId>,
        val hidden: Set<WindowId>,
        val applied: Boolean = false,
    )
    private var dragFeedback: DragFeedback? = null
    /** Members this drag feedback has already submitted a candidate target for. */
    private var previewMoved: Set<WindowId> = emptySet()
    /** Members this handoff actually faded to zero; only they need a staged reveal. */
    private var faded: Set<WindowId> = emptySet()
    /** Latest confirmed member click; a newer click replaces it, hover never sets it. */
    private var pendingCenter: WindowId?=null
    /** Targets frozen by the press that interrupted a navigation; null outside such a press. */
    private var navigationFreeze: List<ShellTargetId>?=null
    private var frozenCenter: WindowId?=null
    private var spanEdit: SpanEdit?=null
    private var spanPreview: ShellDesktopPlan?=null
    private val tiling = ShellTilingLayout()
    private class SpanEdit(
        val id: WindowId,
        val control: ModelControl,
        val startPose: ShellPose,
        val anchor: ShellSpanAnchor,
        val draft: ShellSpanDraft,
        val lease: ShellPoseLease,
        val widthCells: IntRange,
        val heightCells: IntRange,
        val originalWidthCells: Int,
        val originalHeightCells: Int,
        val capacity: Int,
        val othersCells: Int,
        val column: ShellColumnId,
        val facts: Map<WindowId, ShellWindowFacts>,
        val previewWidth: ShellScalarMotion,
        val previewHeight: ShellScalarMotion,
        var lastPreviewWidth: Float,
        var lastPreviewHeight: Float,
        val revision: Long,
        val pixelsPerMeter: Float,
        val sizing: LinuxWindowSizing,
        val startWidthM: Float,
        val startHeightM: Float,
        val grid: ShellResizeGrid,
        var editedX: Boolean = false,
        var editedY: Boolean = false,
        var targetKey: SpanTargetKey? = null,
        var target: SpanTarget? = null,
    )
    /** The discrete size the gesture is showing; the outline, label and release all read it. */
    private data class SpanTarget(
        val widthCells: Int,
        val heightCells: Int,
        val widthM: Float,
        val heightM: Float,
        val size: ShellContentSize,
        val previewId: Long,
    )
    private data class SpanTargetKey(
        val widthCells: Int, val heightCells: Int,
        val editedX: Boolean, val editedY: Boolean,
        val revision: Long,
    )
    private var geometryDirty=false
    var result by mutableStateOf<ShellCommandResult>(ShellCommandResult.Unchanged); private set
    var preview by mutableStateOf<Pair<Long, ShellDesktopPlan>?>(null); private set
    var gridHighlight: ShellGridHighlight? = null; private set
    internal val gridVisible: Boolean
        get() = desktop.state.value.mode == ShellDesktopMode.TILED &&
            ((grabbed?.window?.managed == true) || spanEdit != null)
    /**
     * The plan a preview is currently presenting. After Apply the controller preview is gone, so the
     * transition's own pending plan keeps the same ghosts and hiding until it publishes.
     */
    internal val presentationPreview: ShellDesktopPlan? get() =
        spanPreview ?: preview?.second
            ?: dragFeedback?.takeIf { it.previewId == transitions.transitionId }
                ?.let { transitions.pendingPlan ?: transitions.applied }
    /** Members that must show a grey landing face for the current drag candidate. */
    internal val previewGhosts: Set<WindowId> get() = dragFeedback?.ghosts.orEmpty()
    /** Members whose real body is temporarily replaced by a ghost. */
    internal val previewHidden: Set<WindowId> get() = dragFeedback?.hidden.orEmpty()
    private val contexts = mutableMapOf<Any, ShellComponentContext>()
    private fun contextKey(id: WindowId,control: ModelControl?): Any = if(control==null) id else id to control
    private var grabbed: ModelHit? = null
    private var candidate: ShellTiledDrop? = null
    private var dragArc = 0.0
    private var dragY = 0f
    private var dragFold: ShellRowFold? = null
    private var dragPoint: Vector3? = null
    private var managedPointer: Vector3? = null
    private var editLease: ShellPoseLease? = null
    private var dragQueued=false
    private var dragLocal = Vector3.ZERO
    private var focusCandidate=false
    private var focusX=0.0
    private var focusY=0.0
    private var handoff: ShellDesktopPlan?=null
    private var hiddenReveal: List<ShellTransitionTarget>?=null
    private val revealing=HashSet<WindowId>()
    private val presented=HashMap<WindowId,Boolean>()
    private val occupyingPanels=HashMap<Any,WindowId>()
    val moving get() = scene.scheduler.motionCount > 0 || handoff!=null || hiddenReveal!=null || scene.frozenFrames.moving
    val currentPlan get() = plan
    val reference get() = anchor

    fun request(command: ShellDesktopCommand): ShellCommandResult = execute(command,false)
    /** Selection actions are not global mode toggles, even when the target mode is already active. */
    fun organizeSelection(mode: ShellDesktopMode, ids: List<WindowId>): ShellCommandResult {
        val state = desktop.state.value
        val command = when {
            mode == ShellDesktopMode.FOCUS && state.mode != ShellDesktopMode.TILED ->
                ShellDesktopCommand.CreateTask(ids)
            mode == ShellDesktopMode.TILED && state.mode == ShellDesktopMode.TILED ->
                ShellDesktopCommand.Join(ids, ShellDestination.Workspace(state.activeRow))
            else -> ShellDesktopCommand.SwitchMode(mode, ids)
        }
        return request(command)
    }
    fun addToCurrentTask(ids: List<WindowId>): ShellCommandResult {
        val task = desktop.state.value.activeTask
            ?: return ShellCommandResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS).also { result = it }
        return request(ShellDesktopCommand.MergeTask(ids, task))
    }
    private fun execute(command: ShellDesktopCommand,fromDrag: Boolean): ShellCommandResult {
        // One size gesture owns the topology until it releases; Cancel is the only way out.
        if(spanEdit!=null && !fromDrag && command!=ShellDesktopCommand.Cancel)
            return ShellCommandResult.Rejected(ShellPlanRejection.BUSY).also {result=it}
        if(grabbed!=null && !fromDrag && command!=ShellDesktopCommand.Cancel)
            return ShellCommandResult.Rejected(ShellPlanRejection.BUSY).also {result=it}
        val resolved = when {
            command is ShellDesktopCommand.Navigate && command.action == DesktopAction.RELOCATE ->
                freshReference()?.let(ShellDesktopCommand::Relocate)
                    ?: return ShellCommandResult.Rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE).also { result = it }
            command is ShellDesktopCommand.Arrange && command.enabled && command.selected == null ->
                command.copy(selected = scene.focused)
            else -> command
        }
        val requestedFocus=when(resolved) {
            is ShellDesktopCommand.Restore ->resolved.id
            is ShellDesktopCommand.Select ->resolved.id
            is ShellDesktopCommand.Join ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.Move ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.StackTiledMember ->resolved.id
            is ShellDesktopCommand.ReorderTiledMember ->resolved.id
            is ShellDesktopCommand.SplitTiledMember ->resolved.id
            is ShellDesktopCommand.Remove ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.CreateTask ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.MergeTask ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.SwitchMode ->desktop.state.value.selected?:resolved.selection.firstOrNull()
            is ShellDesktopCommand.Apply ->previewFocus
            is ShellDesktopCommand.Navigate ->if(resolved.action.ordinal<=DesktopAction.NEXT_CONTEXT.ordinal)desktop.state.value.selected else null
            else ->null
        }
        val value = controller.request(resolved)
        result = value; preview = controller.pendingPreview
        if(value is ShellCommandResult.Preview && !fromDrag) presentPreview(value.plan)
        when(value) {
            is ShellCommandResult.Preview ->previewFocus=requestedFocus?:value.plan.topology.selected
            is ShellCommandResult.Accepted -> {
                val id=if(resolved is ShellDesktopCommand.Navigate)
                    value.plan?.topology?.selected ?: if(value.plan==null) desktop.state.value.selected else null
                else requestedFocus
                if(id!=null) {pendingFocus=id;pendingFocusTransition=value.id.takeIf {value.plan!=null}}
                previewFocus=null
            }
            ShellCommandResult.Unchanged ->if(resolved is ShellDesktopCommand.Restore) {pendingFocus=resolved.id;pendingFocusTransition=null}
            is ShellCommandResult.Rejected ->Unit
        }
        if(resolved==ShellDesktopCommand.Cancel)previewFocus=null
        return value
    }
    fun applyPreview(): ShellCommandResult {
        val id = preview?.first ?: return ShellCommandResult.Unchanged
        val result = request(ShellDesktopCommand.Apply(id))
        val feedback = dragFeedback
        if (result is ShellCommandResult.Accepted && feedback != null && feedback.previewId == id) {
            // Keep the landing ghosts and the hidden bodies until the real first frame is presented.
            dragFeedback = feedback.copy(applied = true)
            previewMoved = emptySet()
        } else {
            dragFeedback = null
            previewMoved = emptySet()
        }
        return result
    }
    /**
     * Cancels a preview without reclaiming the body that owns an active direct gesture. The dragged
     * member is following the hand through editLease; restoring its committed pose here would
     * overwrite that lease and make a resize/move stop after the first few centimetres.
     */
    fun cancelPreview(skip: WindowId? = null) {
        request(ShellDesktopCommand.Cancel)
        candidate = null
        dragFeedback = null
        previewMoved = emptySet()
        restoreTargets(skip)
    }
    /** True while this exact frame control owns the current physical gesture. */
    fun ownsFrameGesture(id: WindowId, control: ModelControl): Boolean =
        spanEdit?.let { it.id == id && it.control == control } == true ||
            grabbed?.let { it.window.id == id && it.control == control } == true
    fun target(id: WindowId): ShellPose? = plan?.windows?.get(id)?.pose ?: scene.windows[id]?.takeIf { it.placed }?.shellPose()
        ?: metadata.get(id,ShellMetadata.presentation)?.let(::resolvePresentation)
    private fun resolvePresentation(memory: ShellPresentationMemory): ShellPose =
        memory.resolve(scene.owner.convertPositionTo(Vector3.ZERO,null),
            scene.owner.convertRotationTo(com.pico.spatial.core.math.Quat(),null),
            scene.owner.convertScaleTo(Vector3(1f),null).x)
    internal fun suppressOpeningFocus(id: WindowId)=openingForDesktop==id
    fun inputFocused(id: WindowId) {if(pendingFocus!=id){pendingFocus=null;pendingFocusTransition=null}}
    /**
     * A new physical press on a member: cancel a pending center and freeze the whole navigation
     * batch so no plane slides under the pressed pointer. Hover and programmatic focus never call it.
     */
    fun memberPressed(id: WindowId) {
        val previous=pendingCenter
        pendingCenter=null
        if(previous!=null)logCenter("invalidated",previous,"pressed")
        if(navigationFreeze!=null)return
        val regionTarget=scene.region.target
        val visible = plan?.let { current ->
            current.windows.values.filter {
                it.interactive && it.pose != null && it.id in current.topology.membership
            }.map { it.id }
        }.orEmpty()
        val moving=scene.scheduler.moving(regionTarget) ||
            visible.any {scene.scheduler.moving(ShellTargetId.Window(it))}
        if(!moving)return
        val held=ArrayList<ShellTransitionTarget>()
        if(scene.scheduler.moving(regionTarget))
            scene.scheduler.presented(regionTarget)?.let {held+=ShellTransitionTarget(regionTarget,it)}
        for(member in visible) {
            val target=ShellTargetId.Window(member)
            if(!scene.scheduler.moving(target))continue
            scene.scheduler.presented(target)?.let {held+=ShellTransitionTarget(target,it)}
        }
        if(held.isEmpty())return
        // Reduced motion here means "stop exactly at the presented pose", not a new animation.
        scene.scheduler.cancelRowMotion()
        scene.scheduler.cancelFoldMotion()
        scene.scheduler.submit(ShellTransitionBatch(held,true))
        navigationFreeze=held.map {it.id}
        frozenCenter=previous
        logCenter("frozen",id,"pressed")
    }
    /** One confirmed click (not hover, drag, scroll, cancel or keyboard focus) asks for centering. */
    fun memberConfirmed(id: WindowId) {
        if (closed) {logCenter("ignored",id,"closed");return}
        val state = desktop.state.value
        if (state.arranging && id in state.membership) {
            // Arrange mode selects the clicked member and rotates only its row, but never changes
            // the active workspace; vertical motion is reserved for explicit row commands.
            if (state.selected != id) request(ShellDesktopCommand.Select(id, keepActiveRow = true))
            return
        }
        if (state.mode != ShellDesktopMode.TILED) {logCenter("ignored",id,"mode");return}
        if (id !in state.membership) {logCenter("ignored",id,"not_member");return}
        pendingCenter = id
        logCenter("enqueued",id)
    }
    /** Bounded one-line center trace; no per-frame spam and no coordinates. */
    private var lastCenterLog: String?=null
    private fun logCenter(stage: String,id: WindowId?,reason: String="",result: String="") {
        val key="$stage:${id?.raw}:$reason:$result"
        if(key==lastCenterLog)return
        lastCenterLog=key
        StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"desktop_center",windowId=id?.raw,
            fields=mapOf("stage" to stage,"reason" to reason,"result" to result,
                "transition_id" to transitions.transitionId.toString()))
    }
    /** Bounded gesture lifecycle trace: start/end only, never per-frame deltas. */
    private fun logGesture(stage: String, id: WindowId, kind: String, reason: String = "") {
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "desktop_gesture", windowId = id.raw,
            fields = mapOf("stage" to stage, "kind" to kind, "reason" to reason))
    }
    private fun centerResult(value: ShellCommandResult): String = when(value) {
        is ShellCommandResult.Accepted -> "accepted"
        is ShellCommandResult.Unchanged -> "unchanged"
        is ShellCommandResult.Preview -> "preview"
        is ShellCommandResult.Rejected -> "rejected:"+value.reason.name
    }
    private fun finishFocus() {
        val id=pendingFocus?:return
        val transition=pendingFocusTransition
        if(transition!=null && (transition!=transitions.transitionId || transitions.phase==ShellTransitionPhase.FAILED)) {
            pendingFocus=null;pendingFocusTransition=null;return
        }
        val window=scene.windows[id]?:return
        if(!isInteractive(id) || !window.contentInteractive || window.desktopAlpha<=.15f || window.managed && !window.dragHandlePrepared)return
        pendingFocus=null;pendingFocusTransition=null
        scene.activate(id)
    }

    private fun freshReference(): ShellPose? {
        val head = scene.placementPose() ?: return null
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val forward = scene.owner.convertPositionFrom(head.position + head.rotation.rotateVector(Vector3(0f,0f,-1f)), null) - eye
        // The work reference is a vertical reading plane: keep the horizontal heading only.
        val flat = Vector3(forward.x, 0f, forward.z)
        val length = sqrt(flat.x*flat.x+flat.z*flat.z)
        if (!length.isFinite() || length < .001f) return null
        val unit = flat * (1f/length)
        val distance = provider.desktopPreferences.distanceM
        val position = eye + unit * distance
        val rotation = scene.spatialFacing(position,eye)?:return null
        return ShellPose(position,rotation)
    }
    override fun facts(id: WindowId): ShellWindowFacts? = facts(id,null)
    private fun facts(id: WindowId,reference: ShellStageReference?): ShellWindowFacts? {
        val record = scene.host.registry.windows.value[id] ?: return null
        if (record.state == WindowState.CLOSING || record.state == WindowState.CLOSED) return null
        val window = scene.windows[id]
        val memory = metadata.get(id, ShellMetadata.presentation)
        val pose=window?.takeIf {it.placed}?.shellPose()?:memory?.let {
            if(reference==null)resolvePresentation(it)else it.resolve(reference.position,reference.rotation,reference.scale)
        }?:return null
        val sizing = window?.let { w ->
            val committed=w.committedPresentationSize
            val normalized=w.normalizedSizing(w.sizing)
            if(committed!=null)normalized.copy(width=committed.width,height=committed.height)
            else normalized.copy(width=w.geometry.widthPx,height=w.geometry.heightPx)
        } ?: scene.host.immersiveWindowSizing(id) ?: return null
        val ppm = window?.pixelsPerMeter ?: memory?.pixelsPerMeter ?: return null
        val options = metadata.get(id,ShellMetadata.windowOptions)
        var left=0.0;var right=0.0;var top=0.0;var bottom=0.0
        if(window!=null)for(entry in scene.panels.entries.values) {
            if(entry.owner!=id || entry.modal || entry.retiring && entry.alpha<=.15f ||
                scene.componentKind(entry.key,id)==ShellComponentKind.WINDOW_ACTIONS ||
                scene.componentExposure(entry.key,id)==ShellComponentExposure.NONE)continue
            val bounds=scene.panelBounds(id,entry.key)?:continue
            val hw=window.geometry.widthM/2;val hh=window.geometry.heightM/2
            left=max(left,(-hw-bounds.left).toDouble());right=max(right,(bounds.right-hw).toDouble())
            top=max(top,(bounds.top-hh).toDouble());bottom=max(bottom,(-hh-bounds.bottom).toDouble())
        }
        return ShellWindowFacts(id,sizing,ppm,pose,options?.minimized ?: false,
            record.contentReady && window?.currentContentPrepared == true,
            manageable = record.parentId == PARENT_ID_MAIN && (window?.placed != false),
            modal = scene.panels.modal(id) || scene.hasDependentWindow(id), captured = accessoryMotion.blocksOwner(id) ||
                ((scene.interactions.capture?.window == id || scene.interactions.capture?.owner==ShellInputOwner.REGION_FRAME &&
                    id in desktop.state.value.membership) && grabbed?.window?.id != id),
            guestDrag = scene.sink.hasActiveGuestDrag(id),
            resizing = (window?.resizeMotion?.busy == true && window.managedSpanDrafting != true) || spanEdit?.id == id,
            accessoryLeftM=left,accessoryRightM=right,accessoryTopM=top,accessoryBottomM=bottom,
            followOwner=scene.host.workspace.accessories.binding(id)?.takeIf {it.policy==ShellAccessoryPolicy.FLEX}?.owner)
    }
    private fun allFacts(): Map<WindowId,ShellWindowFacts> {
        val ids=scene.host.registry.windows.value.keys
        val cache=HashMap<WindowId,ShellWindowFacts?>()
        return object: AbstractMap<WindowId,ShellWindowFacts>() {
            private var materialized: Set<Map.Entry<WindowId,ShellWindowFacts>>?=null
            private var reference: ShellStageReference?=null
            override fun get(key: WindowId): ShellWindowFacts? {
                if(key !in ids)return null
                if(!cache.containsKey(key)) {
                    val stage=reference?:ShellStageReference(scene.owner.convertPositionTo(Vector3.ZERO,null),
                        scene.owner.convertRotationTo(com.pico.spatial.core.math.Quat(),null),
                        scene.owner.convertScaleTo(Vector3(1f),null).x).also {reference=it}
                    cache[key]=facts(key,stage)
                }
                return cache[key]
            }
            override fun containsKey(key: WindowId)=get(key)!=null
            override val entries: Set<Map.Entry<WindowId,ShellWindowFacts>>
                get()=materialized?:buildSet<Map.Entry<WindowId,ShellWindowFacts>> {
                    for(id in ids)get(id)?.let {add(java.util.AbstractMap.SimpleImmutableEntry(id,it))}
                }.also {materialized=it}
        }
    }
    fun presentationShown(id: WindowId)=presented[id]==true
    fun presentationBlocked(id: WindowId)=handoff?.affected?.contains(id)==true || id in revealing
    fun isInteractive(id: WindowId): Boolean {
        // A combination hides the target bodies: they must not keep a hit plane or occlusion caster.
        if (id in previewHidden) return false
        if(scene.frozenFrames.blocked(id) || presentationBlocked(id) || transitions.preparing(id))return false
        val owner=scene.host.workspace.accessories.binding(id)?.takeIf {it.policy==ShellAccessoryPolicy.FLEX}?.owner
        if(owner?.let {transitions.preparing(it) || presentationBlocked(it)}==true)return false
        if (id !in desktop.state.value.membership) return true
        return plan?.windows?.get(id)?.interactive == true
    }
    fun componentContext(window: ModelWindow,control: ModelControl? = null): ShellComponentContext {
        val state = desktop.state.value
        val planned = (presentationPreview ?: plan)?.windows?.get(window.id)
        val role = when {
            window.id !in state.membership -> ShellComponentRole.FREE_WINDOW
            window.id in previewHidden -> ShellComponentRole.RACK_PREVIEW
            planned?.preview == true && window.id !in outgoing -> ShellComponentRole.RACK_PREVIEW
            else -> ShellComponentRole.MANAGED_MEMBER
        }
        val pixelsReady=window.currentContentPrepared
        val follow=scene.host.workspace.accessories.binding(window.id)?.takeIf {it.policy==ShellAccessoryPolicy.FLEX}?.owner
        val waiting=transitions.preparing(window.id) || presentationBlocked(window.id) ||
            follow?.let {transitions.preparing(it) || presentationBlocked(it)}==true
        val ready=pixelsReady && !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        val frameReady=window.committedPresentationSize!=null && !window.resizeMotion.busy &&
            !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        // Pixels and hit readiness are independent: a failed body replacement must not erase its handle.
        // The compact title handle is certified by its own committed frame and outer geometry, not by
        // the body pixels that may still be preparing a resize.
        val handleReady=frameReady && window.dragHandlePrepared
        val visible = window.placed && !window.minimized && window.root.enabled
        val selected = state.selected == window.id
        val modal = scene.panels.modal(window.id)
        val blocked=scene.hasDependentWindow(window.id)
        // A corner certifies only its own grab; the body keeps the window-level content capture.
        val capture = if(control!=null) scene.confirmedControl(window.id)==control
            else scene.interactions.capture?.window == window.id
        val key=contextKey(window.id,control)
        val old = contexts[key]
        if (old != null && old.role==role && old.ready==ready && old.frameReady==frameReady && old.handleReady==handleReady && old.visible==visible && old.selected==selected && old.arranging==state.arranging &&
            old.modal==modal && old.captured==capture && old.managementBlocked==blocked)return old
        return ShellComponentContext(role,ready,visible,selected,state.arranging,modal,capture,blocked,handleReady,frameReady).also { contexts[key]=it }
    }
    fun chromeExposure(window: ModelWindow,part: ModelChromePart): ShellComponentExposure =
        if(part!=ModelChromePart.TITLE && window.persistent) ShellComponentExposure.NONE
        else scene.componentExposure(scene.chromeKey(window.id,part),window.id)
    fun beforeFrame(time: Long) {
        if (closed) return
        val retired=occupyingPanels.iterator()
        while(retired.hasNext()) {
            val (key,owner)=retired.next()
            val entry=scene.panels.entries[key]
            if(owner !in desktop.state.value.membership || entry==null || entry.retiring && entry.alpha<=.15f ||
                scene.componentExposure(key,owner)==ShellComponentExposure.NONE) {
                retired.remove();geometryChanged(owner)
            }
        }
        for(entry in scene.panels.entries.values) {
            val owner=entry.owner?:continue
            if(owner !in desktop.state.value.membership || entry.modal || entry.retiring && entry.alpha<=.15f ||
                scene.componentKind(entry.key,owner)==ShellComponentKind.WINDOW_ACTIONS ||
                scene.componentExposure(entry.key,owner)==ShellComponentExposure.NONE || entry.envelope.rect==null)continue
            if(occupyingPanels.put(entry.key,owner)!=owner)geometryChanged(owner)
        }
        scene.scheduler.configureMotion(provider.desktopPreferences.reducedMotion)
        if (anchor == null) anchor = freshReference()
        if (!restorePlanned && anchor != null) {
            restorePlanned = true
            if (desktop.state.value.mode != ShellDesktopMode.FREEFORM) replan()
        }
        if (provider.desktopPreferences != appliedPreferences && !transitions.preparing && preview == null && anchor!=null) {
            val preferences=provider.desktopPreferences
            val distance=plan?.preferences?.distanceM?:appliedPreferences.distanceM
            val current=checkNotNull(anchor)
            val reference=current.copy(position=current.position+current.rotation.rotateVector(Vector3(0f,0f,distance-preferences.distanceM)))
            appliedPreferences=preferences
            if(desktop.state.value.mode!=ShellDesktopMode.FREEFORM) {
                val outcome=request(ShellDesktopCommand.Configure(reference))
                if(immediatePreferenceApply && outcome is ShellCommandResult.Preview) applyPreview()
            }
            immediatePreferenceApply=false
        }
        preview?.second?.let {if(it.sourceRevision!=desktop.state.value.revision || it.metadataRevision!=metadata.revision)cancelPreview()}
        val blocked=scene.windows.keys.firstOrNull {id ->
            (transitions.affects(id) || preview?.second?.affected?.contains(id)==true) &&
                (scene.panels.modal(id) || scene.hasDependentWindow(id))
        }
        if(blocked!=null) {
            if(preview?.second?.affected?.contains(blocked)==true)cancelPreview()
            transitions.interrupt(blocked,ShellPlanRejection.MODAL_ACTIVE)
        }
        processManagedDrag()
        pendingKey?.let { pendingKey=null; request(ShellDesktopCommand.Navigate(it)) }
        transitions.tick(time)
        updateSpanPreview()
        if(geometryDirty && !transitions.preparing && preview==null && grabbed==null && scene.interactions.capture==null &&
            scene.windows.values.none {window ->window.managed && (window.resizeMotion.busy || scene.panels.modal(window.id) ||
                scene.hasDependentWindow(window.id) || scene.sink.hasActiveGuestDrag(window.id) || accessoryMotion.blocksOwner(window.id))}) {
            geometryDirty=false
            if(desktop.state.value.mode!=ShellDesktopMode.FREEFORM)replan()
        }
        finishFocus()
        navigationFreeze?.let {
            if(scene.interactions.capture==null && grabbed==null && spanEdit==null && !scene.modelDragActive) {
                navigationFreeze=null
                val resume=frozenCenter
                frozenCenter=null
                if(pendingCenter==null && resume!=null && resume in desktop.state.value.membership &&
                    scene.windows[resume]?.let {it.placed && !it.minimized}==true) {
                    pendingCenter=resume
                    logCenter("resumed",resume)
                }
            }
        }
        pendingCenter?.let { id ->
            val reason=when {
                desktop.state.value.mode!=ShellDesktopMode.TILED -> "mode"
                transitions.preparing -> "preparing"
                preview!=null -> "preview"
                grabbed!=null -> "grab"
                spanEdit!=null -> "span"
                scene.interactions.capture!=null -> "capture"
                scene.modelDragActive -> "drag"
                scene.windows[id]?.let {!it.minimized && it.placed}!=true -> "hidden"
                else -> null
            }
            if(reason==null) {
                pendingCenter = null
                val outcome=request(ShellDesktopCommand.Center(id))
                logCenter("requested",id,result=centerResult(outcome))
            } else logCenter("blocked",id,reason)
        }
        accessoryMotion.beforeFrame()
    }
    fun afterFrame(time: Long) {
        scene.frozenFrames.tick()
        hiddenReveal?.let {targets ->
            if(targets.none {scene.scheduler.moving(it.id)}) {
                hiddenReveal=null;revealing.clear()
                scene.scheduler.submit(ShellTransitionBatch(targets,provider.desktopPreferences.reducedMotion))
            }
        }
        val iterator=outgoing.iterator()
        while(iterator.hasNext()) {
            val id=iterator.next()
            val window=scene.windows[id]
            if(window==null || !scene.scheduler.moving(window.poseTarget)) {
                window?.minimize(true);iterator.remove()
            }
        }
        var changes: MutableList<Pair<WindowId,Boolean>>?=null
        for((id,window) in scene.windows) {
            if(window.persistent || id==ImmersiveScene.MANAGEMENT_ID)continue
            val shown=window.placed && !window.minimized && window.desktopAlpha>.001f && window.committedPresentationSize!=null
            if(presented[id]!=shown) {
                presented[id]=shown
                if(changes==null)changes=ArrayList()
                changes.add(id to shown)
            }
        }
        changes?.forEach {(id,shown) ->accessoryMotion.presentationChanged(id,shown)}
        accessoryMotion.afterFrame()
        scene.components.tick()
        dragFeedback?.let { feedback ->
            // An applied drag keeps its landing ghosts until the transaction is idle again: the real
            // content is on screen by then, so the grey stand-ins can retire without a timeout.
            if (feedback.applied &&
                (transitions.phase == ShellTransitionPhase.IDLE || transitions.phase == ShellTransitionPhase.FAILED))
                dragFeedback = null
        }
        residency.tick()
    }
    private fun replan() {
        val state = desktop.state.value
        val reference = anchor ?: return
        val input = ShellLayoutInput(state,state,metadata.revision,allFacts(),reference,provider.desktopPreferences)
        val result = when (state.mode) {
            ShellDesktopMode.TILED -> ShellTilingLayout().plan(input)
            ShellDesktopMode.FOCUS -> ShellFocusLayout().plan(input)
            ShellDesktopMode.FREEFORM -> return
        }
        if(result is ShellPlanResult.Success) {
            val accepted=transitions.submit(nextInternal--,result.plan.copy(affected=affectedPlanWindows(transitions.applied,result.plan.windows)))
            this.result=accepted
            if(accepted is ShellCommandResult.Accepted && pendingFocus!=null)pendingFocusTransition=accepted.id
        } else if(result is ShellPlanResult.Rejected)this.result=ShellCommandResult.Rejected(result.reason,result.windows)
    }
    override fun ensurePresentation(id: WindowId): Boolean {
        accessoryMotion.retired(id)
        var window=scene.windows[id]
        if(window==null) {
            openingForDesktop=id
            val restored=try {scene.host.recreateImmersiveEndpoint(id)} finally {openingForDesktop=null}
            if(!restored)return false
            window=scene.windows[id]?:return false
            preparedHidden+=id
        }
        if(window.minimized || id in preparedHidden) {
            preparedHidden+=id
            val pose=window.shellPose()
            val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
            scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,0f)
            lease.close()
            window.minimize(false)
        }
        return true
    }
    override fun requestSize(id: WindowId,size: ShellContentSize): Boolean {
        val window=scene.windows[id]?:return false
        val accepted=window.prepareDesktopSize(size)
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.DESKTOP_CONTENT_PREPARATION,windowId=id.raw,
            fields=buildMap {
                put("transition_id",transitions.transitionId.toString());put("accepted",accepted.toString())
                put("target_width",size.width.toString());put("target_height",size.height.toString())
                putAll(window.preparationDiagnostics())
            })
        return accepted
    }
    override fun contentPrepared(id: WindowId,size: ShellContentSize): Boolean = scene.windows[id]?.contentPrepared(size) == true
    override fun presentationFailed(id: WindowId): Boolean = scene.windows[id]?.resizePhase == ModelResizeMotion.Phase.FAILED
    override fun committedPresentationSize(id: WindowId): ShellContentSize? = scene.windows[id]?.committedPresentationSize
    override fun contentPreparationPending(id: WindowId,size: ShellContentSize): Boolean =
        scene.windows[id]?.contentPreparationPending(size)==true
    override fun moving(): Boolean = moving
    override fun prepareHandoff(plan: ShellDesktopPlan): Boolean? {
        val state=desktop.state.value
        if(plan.topology.mode==ShellDesktopMode.FOCUS &&
            (state.activeTask!=plan.topology.activeTask || plan.affected.any {
                this.plan?.windows?.get(it)?.interactive != plan.windows[it]?.interactive
            }))return scene.frozenFrames.prepare(plan)
        if(provider.desktopPreferences.reducedMotion)return true
        val current=desktop.state.value
        val prior=this.plan
        val changed=plan.topology.mode!=current.mode || plan.topology.membership!==current.membership ||
            plan.topology.activeRow!=current.activeRow || plan.topology.activeTask!=current.activeTask ||
            prior?.preferences?.let {it.distanceM!=plan.preferences.distanceM ||
                it.horizontalCurvature!=plan.preferences.horizontalCurvature || it.verticalCurvature!=plan.preferences.verticalCurvature}==true
        if(!changed && hiddenReveal==null && handoff==null && preparedHidden.isEmpty())return true
        // Only members that really leave the visible set are faded. A member that stays visible with
        // the same role hands over in place, so an ordinary join never blanks the whole desktop.
        val leaving = plan.affected.filterTo(LinkedHashSet()) { id ->
            val target = plan.windows[id]
            target == null || !target.interactive || target.pose == null
        }
        if(handoff!==plan) {
            handoff=plan
            faded=leaving
            for(id in leaving)scene.windows[id]?.let {window ->
                accessoryMotion.retired(id);window.interruptMotion()
                check(scene.scheduler.fade(window.poseTarget,0f))
            }
        }
        return if(leaving.all {id ->scene.windows[id]?.desktopAlpha?.let {it<=.001f}!=false})true else null
    }
    override fun publish(plan: ShellDesktopPlan) {
        scene.frozenFrames.publish(plan)
        val previous = this.plan
        this.plan = plan; anchor = plan.reference
        val stagedIds=faded
        faded=emptySet()
        handoff=null
        val reduced=provider.desktopPreferences.reducedMotion
        val targets = ArrayList<ShellTransitionTarget>()
        val reveal = ArrayList<ShellTransitionTarget>()
        val currentFold = scene.scheduler.foldState()
        val previousFold = previous?.let(::foldState)
        val targetFold = foldState(plan)
        val foldChanged = !reduced && previous != null && targetFold != null &&
            previous.topology.rows.map { it.id } == plan.topology.rows.map { it.id } &&
            previous.tiledGeometry?.folds != plan.tiledGeometry?.folds
        val foldMembers = if (foldChanged) foldMembers(plan, stagedIds) else emptyList()
        val foldStart = if (foldChanged) currentFold ?: previousFold else null
        val animateFold = foldChanged && foldStart != null && foldStart != targetFold && foldMembers.isNotEmpty()
        val foldIds = if (animateFold) foldMembers.mapTo(HashSet()) { it.id } else emptySet()
        val focusChange = if (reduced || animateFold) null else shellRowFocusChange(previous, plan)
        val rowMotion = focusChange?.let { change ->
            val from = scene.scheduler.rowFocus(change.row) ?: change.from
            if (from == change.to) null else {
                val targets = plan.affected.mapNotNull { id ->
                    val target = plan.windows[id] ?: return@mapNotNull null
                    if (!target.interactive || target.pose == null || id in stagedIds ||
                        scene.frozenFrames.blocked(id)) return@mapNotNull null
                    val owner = plan.topology.membership[id] as? ShellMembership.Tiled
                        ?: return@mapNotNull null
                    if (owner.workspace != change.row) return@mapNotNull null
                    ShellRowTarget(ShellTargetId.Window(id),
                        plan.reference.relative(target.pose), target.visibility)
                }
                if (targets.isEmpty()) null else from to targets
            }
        }
        val rowIds = rowMotion?.second.orEmpty()
            .mapTo(HashSet()) { (it.id as ShellTargetId.Window).id }
        // A new transaction owns every row it actually touches. Cancel only those rigid tracks;
        // unaffected rows keep playing, and the row targets below reacquire their own leases.
        if (previous != null && previous.topology.mode != plan.topology.mode) scene.scheduler.cancelRowMotion()
        else scene.scheduler.cancelRowMotion(plan.affected.mapNotNullTo(HashSet()) {
            (plan.topology.membership[it] as? ShellMembership.Tiled)?.workspace
        })
        scene.scheduler.cancelFoldMotion()
        for (id in plan.affected) {
            val target=plan.windows[id]?:continue
            val window = scene.windows[id] ?: continue
            window.interruptMotion()
            if (id in plan.topology.membership && scene.host.workspace.accessories.binding(id)?.policy?.let { it==ShellAccessoryPolicy.FLEX || it==ShellAccessoryPolicy.ANCHORED } == true) {
                check(scene.host.workspace.accessories.setPolicy(id,ShellAccessoryPolicy.DETACHED,null,window.shellPose()))
                setDerivedHidden(id,false)
            }
            if(id in rowIds || id in foldIds) {
                outgoing.remove(id)
                window.minimize(false)
                window.applyDesktopFade(target.edgeFade)
                continue
            }
            if(scene.frozenFrames.blocked(id)) {
                window.applyDesktopFade(target.edgeFade)
                target.pose?.let {pose ->
                    val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
                    scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,0f);lease.close()
                }
                continue
            }
            if (!target.interactive || target.pose==null) {
                window.applyDesktopFade(null)
                scene.releaseInput(window)
                if(scene.focused==id)scene.activate(null)
                if(!window.minimized && window.desktopAlpha>0f && !reduced) {
                    outgoing+=id
                    val actual=window.shellPose()
                    val offset=plan.reference.rotation.rotateVector(Vector3(-.16f,-.04f,-.05f))
                    targets+=ShellTransitionTarget(window.poseTarget,actual.copy(position=actual.position+offset),0f)
                } else window.minimize(true)
            } else {
                outgoing.remove(id)
                window.minimize(false)
                window.applyDesktopFade(target.edgeFade)
                val final=ShellTransitionTarget(window.poseTarget,target.pose,target.visibility)
                if(id in stagedIds) {targets+=final.copy(alpha=0f);reveal+=final}
                else targets+=final
            }
        }
        revealing.clear()
        if(reveal.isNotEmpty() && !reduced) {
            hiddenReveal=reveal
            for(target in reveal)(target.id as? ShellTargetId.Window)?.let {revealing+=it.id}
            scene.scheduler.submit(ShellTransitionBatch(targets,reduced))
        } else {
            hiddenReveal=null
            val all=targets+reveal
            scene.scheduler.submit(ShellTransitionBatch(all,reduced))
            if(reduced)for(target in all)scene.scheduler.currentLease(target.id)?.let {
                scene.scheduler.presentDirect(it,target.pose.position,target.pose.rotation,target.pose.scale,target.alpha)
            }
        }
        if (focusChange != null && rowMotion != null) {
            scene.scheduler.submitRow(focusChange.row, ShellCurvedViewport(plan.preferences),
                rowMotion.first, focusChange.to, plan.reference, rowMotion.second, reduced)
        }
        if (animateFold) {
            scene.scheduler.submitFold(ShellCurvedViewport(plan.preferences), plan.reference,
                List(plan.topology.rows.size) { ShellFoldLayout.HEIGHT_M },
                foldStart!!, targetFold!!, foldMembers, reduced)
        }
        residency.target(plan)
        for(id in preparedHidden)if(plan.windows[id]?.interactive!=true)scene.windows[id]?.minimize(true)
        preparedHidden.clear()
        preview = null
        previewMoved = emptySet()
        // The committed plan owns these members again, so the temporary body hiding ends here. An
        // applied drag keeps its landing ghosts until the real content is really on screen.
        dragFeedback = dragFeedback?.takeIf { it.applied }?.copy(hidden = emptySet())
    }
    private fun foldState(plan: ShellDesktopPlan): ShellFoldBandState? {
        val folds = plan.tiledGeometry?.folds ?: return null
        val ordered = plan.topology.rows.map { folds[it.id] ?: return null }
        return ShellFoldBandState.from(ordered)
    }

    private fun foldMembers(plan: ShellDesktopPlan, staged: Set<WindowId>): List<ShellFoldMember> {
        val geometry = plan.tiledGeometry ?: return emptyList()
        val result = ArrayList<ShellFoldMember>()
        for ((rowIndex, row) in plan.topology.rows.withIndex()) {
            val fold = geometry.folds[row.id] ?: continue
            if (!fold.comfortable) continue
            val rowGeometry = geometry.rows[row.id] ?: continue
            for (position in rowGeometry.ids.indices) {
                val id = rowGeometry.ids[position]
                val target = plan.windows[id] ?: continue
                if (!target.interactive || target.pose == null || id in staged ||
                    scene.frozenFrames.blocked(id)) continue
                val offset = rowGeometry.bodyOffsets.getOrNull(position) ?: Vector3.ZERO
                result += ShellFoldMember(id, rowIndex, rowGeometry.rects[position],
                    rowGeometry.arcs[position], row.focusU, offset.x, offset.y, target.visibility)
            }
        }
        return result
    }

    private fun restoreTargets(skip: WindowId? = null) {
        val current = plan ?: return
        val targets=ArrayList<ShellTransitionTarget>()
        for((id,window) in scene.windows) {
            if (id == skip) continue
            val target=current.windows[id]?:continue
            if(target.interactive && target.pose!=null) {
                window.applyDesktopFade(target.edgeFade)
                targets+=ShellTransitionTarget(window.poseTarget,target.pose,target.visibility)
            }
            else if(id in outgoing)targets+=ShellTransitionTarget(window.poseTarget,window.shellPose(),0f)
        }
        scene.scheduler.submit(ShellTransitionBatch(targets,provider.desktopPreferences.reducedMotion))
    }
    /**
     * Restores only the source presentations this failed handoff really faded. Free windows keep
     * their current real shell pose; managed members continue toward the last committed plan's
     * legal target from the value already on screen, so no pose jumps back to a source memory.
     * User-minimized, outgoing and prepared-hidden presentations stay hidden, and a closed business
     * identity is never revived.
     */
    private fun restoreFadedSources(faded: Set<WindowId>) {
        val state=desktop.state.value
        val committed=plan
        val targets=ArrayList<ShellTransitionTarget>(faded.size)
        for(id in faded) {
            if(id in preparedHidden || id in outgoing)continue
            val window=scene.windows[id]?:continue
            val record=scene.host.registry.windows.value[id]?:continue
            if(record.state==WindowState.CLOSING || record.state==WindowState.CLOSED)continue
            if(window.minimized || !window.placed || !window.root.enabled)continue
            val target=if(id in state.membership) committed?.windows?.get(id) ?:continue else null
            val pose=if(target!=null) {
                if(!target.interactive || target.pose==null)continue
                target.pose
            } else window.shellPose()
            window.applyDesktopFade(target?.edgeFade)
            targets+=ShellTransitionTarget(window.poseTarget,pose,target?.visibility?:1f)
        }
        if(targets.isNotEmpty())scene.scheduler.submit(ShellTransitionBatch(targets,provider.desktopPreferences.reducedMotion))
    }
    override fun repair(source: ShellDesktopPlan,resized: Set<WindowId>,reason: ShellPlanRejection) {
        val failed=transitions.failureWindow
        StructuredLog.event(LogLevel.WARN,Component.WINDOW_HOST,Events.DESKTOP_TRANSITION_REPAIR,windowId=failed?.raw,
            fields=buildMap {
                put("transition_id",transitions.transitionId.toString());put("reason",reason.name)
                put("detail",transitions.failureDetail.orEmpty());put("target_mode",source.topology.mode.name)
                put("affected_count",source.affected.size.toString())
                failed?.let {id ->
                    source.windows[id]?.size?.let {size ->
                        put("target_width",size.width.toString());put("target_height",size.height.toString())
                    }
                    scene.windows[id]?.let {putAll(it.preparationDiagnostics())}
                }
            })
        scene.frozenFrames.cancelPrepared()
        // This handoff's own alpha fade is the only source fact for restoring what it hid. Keep it
        // as a transient set: no second visibility state and no per-window pose copy survives.
        val faded=handoff?.let { interrupted ->
            LinkedHashSet<WindowId>(interrupted.affected).apply {
                hiddenReveal?.forEach {target ->(target.id as? ShellTargetId.Window)?.let {add(it.id)} }
            }
        }?.takeIf {it.isNotEmpty()}
        handoff=null;hiddenReveal=null;revealing.clear()
        result = ShellCommandResult.Rejected(reason,resized.toList())
        // A failed or partial transaction must leave every affected live window at its real
        // committed boundary before the old plan is re-published or re-solved.
        val affectedLive=source.affected.filter {scene.windows[it]!=null}
        for(id in affectedLive)scene.windows[id]?.adoptCommittedGeometry()
        if(resized.isEmpty()) {
            val prepared=preparedHidden.toList()
            if(faded==null) plan?.let {publish(it)} else restoreFadedSources(faded)
            for(id in prepared) {scene.windows[id]?.minimize(true);residency.park(id)}
            preparedHidden.clear()
            return
        }
        val original=desktop.state.value
        // The real committed frame is the only boundary the repaired topology may use. Update the
        // presentation's logical geometry before solving so readiness and future plans agree.
        for(id in resized)scene.windows[id]?.adoptCommittedGeometry()
        val actual=allFacts().mapValues { (id,fact) ->
            scene.windows[id]?.committedPresentationSize?.let {size ->fact.copy(sizing=fact.sizing.copy(width=size.width,height=size.height))}?:fact
        }
        val reference=anchor?:source.reference
        val preferences=plan?.preferences?:appliedPreferences
        fun solve(target: ShellDesktopSnapshot): ShellPlanResult? {
            val input=ShellLayoutInput(original,target,metadata.revision,actual,reference,preferences,allowResize=false)
            return when(target.mode) {
                ShellDesktopMode.TILED ->ShellTilingLayout().plan(input)
                ShellDesktopMode.FOCUS ->ShellFocusLayout().plan(input)
                ShellDesktopMode.FREEFORM ->null
            }
        }
        var state=original
        var solved=solve(state)
        if(solved is ShellPlanResult.Rejected) {
            state=when(state.mode) {
                ShellDesktopMode.TILED ->state.withTopology(rows=state.rows.map {row ->row.copy(columns=row.columns.flatMap {column ->
                    val changed=column.members.filter {it.id in resized}
                    if(changed.isEmpty() || column.members.size==1)listOf(column) else {
                        val kept=column.members.filterNot {it.id in resized}
                        listOfNotNull(column.copy(members=kept).takeIf {kept.isNotEmpty()})+
                            changed.map {ShellColumn(desktop.columnId(),0,listOf(it.copy(heightCells=0,heightLocked=false)))}
                    }
                })})
                ShellDesktopMode.FOCUS ->state.withTopology(tasks=state.tasks.flatMap {task ->
                    val changed=task.members.filter {it.id in resized}
                    if(changed.isEmpty() || task.members.size==1)listOf(task) else {
                        val kept=task.members.filterNot {it.id in resized}
                        listOfNotNull(task.copy(members=kept).takeIf {kept.isNotEmpty()})+
                            changed.map {ShellTask(desktop.taskId(),listOf(it.copy(xM=0.0,yM=0.0)))}
                    }
                }).let {target ->target.copy(activeTask=target.tasks.firstOrNull {task ->task.members.any {it.id==original.selected}}?.id?:target.tasks.firstOrNull()?.id)}
                ShellDesktopMode.FREEFORM ->state
            }
            solved=solve(state)
        }
        var freed=emptySet<WindowId>()
        if(solved is ShellPlanResult.Rejected) {
            freed=resized
            state=state.without(freed)
            solved=solve(state)
        }
        val valid=(solved as? ShellPlanResult.Success)?.plan
        val windows=LinkedHashMap(valid?.windows?:plan?.windows.orEmpty().filterKeys {it in state.membership})
        val mutations=ArrayList(valid?.metadata.orEmpty())
        val fadedIds=faded.orEmpty()
        val free=LinkedHashSet<WindowId>()
        for(id in resized)if(id !in state.membership)free+=id
        // A free source genuinely hid by this handoff keeps its real current pose; its alpha is the
        // only thing the failed transition changed.
        for(id in fadedIds)if(id !in state.membership && id !in preparedHidden && id !in outgoing && scene.windows[id]!=null)free+=id
        for(id in free) {
            val fact=actual[id]?:continue
            val window=scene.windows[id]
            val wasFaded=id in fadedIds
            val visible=if(wasFaded && id !in original.membership)
                window!=null && !window.minimized && window.placed && window.root.enabled && id !in outgoing &&
                    metadata.get(id,ShellMetadata.windowOptions)?.minimized!=true
            else plan?.windows?.get(id)?.interactive==true ||
                id !in original.membership && window!=null && !window.minimized && window.desktopAlpha>0f
            val pose=window?.shellPose()?:fact.pose
            val local=reference.relative(pose).position
            windows[id]=ShellPlannedWindow(id,ShellRect(local.x.toDouble(),local.y.toDouble(),fact.widthM,fact.heightM),
                ShellContentSize(fact.sizing.width,fact.sizing.height),pose.takeIf {visible},visible)
            val options=metadata.get(id,ShellMetadata.windowOptions)?:ShellWindowOptions()
            mutations+=WindowMetadataMutation.Put(id,ShellMetadata.windowOptions,options.copy(minimized=!visible))
        }
        // Members faded by this handoff must be in the repaired affected set even when their real
        // size never moved, or publish would leave them at alpha 0. Closed/minimized/background
        // presentations stay out: the committed plan still decides whether they are visible.
        val restored=fadedIds.filterTo(LinkedHashSet<WindowId>()) {id ->
            id !in preparedHidden && id !in outgoing && id in windows &&
                scene.windows[id]?.minimized==false &&
                scene.host.registry.windows.value[id]?.state.let {it==WindowState.OPEN || it==WindowState.OPENING}
        }
        val prepared=preparedHidden.toList()
        val repaired=ShellDesktopPlan(original.revision,metadata.revision,valid?.topology?:state,windows,
            affectedPlanWindows(plan,windows)+free.filter {it in windows}+restored,mutations,reference,preferences,
            (valid?.limited.orEmpty()+freed.associateWith {reason}))
        if(!desktop.canCommit(repaired.sourceRevision,repaired.topology) || !metadata.commit(repaired.metadataRevision,repaired.metadata))return
        check(desktop.commit(repaired.sourceRevision,repaired.topology))
        transitions.adopt(repaired)
        publish(repaired)
        for(id in prepared) {scene.windows[id]?.minimize(true);residency.park(id)}
        preparedHidden.clear()
    }
    fun opened(window: ModelWindow) { if(!window.persistent && window.id!=ImmersiveScene.MANAGEMENT_ID)residency.opened(window.id) }
    fun geometryChanged(id: WindowId) {if(id in desktop.state.value.membership)geometryDirty=true}
    fun contentCommitted(id: WindowId) {
        transitions.contentCommitted(id)
        // A late native commit from an unrelated transaction no longer has a late marker, so the
        // committed size can differ from the published target. Queue one safe replan instead of
        // letting pure desktop geometry go stale. Matching current targets and free windows need none.
        if(id !in desktop.state.value.membership || transitions.preparing(id))return
        val target=plan?.windows?.get(id)?.size?:return
        val committed=scene.windows[id]?.committedPresentationSize?:return
        if(committed!=target)geometryChanged(id)
    }
    fun setDerivedHidden(id: WindowId,hidden: Boolean)=residency.setDerivedHidden(id,hidden)
    fun restoreFollower(id: WindowId): Boolean {
        val record=scene.host.registry.windows.value[id]?:return false
        if(record.state!=WindowState.OPEN && record.state!=WindowState.OPENING)return false
        scene.windows[id]?.let {it.minimize(false);return true}
        openingForDesktop=id
        return try {scene.host.recreateImmersiveEndpoint(id)}finally {openingForDesktop=null}
    }
    fun removed(id: WindowId) {
        if(spanEdit?.id==id)endSpanEdit(true)
        if(pendingCenter==id)pendingCenter=null
        if(frozenCenter==id)frozenCenter=null
        navigationFreeze=null
        contexts.keys.removeAll {it==id || (it as? Pair<*,*>)?.first==id};residency.closed(id);accessoryMotion.retired(id);outgoing.remove(id);preparedHidden.remove(id);presented.remove(id)
        desktop.remove(id)
        if(grabbed?.window?.id==id)cancelManipulation()
        if(dragFeedback?.let {id in it.ghosts || id in it.hidden}==true) {
            dragFeedback=null;previewMoved=emptySet()
        }
        if(desktop.state.value.mode==ShellDesktopMode.FREEFORM) {
            plan=null;transitions.adopt(null);controller.request(ShellDesktopCommand.Cancel);preview=null
        } else geometryDirty=true
    }
    fun retired(id: WindowId) { if(spanEdit?.id==id)endSpanEdit(true);contexts.keys.removeAll {it==id || (it as? Pair<*,*>)?.first==id};accessoryMotion.retired(id);presented.remove(id)
        if(dragFeedback?.let {id in it.ghosts || id in it.hidden}==true) {
            dragFeedback=null;previewMoved=emptySet()
        }
    }
    fun minimized(id: WindowId) { request(ShellDesktopCommand.Minimize(id)) }
    fun restored(id: WindowId) { if(id in desktop.state.value.membership)request(ShellDesktopCommand.Restore(id)) }
    fun adoptPose(id: WindowId) { scene.windows[id]?.let {it.adoptDistanceBaseline();it.rememberPresentation()} }
    fun beginManipulation(hit: ModelHit): Boolean {
        if(transitions.preparing || scene.panels.modal(hit.window.id) || scene.hasDependentWindow(hit.window.id))return false
        val tiled = hit.window.managed && desktop.state.value.mode == ShellDesktopMode.TILED
        val current = plan
        if (tiled && current == null) return false
        grabbed=hit;candidate=null;dragPoint=hit.window.shellPose().position
        gridHighlight=null;dragLocal=Vector3.ZERO;dragArc=0.0;dragY=0f;dragFold=null
        focusCandidate=false;dragQueued=false
        if (tiled) {
            // The direct pose is composed with the row reference every frame. Keep the start
            // rotation/scale in reference-local space; storing the world rotation here would
            // multiply the reference rotation again on every drag and accumulate full turns.
            val local=checkNotNull(current).reference.relative(hit.window.shellPose())
            val state=desktop.state.value
            val owner=state.membership[hit.window.id] as? ShellMembership.Tiled
            val geometry=owner?.let {current.tiledGeometry?.rows?.get(it.workspace) }
            val position=geometry?.positions?.get(hit.window.id)
            val arc=position?.let {geometry.arcs.getOrNull(it)}
            if (arc != null) {
                val rowIndex=state.topology.rowPositions[owner.workspace]
                val activeIndex=state.activeRow?.let {state.topology.rowPositions[it]}
                val fold=current.tiledGeometry?.folds?.get(owner.workspace)
                    ?: if(rowIndex!=null && activeIndex!=null)
                        ShellFoldLayout.layout(state.rows.size, activeIndex,
                            current.preferences.distanceM.toDouble()).getOrNull(rowIndex)
                    else null
                if (fold != null && abs(cos(fold.pitch)) > 1e-4) {
                    dragFold=fold
                    dragArc=arc
                    val v=(local.position.y-fold.lowerY)/cos(fold.pitch)
                    dragY=(v-fold.height/2).toFloat()
                }
            }
        }
        hit.window.interruptMotion()
        if(hit.window.managed) {
            logGesture("begin", hit.window.id, if (hit.control.isResize) "resize" else "move")
            editLease=scene.scheduler.acquire(hit.window.poseTarget,ShellPoseDriver.DIRECT)
        }
        return true
    }
    fun beginManagedPointer(point: Vector3) {
        managedPointer=point
    }
    fun managedPointer(point: Vector3) {
        val previous=managedPointer?:return
        managedPointer=point
        managedDrag(point-previous)
    }
    fun managedDrag(delta: Vector3) {
        val hit=grabbed?:return
        if(hit.window.id !in desktop.state.value.membership)return
        if(desktop.state.value.mode==ShellDesktopMode.TILED) {
            val reference=plan?.reference?:return
            val state=desktop.state.value
            val owner=state.membership[hit.window.id] as? ShellMembership.Tiled?:return
            val row=state.rows.getOrNull(state.topology.rowPositions[owner.workspace]?:-1)?:return
            val local=reference.rotation.conjugate().rotateVector(delta)
            dragArc += local.x
            val fold=dragFold
            dragY += if (fold == null) local.y else (local.y / cos(fold.pitch)).toFloat()
            val viewport=ShellCurvedViewport(plan?.preferences?:return)
            val surface=if (fold == null) viewport.rowTransform(row.focusU)
                .compose(viewport.surface(dragArc,dragY.toDouble()))
                else viewport.foldPoint(dragArc,dragY.toDouble(),row.focusU,fold)
            val pose=reference.compose(surface)
            editLease?.let {scene.scheduler.presentDirect(it,pose.position,pose.rotation,pose.scale)}
            dragQueued=true
            return
        }
        dragPoint=(dragPoint?:return)+delta
        dragQueued=true
    }
    private fun dragIntersection(pose: ShellPose,eye: Vector3,point: Vector3): Vector3? {
        val h=pose.relative(ShellPose(eye)).position
        val q=pose.relative(ShellPose(point)).position
        val delta=q-h
        if(abs(delta.z)<.00001f)return null
        val t=-h.z/delta.z
        return if(t>0f)h+delta*t else null
    }
    private fun processManagedDrag() {
        if(!dragQueued)return
        dragQueued=false
        val hit=grabbed?:return
        val state=desktop.state.value
        if(state.mode==ShellDesktopMode.FOCUS) {
            val point=dragPoint?:return
            val eye=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}
            if(eye==null) {cancelPreview();focusCandidate=false;return}
            val local=anchor?.let {dragIntersection(it,eye,point)}
            if(local==null) {cancelPreview();focusCandidate=false;return}
            val x=local.x.toDouble();val y=local.y.toDouble()
            if(focusCandidate && focusX==x && focusY==y)return
            focusX=x;focusY=y;focusCandidate=true
            val value=execute(ShellDesktopCommand.MoveFocusMember(hit.window.id,x,y),true)
            if(value is ShellCommandResult.Rejected || value==ShellCommandResult.Unchanged)cancelPreview()
            if(value is ShellCommandResult.Preview) {
                val feedback=DragFeedback(value.id,hit.window.id,setOf(hit.window.id),emptySet())
                dragFeedback=feedback
                presentDragPreview(hit.window.id,value.plan,feedback)
            }
            return
        }
        val current=plan?:return
        val fact=facts(hit.window.id)?:return
        val owner=state.membership[hit.window.id] as? ShellMembership.Tiled?:return
        val row=state.rows.getOrNull(state.topology.rowPositions[owner.workspace]?:-1)
        if(row==null) {dropDragCandidate(hit.window.id);return}
        val sourceColumn=row.columns.firstOrNull {it.id==owner.column}
        if(sourceColumn==null) {dropDragCandidate(hit.window.id);return}
        // One feasibility source: the drag gate and the command both call the height solver.
        val canStack: (ShellColumn)->Boolean = { target ->
            if(target.id==sourceColumn.id)false else {
                val targetFacts=target.members.mapNotNull {facts(it.id)}
                targetFacts.size==target.members.size && targetFacts.isNotEmpty() &&
                    tiling.widthRange(targetFacts+fact)?.contains(target.widthCells)==true &&
                    tiling.stackHeights(targetFacts+fact)!=null
            }
        }
        val destination=ShellTiledDragTarget.destination(row,current,hit.window.id,
            dragArc,dragY.toDouble(),candidate,canStack)
        if(destination==null) {dropDragCandidate(hit.window.id);return}
        if(destination==candidate && dragFeedback!=null)return
        candidate=destination
        val value=when(destination) {
            is ShellTiledDrop.Stack -> execute(ShellDesktopCommand.StackTiledMember(
                hit.window.id,destination.column,destination.index),true)
            is ShellTiledDrop.Swap -> execute(ShellDesktopCommand.SwapTiledMember(hit.window.id,destination.column),true)
            is ShellTiledDrop.Reorder -> execute(ShellDesktopCommand.ReorderTiledMember(
                hit.window.id,destination.index),true)
            is ShellTiledDrop.Split -> execute(ShellDesktopCommand.SplitTiledMember(
                hit.window.id,destination.before),true)
        }
        if(value !is ShellCommandResult.Preview) {dropDragCandidate(hit.window.id);return}
        val feedback=dragFeedbackFor(current,hit.window.id,value.id,value.plan,destination)
        dragFeedback=feedback
        presentDragPreview(hit.window.id,value.plan,feedback)
        gridHighlight=gridHighlightFor(hit.window.id,value.plan)
    }

    /** Ghosts and temporary body hiding implied by one candidate; the UI never decides this itself. */
    private fun dragFeedbackFor(source: ShellDesktopPlan,dragged: WindowId,previewId: Long,
        plan: ShellDesktopPlan,drop: ShellTiledDrop): DragFeedback {
        val sets=shellDropFeedback(source,plan,dragged,drop)
        return DragFeedback(previewId,dragged,sets.ghosts,sets.hidden)
    }

    /** Target span highlight in row-local body coordinates, never the envelope's title band. */
    private fun gridHighlightFor(id: WindowId,plan: ShellDesktopPlan): ShellGridHighlight? {
        val owner=plan.topology.membership[id] as? ShellMembership.Tiled?:return null
        val row=plan.topology.rows.getOrNull(plan.topology.topology.rowPositions[owner.workspace]?:-1)
            ?:return null
        val column=row.columns.firstOrNull {it.id==owner.column}?:return null
        val slot=column.members.firstOrNull {it.id==id}?:return null
        val rect=plan.windows[id]?.rect?:return null
        val geometry=plan.tiledGeometry?.rows?.get(row.id)?:return null
        val offsetY=geometry.positions[id]?.let {geometry.bodyOffsets.getOrNull(it)?.y}?:0f
        val bodyTop=(rect.y-offsetY)+slot.heightCells*ShellDesktopDefaults.CELL_M/2
        return ShellGridHighlight(column.widthCells,slot.heightCells,bodyTop.toFloat(),windowId=id)
    }

    private fun dropDragCandidate(skip: WindowId) {
        candidate=null
        gridHighlight=null
        cancelPreview(skip)
    }
    /**
     * A preview moves the real window of every member that is already expanded on this desktop, so
     * it gives way continuously instead of leaving a duplicate grey copy. New or unexpanded targets
     * keep their ghost, drawn by the candidate presentation.
     */
    private fun presentPreview(candidate: ShellDesktopPlan, skip: WindowId? = null) {
        val membership = desktop.state.value.membership
        if (membership.isEmpty()) return
        val targets = ArrayList<ShellTransitionTarget>()
        for (id in candidate.affected) {
            if (id == skip || id !in membership) continue
            val planned = candidate.windows[id] ?: continue
            val pose = planned.pose ?: continue
            if (!planned.interactive) continue
            val window = scene.windows[id] ?: continue
            if (window.minimized || !window.placed || !window.root.enabled) continue
            targets += ShellTransitionTarget(window.poseTarget, pose)
        }
        if (targets.isNotEmpty()) scene.scheduler.submit(
            ShellTransitionBatch(targets, provider.desktopPreferences.reducedMotion))
    }

    /**
     * Drag-specific give-way. It walks the union of the previous and the new candidate, so a member
     * that stops being affected returns to its committed target instead of staying where the last
     * preview left it. Hidden members keep their committed pose under a ghost.
     */
    private fun presentDragPreview(dragged: WindowId, candidate: ShellDesktopPlan, feedback: DragFeedback) {
        if (desktop.state.value.mode != ShellDesktopMode.TILED) candidate.windows[dragged]?.pose?.let { pose ->
            editLease?.let { scene.scheduler.presentDirect(it, pose.position, pose.rotation, pose.scale) }
        }
        val committed = plan ?: return
        val targets = ArrayList<ShellTransitionTarget>()
        val moved = LinkedHashSet<WindowId>()
        val touched = LinkedHashSet<WindowId>(previewMoved)
        touched += candidate.affected
        for (id in touched) {
            if (id == dragged || id in feedback.hidden) continue
            val window = scene.windows[id] ?: continue
            if (window.minimized || !window.placed || !window.root.enabled) continue
            val planned = candidate.windows[id]
            if (planned != null && planned.interactive && planned.pose != null &&
                id in candidate.topology.membership) {
                targets += ShellTransitionTarget(window.poseTarget, planned.pose)
                moved += id
                continue
            }
            val base = committed.windows[id]
            if (base != null && base.interactive && base.pose != null) {
                targets += ShellTransitionTarget(window.poseTarget, base.pose)
            }
        }
        previewMoved = moved
        if (targets.isNotEmpty()) scene.scheduler.submit(
            ShellTransitionBatch(targets, provider.desktopPreferences.reducedMotion))
    }
    fun endManipulation(cancelled: Boolean=false) {
        val hit=grabbed?:return
        if(!cancelled)processManagedDrag()
        grabbed=null;dragPoint=null;managedPointer=null;dragQueued=false;focusCandidate=false
        gridHighlight=null;dragLocal=Vector3.ZERO;dragArc=0.0;dragY=0f;dragFold=null
        logGesture("end", hit.window.id, if (hit.control.isResize) "resize" else "move",
            if (cancelled) "cancelled" else if (preview == null) "no_preview" else "commit")
        editLease?.close();editLease=null
        if(hit.window.managed) {
            if(cancelled || preview==null)cancelPreview()else applyPreview()
        } else adoptPose(hit.window.id)
        accessoryMotion.released(hit.window.id);candidate=null
    }
    fun cancelManipulation() {grabbed?.window?.cancel();endManipulation(true)}
    val spanEditActive get() = spanEdit != null
    /**
     * Starts a continuous managed size draft. Only the presented geometry and the grey stand-in
     * move; the real content size, persisted span and topology change on release, once.
     */
    fun beginSpanEdit(hit: ModelHit): Boolean {
        if (closed || transitions.preparing || scene.panels.modal(hit.window.id) ||
            scene.hasDependentWindow(hit.window.id)) return false
        // One size gesture owns the draft; a second corner cannot overwrite its lease.
        if (spanEdit != null) return false
        if (!hit.control.isResize) return false
        val id = hit.window.id
        val state = desktop.state.value
        val owner = state.membership[id] as? ShellMembership.Tiled ?: return false
        val rowIndex = state.topology.rowPositions[owner.workspace] ?: return false
        val row = state.rows.getOrNull(rowIndex) ?: return false
        val column = row.columns.firstOrNull { it.id == owner.column } ?: return false
        val columnFacts = column.members.map { facts(it.id) ?: return false }
        val widthCells = tiling.widthRange(columnFacts) ?: return false
        val fact = columnFacts.first { it.id == id }
        val heightRange = tiling.heightRange(fact) ?: return false
        val capacity = tiling.heightCapacity(columnFacts) ?: return false
        val others = column.members.filter { it.id != id }.sumOf { it.heightCells.coerceAtLeast(0) }
        val slot = column.members.first { it.id == id }
        val window = scene.windows[id] ?: return false
        val lease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.RESIZE) ?: return false
        if (!window.beginManagedSpanPreview()) { lease.close(); return false }
        val start = window.geometry
        val startPose = window.shellPose()
        val anchor = ShellSpanAnchor(hit.control, startPose, start.widthM, start.heightM)
        if (!anchor.valid) {
            lease.close(); window.endManagedSpanPreview(); return false
        }
        window.interruptMotion()
        val cell = ShellDesktopDefaults.CELL_M.toFloat()
        val maxHeightCells = (capacity - others).coerceAtLeast(heightRange.first)
        // A fixed axis keeps its real body size; the integer slot may still pad around it.
        val lowWidth = if (fact.sizing.minWidth == fact.sizing.maxWidth) start.widthM
            else minOf(start.widthM, widthCells.first * cell)
        val highWidth = if (fact.sizing.minWidth == fact.sizing.maxWidth) start.widthM
            else maxOf(start.widthM, widthCells.last * cell)
        val lowHeight = if (fact.sizing.minHeight == fact.sizing.maxHeight) start.heightM
            else minOf(start.heightM, heightRange.first * cell)
        val highHeight = if (fact.sizing.minHeight == fact.sizing.maxHeight) start.heightM
            else maxOf(start.heightM, minOf(heightRange.last, maxHeightCells) * cell)
        spanEdit = SpanEdit(id, hit.control, startPose, anchor,
            ShellSpanDraft(hit.control, start.widthM, start.heightM, lowWidth..highWidth, lowHeight..highHeight),
            lease, widthCells, heightRange, column.widthCells, slot.heightCells, capacity, others,
            owner.column, HashMap(allFacts()),
            ShellScalarMotion(start.widthM), ShellScalarMotion(start.heightM), start.widthM, start.heightM,
            state.revision, window.pixelsPerMeter, fact.sizing, start.widthM, start.heightM,
            resizeGrid(anchor, hit.control, highWidth, highHeight))
        spanPreview = null
        gridHighlight = null
        logGesture("begin", id, "span", hit.control.name)
        return true
    }

    /**
     * The gesture's own flat lattice: origin at the fixed corner, one legal maximum in every
     * direction the grabbed corner can move, plus one step of margin. Frozen for the whole gesture.
     */
    private fun resizeGrid(anchor: ShellSpanAnchor, control: ModelControl,
        highWidth: Float, highHeight: Float): ShellResizeGrid {
        val step = ShellDesktopDefaults.SNAP_STEP_M
        val x0 = if (control.resizeX >= 0) 0.0 else -highWidth.toDouble()
        val x1 = if (control.resizeX >= 0) highWidth.toDouble() else 0.0
        val y0 = if (control.resizeY >= 0) 0.0 else -highHeight.toDouble()
        val y1 = if (control.resizeY >= 0) highHeight.toDouble() else 0.0
        val pose = anchor.gridPose()
        // Just behind the body plane so the lattice never fights the window it belongs to.
        val behind = pose.position - pose.rotation.rotateVector(Vector3(0f, 0f, .003f))
        return ShellResizeGrid(ShellPose(behind, pose.rotation, pose.scale),
            x0 - step, x1 + step, y0 - step, y1 + step)
    }

    fun spanDrag(delta: Vector3) {
        val edit = spanEdit ?: return
        val window = scene.windows[edit.id] ?: return
        if (!spanEditValid(edit)) { endSpanEdit(true); return }
        val local = localDelta(edit.startPose.rotation, delta)
        // The gesture supplies incremental Stage metres; the draft accumulates them once.
        edit.draft.addLocalDelta(local.x / edit.startPose.scale, local.y / edit.startPose.scale)
        if (abs(edit.draft.widthM - edit.startWidthM) > .001f) edit.editedX = true
        if (abs(edit.draft.heightM - edit.startHeightM) > .001f) edit.editedY = true
        val pose = edit.anchor.pose(edit.draft.widthM, edit.draft.heightM)
        scene.scheduler.presentDirect(edit.lease, pose.position, pose.rotation, pose.scale)
        window.draftManagedSpan(edit.draft.widthM, edit.draft.heightM)
        val now = System.nanoTime()
        val reduced = provider.desktopPreferences.reducedMotion
        edit.previewWidth.target(edit.draft.widthM, now, reduced)
        edit.previewHeight.target(edit.draft.heightM, now, reduced)
        updateSpanTarget(edit)
    }

    /** A constraint change under the hand ends the gesture instead of committing a stale target. */
    private fun spanEditValid(edit: SpanEdit): Boolean {
        if (desktop.state.value.revision != edit.revision) return false
        val fact = facts(edit.id) ?: return false
        return fact.pixelsPerMeter == edit.pixelsPerMeter && fact.sizing == edit.sizing
    }

    private fun snapSpanCells(edit: SpanEdit): Pair<Int, Int> {
        val width = ShellSpanSnap.nearest(edit.draft.widthM.toDouble(), edit.widthCells,
            edit.originalWidthCells, keepOriginal = !edit.editedX) ?: edit.originalWidthCells
        val maxHeight = (edit.capacity - edit.othersCells).coerceAtLeast(edit.heightCells.first)
        val height = ShellSpanSnap.nearest(edit.draft.heightM.toDouble(),
            edit.heightCells.first..minOf(edit.heightCells.last, maxHeight),
            edit.originalHeightCells, keepOriginal = !edit.editedY) ?: edit.originalHeightCells
        return width to height
    }

    /**
     * Chooses the discrete size the gesture currently shows. The same preview is what release
     * applies, so the outline, the label and the committed pixels can never disagree.
     */
    private fun updateSpanTarget(edit: SpanEdit) {
        val (snapWidth, snapHeight) = snapSpanCells(edit)
        val key = SpanTargetKey(snapWidth, snapHeight, edit.editedX, edit.editedY, edit.revision)
        val cached = edit.target
        if (key == edit.targetKey && cached != null && controller.pendingPreview?.first == cached.previewId) return
        val result = searchSpanTarget(edit)
        val size = (result as? ShellCommandResult.Preview)?.plan?.windows?.get(edit.id)?.size
        if (result !is ShellCommandResult.Preview || size == null) {
            edit.target = null
            edit.targetKey = null
            return
        }
        edit.target = SpanTarget(snapWidth, snapHeight,
            snapWidth * ShellDesktopDefaults.CELL_M.toFloat(),
            snapHeight * ShellDesktopDefaults.CELL_M.toFloat(), size, result.id)
        edit.targetKey = key
    }

    /** Stable neighbour give-way: the dragged body follows the hand, the row follows damped values. */
    private fun updateSpanPreview() {
        val edit = spanEdit ?: return
        val currentPlan = plan ?: return
        val now = System.nanoTime()
        edit.previewWidth.tick(now)
        edit.previewHeight.tick(now)
        val width = edit.previewWidth.value
        val height = edit.previewHeight.value
        if (abs(width - edit.lastPreviewWidth) <= .003f && abs(height - edit.lastPreviewHeight) <= .003f) return
        edit.lastPreviewWidth = width
        edit.lastPreviewHeight = height
        val state = desktop.state.value
        val input = ShellLayoutInput(
            source = state,
            target = state,
            metadataRevision = metadata.revision,
            facts = edit.facts,
            reference = currentPlan.reference,
            preferences = currentPlan.preferences,
            affected = state.membership.keys,
            allowResize = true,
            geometrySource = currentPlan,
        )
        val geometry = currentPlan.tiledGeometry ?: return
        val result = tiling.previewSpan(input, geometry, ShellSpanPreview(edit.id, width, height))
        if (result is ShellPlanResult.Success) {
            spanPreview = result.plan
            presentPreview(result.plan, skip = edit.id)
        }
    }

    /** Release commits the span the gesture is already showing, never a freshly re-chosen one. */
    fun endSpanEdit(cancelled: Boolean): Boolean {
        val edit = spanEdit ?: return false
        logGesture("end", edit.id, "span", if (cancelled) "cancelled" else "release")
        val window = scene.windows[edit.id]
        if (!cancelled && window != null) updateSpanTarget(edit)
        val target = if (cancelled) null else edit.target
        val unchanged = target == null ||
            (target.widthCells == edit.originalWidthCells && target.heightCells == edit.originalHeightCells)
        if (window == null || target == null || unchanged) {
            // No real change: never lock a span the user did not edit.
            spanEdit = null
            spanPreview = null
            gridHighlight = null
            edit.lease.close()
            window?.endManagedSpanPreview()
            window?.clearManagedSpan()
            cancelPreview()
            return true
        }
        // Keep the released draft visible until the real target geometry replaces it. The visual
        // preview hands over to prepareDesktopSize instead of being ended first.
        val pose = edit.anchor.pose(target.widthM, target.heightM)
        scene.scheduler.presentDirect(edit.lease, pose.position, pose.rotation, pose.scale)
        window.draftManagedSpan(target.widthM, target.heightM)
        spanEdit = null
        spanPreview = null
        gridHighlight = null
        edit.lease.close()
        val applied = applyPreview()
        if (applied !is ShellCommandResult.Accepted && applied !is ShellCommandResult.Unchanged) {
            // A busy or rejected apply must not leave a permanent grey stand-in.
            window.endManagedSpanPreview()
            window.clearManagedSpan()
            restoreTargets()
        }
        return true
    }

    /**
     * Nearest legal integer span first, then the next nearest only if the complete layout refuses
     * it. The search is bounded and runs once per quantized step; Move never enumerates the desktop.
     */
    private fun searchSpanTarget(edit: SpanEdit): ShellCommandResult {
        val cell = ShellDesktopDefaults.CELL_M.toFloat()
        val maxHeight = (edit.capacity - edit.othersCells).coerceAtLeast(edit.heightCells.first)
        val heightRange = edit.heightCells.first..minOf(edit.heightCells.last, maxHeight)
        // An axis the user did not move keeps its committed span; only edited axes are re-chosen.
        val widths = if (edit.editedX)
            ShellSpanSnap.candidates(edit.widthCells, edit.originalWidthCells, keepOriginal = false)
        else intArrayOf(edit.originalWidthCells)
        val heights = if (edit.editedY)
            ShellSpanSnap.candidates(heightRange, edit.originalHeightCells, keepOriginal = false)
        else intArrayOf(edit.originalHeightCells)
        val candidates = ArrayList<Pair<Int,Int>>(widths.size * heights.size)
        for (w in widths) for (h in heights)
            if (h + edit.othersCells <= edit.capacity) candidates += w to h
        if (candidates.isEmpty())
            return ShellCommandResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(edit.id))
        val draftWidth = edit.draft.widthM
        val draftHeight = edit.draft.heightM
        candidates.sortWith(compareBy<Pair<Int,Int>> {
            val dw = it.first * cell - draftWidth
            val dh = it.second * cell - draftHeight
            dw * dw + dh * dh
        }.thenBy { if (it.first == edit.originalWidthCells && it.second == edit.originalHeightCells) 0 else 1 }
            .thenBy { it.first }.thenBy { it.second })
        var last: ShellCommandResult =
            ShellCommandResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(edit.id))
        for ((w,h) in candidates.take(MAX_SPAN_CANDIDATES)) {
            val result = execute(ShellDesktopCommand.ResizeMemberSpan(edit.id, w, h), true)
            if (result is ShellCommandResult.Preview) return result
            last = result
        }
        return last
    }

    /** The discrete landing slot of the current size gesture: outline plus readable label. */
    internal val spanTargetSpec: ShellDesktopCardSpec? get() {
        val edit = spanEdit ?: return null
        val target = edit.target ?: return null
        return ShellDesktopCardSpec(
            windowId = edit.id,
            kind = ShellDesktopCardKind.GHOST,
            pose = edit.anchor.pose(target.widthM, target.heightM),
            widthM = target.widthM,
            heightM = target.heightM,
            contentSize = target.size,
            key = shellDesktopDragGhostKey(edit.id),
            outlineOnly = true,
        )
    }

    /** The size gesture's own flat lattice; null while a move gesture owns the curved row grid. */
    internal val resizeGrid: ShellResizeGrid? get() = spanEdit?.grid

    private fun localDelta(rotation: com.pico.spatial.core.math.Quat, delta: Vector3): Vector3 {
        val x = rotation.rotateVector(Vector3(1f,0f,0f))
        val y = rotation.rotateVector(Vector3(0f,1f,0f))
        return Vector3(delta.x*x.x+delta.y*x.y+delta.z*x.z, delta.x*y.x+delta.y*y.y+delta.y*y.z, 0f)
    }

    /**
     * Next legal column width for the arrange menu. Returns null at the real bound so the control
     * disables instead of sending a span the layout would reject.
     */
    fun nextColumnWidth(row: ShellWorkspaceId, column: ShellColumnId, direction: Int): Int? {
        val state = desktop.state.value
        val rowState = state.rows.firstOrNull { it.id == row } ?: return null
        val target = rowState.columns.firstOrNull { it.id == column } ?: return null
        val columnFacts = target.members.map { facts(it.id) ?: return null }
        if (columnFacts.isEmpty()) return null
        val range = tiling.widthRange(columnFacts) ?: return null
        return ShellSpanSnap.next(target.widthCells, direction, range)
    }

    /** Next legal member height for the arrange menu, bounded by the shared column capacity. */
    fun nextMemberHeight(id: WindowId, direction: Int): Int? {
        val state = desktop.state.value
        val owner = state.membership[id] as? ShellMembership.Tiled ?: return null
        val rowIndex = state.topology.rowPositions[owner.workspace] ?: return null
        val row = state.rows.getOrNull(rowIndex) ?: return null
        val column = row.columns.firstOrNull { it.id == owner.column } ?: return null
        val slot = column.members.firstOrNull { it.id == id } ?: return null
        val columnFacts = column.members.map { facts(it.id) ?: return null }
        val capacity = tiling.heightCapacity(columnFacts) ?: return null
        val others = column.members.filter { it.id != id }.sumOf { it.heightCells.coerceAtLeast(0) }
        val range = tiling.heightRange(columnFacts.first { it.id == id }) ?: return null
        val maxHeight = (capacity - others).coerceAtLeast(range.first)
        return ShellSpanSnap.next(slot.heightCells, direction, range.first..minOf(range.last, maxHeight))
    }
    fun pause(nowNanos: Long) {cancelManipulation();if(spanEdit!=null)endSpanEdit(true);pendingKey=null;transitions.pause(nowNanos)}
    fun resume(nowNanos: Long) {transitions.resume(nowNanos)}
    fun enqueue(action: DesktopAction) {pendingKey=action}
    override fun protections(id: WindowId): Int {
        val window=scene.windows[id]?:return 0
        var bits=0
        fun protect(reason: ShellResidencyProtection) {bits=bits or (1 shl reason.ordinal)}
        if(scene.interactions.capture?.window==id || window.dragging)protect(ShellResidencyProtection.CAPTURE)
        if(scene.panels.modal(id) || scene.hasDependentWindow(id) || scene.imeActive(id) ||
            scene.focused==id && window.hostUiView?.findFocus()?.onCheckIsTextEditor()==true)protect(ShellResidencyProtection.MODAL_IME)
        if(scene.sink.hasActiveGuestDrag(id))protect(ShellResidencyProtection.GUEST_DRAG)
        if(window.resizeMotion.busy || transitions.preparing(id))protect(ShellResidencyProtection.CONTENT_PREPARATION)
        if(scene.scheduler.moving(window.poseTarget) || scene.scheduler.rowMoving || window.hasPresentationMotion)protect(ShellResidencyProtection.MOTION)
        if(scene.captureHeld(id))protect(ShellResidencyProtection.SCREENSHOT)
        if(scene.host.contentSessions.playing(id))protect(ShellResidencyProtection.MEDIA_PLAYBACK)
        return bits
    }
    override fun hidden(id: WindowId)=id in outgoing || scene.windows[id]?.minimized==true
    override fun restore(id: WindowId)=ensurePresentation(id)
    override fun park(id: WindowId)=scene.park(id)
    override fun close() {
        if(closed)return
        closed=true
        cancelSpanEdit()
        editLease?.close();editLease=null
        transitions.close();accessoryMotion.close();residency.clear()
        contexts.clear();presented.clear();occupyingPanels.clear()
        handoff=null;hiddenReveal=null;revealing.clear();preparedHidden.clear();outgoing.clear()
        pendingFocus=null;pendingFocusTransition=null;grabbed=null;dragPoint=null;managedPointer=null
        pendingCenter=null;navigationFreeze=null;frozenCenter=null
    }

    /** Drops a held span without scheduling anything on a closing Stage. */
    private fun cancelSpanEdit() {
        spanPreview=null;gridHighlight=null
        val edit=spanEdit?:return
        spanEdit=null
        edit.lease.close()
        scene.windows[edit.id]?.let {it.clearManagedSpan();it.endManagedSpanPreview()}
    }

    private companion object {
        /** Release-time budget for the nearest-legal-span search; Move never enumerates. */
        const val MAX_SPAN_CANDIDATES=32
    }
}
