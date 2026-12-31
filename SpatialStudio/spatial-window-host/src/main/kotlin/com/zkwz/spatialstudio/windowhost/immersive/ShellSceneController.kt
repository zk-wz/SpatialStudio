package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlin.math.*

/** Perspective projection shared by managed move and size gestures. */
internal fun shellDragIntersection(pose: ShellPose,eye: Vector3,point: Vector3): Vector3? {
    val h=pose.relative(ShellPose(eye)).position
    val q=pose.relative(ShellPose(point)).position
    val delta=q-h
    if(abs(delta.z)<.00001f)return null
    val t=-h.z/delta.z
    return if(t>0f)h+delta*t else null
}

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
internal class ShellSceneController(private val scene: ImmersiveScene, lessonReference: ShellPose? = null,private val lessonMode:ShellDesktopMode?=null) : AutoCloseable, ShellTransitionPort, ShellResidencyPort {
    private val teaching = lessonMode != null
    val desktop = if(teaching) ShellDesktop { scene.onboarding.isDemo(it) } else scene.host.workspace.desktop
    private val metadata = scene.host.workspace.metadata
    private val provider get() = scene.activity.applicationContext as SpatialWindowHostProvider
    private val lessonPreferences = if(teaching) DesktopPreferences(distanceM=if(lessonMode==ShellDesktopMode.TILED)DesktopPreferences.DEFAULT_DISTANCE_M else 5f,canopyDistanceM=5f,
        reducedMotion=provider.desktopPreferences.reducedMotion,snapFreeWindows=true) else null
    private val preferences get() = lessonPreferences ?: provider.desktopPreferences
    val transitions = ShellTransitionCoordinator(desktop, metadata, this)
    val controller = ShellDesktopController(desktop, metadata, ::allFacts,
        {centralReference()},
        { preferences }, transitions,{!geometryDirty},
        {scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}}, ::recallPose,
        { scene.placementPose()?.let { head ->
            ShellPose(scene.owner.convertPositionFrom(head.position, null),
                scene.owner.convertRotationFrom(head.rotation, null))
        } })
    val residency = ShellResidency(this)
    private var anchor: ShellPose? = lessonReference
    private var plan: ShellDesktopPlan? = null
    private var appliedPreferences = preferences
    /**
     * Debug surface panel: a preference change applies immediately instead of waiting in a preview.
     * The settings page keeps the existing preview/Apply contract.
     */
    var immediatePreferenceApply=false
    private var restorePlanned = false
    private var closed = false
    private var nextInternal = -1L
    private class PendingNavigation(val action: DesktopAction, val gesture: GestureDirection?) {
        var waitingFor: WindowId? = null
    }
    private val pendingNavigation = ArrayDeque<PendingNavigation>()
    private var openingForDesktop: WindowId?=null
    private val preparedHidden=LinkedHashSet<WindowId>()
    internal val preparedHiddenIds: Set<WindowId> get() = preparedHidden
    private val outgoing=LinkedHashSet<WindowId>()
    private var pendingFocus: ShellTargetId?=null
    private var pendingFocusTransition: Long?=null
    private var previewFocus: ShellTargetId?=null
    private data class DragFeedback(
        val previewId: Long,
        val ghosts: Set<WindowId>,
        val applied: Boolean = false,
    )
    private var dragFeedback: DragFeedback? = null
    private var dragOrigin: ShellDesktopPlan? = null
    private var dragStartPoint=Vector3.ZERO
    /** Members this drag feedback has already submitted a candidate target for. */
    private var previewMoved: Set<WindowId> = emptySet()
    /** Members this handoff actually faded to zero; only they need a staged reveal. */
    private val faded = LinkedHashSet<WindowId>()
    /** Targets frozen by the press that interrupted a navigation; null outside such a press. */
    private val navigationPress=ShellPressMotion(scene.scheduler)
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
        val facts: Map<WindowId, ShellWindowFacts>,
        val previewWidth: ShellScalarMotion,
        val previewHeight: ShellScalarMotion,
        var lastPreviewWidth: Float,
        var lastPreviewHeight: Float,
        val revision: Long,
        val pixelsPerMeter: Float,
        val sizing: LinuxWindowSizing,
        val resizePolicy: WindowResizePolicy,
        val startWidthM: Float,
        val startHeightM: Float,
        val grid: ShellResizeGrid?,
        val canopy: ShellCanopyMember? = null,
        var editedX: Boolean = false,
        var editedY: Boolean = false,
        var targetKey: SpanTargetKey? = null,
        var target: SpanTarget? = null,
        var mousePoint: Vector3? = null,
    )
    /** One target shared by outline, label and release; CANOPY indices represent exact pixels. */
    private data class SpanTarget(
        val widthCells: Int,
        val heightCells: Int,
        val widthM: Float,
        val heightM: Float,
        val size: ShellContentSize,
        val previewId: Long,
        val pose: ShellPose,
    )
    private data class SpanTargetKey(
        val widthCells: Int, val heightCells: Int,
        val editedX: Boolean, val editedY: Boolean,
        val revision: Long,
    )
    private var geometryDirty=false
    var result by mutableStateOf<ShellCommandResult>(ShellCommandResult.Unchanged); private set
    var preview by mutableStateOf<Pair<Long, ShellDesktopPlan>?>(null); private set
    /**
     * The plan a preview is currently presenting. After Apply the controller preview is gone, so the
     * transition's own pending plan keeps the same ghosts and hiding until it publishes.
     */
    internal val presentationPreview: ShellDesktopPlan? get() =
        spanPreview ?: preview?.second
            ?: dragFeedback?.takeIf { it.previewId == transitions.transitionId }
                ?.let { transitions.pendingPlan ?: transitions.applied }
            ?: dragOrigin
    /** Members that must show a grey landing face for the current drag candidate. */
    internal val previewGhosts: Set<WindowId> get() = dragFeedback?.ghosts ?: dragOrigin?.affected.orEmpty()
    private val contexts = mutableMapOf<WindowId, ShellComponents.WindowSample>()
    private var grabbed: ModelHit? = null
    private data class FreeWindowSnap(
        val destination: ShellDestination,
        val sourceRevision: Long,
        val metadataRevision: Long,
        val previewId: Long?,
    )
    private var freeWindowSnap: FreeWindowSnap? = null
    private var candidate: ShellDestination? = null
    private var dragTrack: ShellTrackHit<ShellWorkspaceId>? = null
    private var dragTracks: Map<ShellWorkspaceId,ShellRowTrack> = emptyMap()
    private var dragPoint: Vector3? = null
    private var managedPointer: Vector3? = null
    private var editLease: ShellPoseLease? = null
    private var dragQueued=false
    private var focusCandidate=false
    private var focusX=0.0
    private var focusY=0.0
    private var handoff: ShellDesktopPlan?=null
    private var hiddenReveal: List<ShellTransitionTarget>?=null
    private val revealing=HashSet<WindowId>()
    private val occupyingPanels=HashMap<Any,WindowId>()
    val moving get() = scene.scheduler.motionCount > 0 || handoff!=null || hiddenReveal!=null || scene.frozenFrames.moving
    val canopySlideActive get() = scene.scheduler.canopyMoving
    val currentPlan get() = plan
    val reference get() = anchor

    fun request(command: ShellDesktopCommand): ShellCommandResult = execute(command,false)
    internal fun zoomMember(window: ModelWindow): Boolean = replan(zoomedId = window.id)
    private fun execute(command: ShellDesktopCommand,fromDrag: Boolean): ShellCommandResult {
        // One size gesture owns the topology until it releases; Cancel is the only way out.
        if(spanEdit!=null && !fromDrag && command!=ShellDesktopCommand.Cancel)
            return ShellCommandResult.Rejected(ShellPlanRejection.BUSY).also {result=it}
        if(grabbed!=null && !fromDrag && command!=ShellDesktopCommand.Cancel)
            return ShellCommandResult.Rejected(ShellPlanRejection.BUSY).also {result=it}
        val focusWindowAction = when (command) {
            is ShellDesktopCommand.Minimize -> scene.windowFocus.minimize(command.id)
            is ShellDesktopCommand.Restore -> scene.windowFocus.restoreMember(command.id)
            else -> null
        }
        if (focusWindowAction != null) {
            return (if (focusWindowAction) ShellCommandResult.Accepted(nextInternal--)
                else ShellCommandResult.Rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE)).also { result = it }
        }
        val windowFocus=when(command) {
            is ShellDesktopCommand.Restore ->command.id
            is ShellDesktopCommand.Select ->command.id
            is ShellDesktopCommand.Join -> command.ids.firstOrNull().takeUnless {
                desktop.state.value.mode == ShellDesktopMode.TILED
            }
            is ShellDesktopCommand.Move ->command.ids.firstOrNull().takeUnless {
                command.overviewMove
            }
            is ShellDesktopCommand.Remove ->null
            is ShellDesktopCommand.CreateTask ->command.ids.firstOrNull()
            is ShellDesktopCommand.MergeTask ->command.ids.firstOrNull()
            is ShellDesktopCommand.Apply ->null
            else ->null
        }
        val requestedFocus = when(command) {
            is ShellDesktopCommand.Remove -> if (command.retainPlacement)
                command.ids.firstOrNull()?.let(ShellTargetId::Window)
                else command.ids.singleOrNull()?.takeIf { scene.windows[it]?.minimized == false }
                    ?.let(ShellTargetId::Window) ?: scene.region.target
            is ShellDesktopCommand.Apply -> previewFocus
            is ShellDesktopCommand.Move -> if (command.overviewMove)
                scene.region.target else windowFocus?.let(ShellTargetId::Window)
            else -> windowFocus?.let(ShellTargetId::Window)
        }
        val frameGestureOwner = if (fromDrag) spanEdit?.id ?: grabbed?.window?.id else null
        val value = if (command is ShellDesktopCommand.SwitchMode && android.os.Trace.isEnabled()) {
            ModelRenderTrace.section("ss.desktop.switch.${desktop.state.value.mode}.${command.mode}") {
                controller.request(command, frameGestureOwner)
            }
        } else controller.request(command, frameGestureOwner)
        result = value; preview = controller.pendingPreview
        if(value is ShellCommandResult.Preview && !fromDrag)
            presentPreview(value.plan, holdDeparting = command is ShellDesktopCommand.Remove && !command.retainPlacement)
        when(value) {
            is ShellCommandResult.Preview ->previewFocus=requestedFocus?:value.plan.topology.selected?.let(ShellTargetId::Window)
            is ShellCommandResult.Accepted -> {
                val id=if(command is ShellDesktopCommand.Navigate) {
                    if(command.action.rotatesTrack(desktop.state.value.mode)) null
                    else if(value.plan?.topology?.mode==ShellDesktopMode.CANOPY &&
                        (command.action==DesktopAction.PREVIOUS_CONTEXT || command.action==DesktopAction.NEXT_CONTEXT))scene.region.target
                    else (value.plan?.topology?.selected ?: if(value.plan==null) desktop.state.value.selected else null)?.let(ShellTargetId::Window)
                } else requestedFocus
                if(id!=null) {pendingFocus=id;pendingFocusTransition=value.id.takeIf {value.plan!=null}}
                previewFocus=null
            }
            ShellCommandResult.Unchanged ->if(command is ShellDesktopCommand.Restore) {pendingFocus=ShellTargetId.Window(command.id);pendingFocusTransition=null}
            is ShellCommandResult.Rejected ->Unit
        }
        if(command==ShellDesktopCommand.Cancel)previewFocus=null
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

    private fun recallPose(fact: ShellWindowFacts): ShellPose? {
        val enabled = scene.windows[fact.id]?.recallInFullSpace
            ?: scene.host.registry.windows.value[fact.id]?.recallInFullSpace
        if (enabled != true || fact.snapOwner != null || scene.windows[fact.id]?.prop?.bound == true) return null
        return scene.recallPose(fact.pose, ModelWindowRecall.FRONT)
    }
    internal fun suppressOpeningFocus(id: WindowId)=openingForDesktop==id
    fun inputFocused(id: WindowId) {if(pendingFocus!=ShellTargetId.Window(id)){pendingFocus=null;pendingFocusTransition=null}}
    /**
     * A new physical press on a member freezes the whole navigation
     * batch so no plane slides under the pressed pointer. Hover and programmatic focus never call it.
     */
    fun pauseNavigationForPress() {
        val capture=scene.interactions.capture ?: return
        navigationPress.begin(capture,provider.desktopPreferences.reducedMotion) {
            val regionTarget=scene.region.target
            val visible=scene.windows.values.filter {
                it.managed && !it.minimized && it.desktopAlpha>.001f
            }.map {it.id}
            val held=ArrayList<ShellTransitionTarget>()
            if(scene.scheduler.moving(regionTarget))
                scene.scheduler.presented(regionTarget)?.let {held+=ShellTransitionTarget(regionTarget,it)}
            for(member in visible) {
                val target=ShellTargetId.Window(member)
                if(!scene.scheduler.moving(target))continue
                scene.scheduler.presented(target)?.let {pose ->
                    val alpha=plan?.windows?.get(member)?.takeIf {it.interactive && it.pose!=null}?.visibility ?: 0f
                    held+=ShellTransitionTarget(target,pose,alpha)
                }
            }
            held
        }
    }
    /** A confirmed member click only changes the editing selection, never the viewport. */
    fun memberConfirmed(id: WindowId) {
        if (closed) return
        scene.windowSnap.confirmClick(id)
        val state = desktop.state.value
        if (id in state.membership && state.selected != id)
            request(ShellDesktopCommand.Select(id))
    }
    /** Bounded gesture lifecycle trace: start/end only, never per-frame deltas. */
    private fun logGesture(stage: String, id: WindowId, kind: String, reason: String = "") {
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "desktop_gesture", windowId = id.raw,
            fields = mapOf("stage" to stage, "kind" to kind, "reason" to reason))
    }
    private fun finishFocus() {
        val destination=pendingFocus?:return
        val transition=pendingFocusTransition
        if(transition!=null && (transition!=transitions.transitionId || transitions.phase==ShellTransitionPhase.FAILED)) {
            pendingFocus=null;pendingFocusTransition=null;return
        }
        val id=when(destination) {
            is ShellTargetId.Window -> destination.id
            is ShellTargetId.Region -> {
                if(transitions.preparing)return
                val state=desktop.state.value
                val candidates=state.activeMembers().filter {isInteractive(it)}
                state.selected?.takeIf {it in candidates} ?: candidates.firstOrNull()
            }
        }
        if(id!=null) {
            val window=scene.windows[id]?:return
            if(!isInteractive(id) || !window.contentInteractive || window.desktopAlpha<=.15f || window.managed && !window.dragHandlePrepared)return
        }
        pendingFocus=null;pendingFocusTransition=null
        if(destination is ShellTargetId.Region)scene.activateRegion(id)else scene.activate(id)
    }

    internal fun retargetLessonReference(value: ShellPose) {
        anchor=value
    }

    /** Same central origin/eye-height as the environment; never resampled from a mode click. */
    private fun centralReference(): ShellPose? {
        if(lessonMode==ShellDesktopMode.CANOPY)return anchor
        val eyeHeight = scene.environmentEyeHeight ?: return null
        return preferences.forMode(desktop.state.value.mode).centralReference(eyeHeight)
    }
    private fun manageable(record: WindowRecord, window: ModelWindow?): Boolean =
        (record.contentSource.independentlyManaged || teaching && scene.onboarding.isDemo(record.windowId)) &&
            record.parentId == PARENT_ID_MAIN && window?.placed != false

    /** Selection needs a restorable identity, not layout facts or accessory bounds. */
    internal fun canSelectEnvironmentWindow(id: WindowId): Boolean {
        val record = scene.host.registry.windows.value[id] ?: return false
        if (record.state == WindowState.CLOSING || record.state == WindowState.CLOSED) return false
        val window = scene.windows[id]
        if (!manageable(record, window) || !scene.canJoinEnvironment(id)) return false
        return window != null || metadata.get(id, ShellMetadata.presentation) != null && scene.host.immersiveWindowSizing(id) != null
    }

    override fun facts(id: WindowId): ShellWindowFacts? = facts(id,null)
    private fun facts(id: WindowId,reference: ShellStageReference?): ShellWindowFacts? {
        val record = scene.host.registry.windows.value[id] ?: return null
        if (record.state == WindowState.CLOSING || record.state == WindowState.CLOSED) return null
        val window = scene.windows[id]
        val memory = metadata.get(id, ShellMetadata.presentation)
        val pose=window?.takeIf {it.placed}?.restingPose()?:memory?.let {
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
        fun include(bounds: ShellFrameRect) {
            if (window == null) return
            val hw=window.geometry.widthM/2;val hh=window.geometry.heightM/2
            left=max(left,(-hw-bounds.left).toDouble());right=max(right,(bounds.right-hw).toDouble())
            top=max(top,(bounds.top-hh).toDouble());bottom=max(bottom,(-hh-bounds.bottom).toDouble())
        }
        if(window!=null)for(entry in scene.panels.entries.values) {
            if(entry.owner!=id || !entry.presented || entry.modal || entry.retiring && entry.alpha<=.15f ||
                scene.componentKind(entry.key,id)==ShellComponentKind.WINDOW_ACTIONS ||
                scene.componentExposure(entry.key,id)==ShellComponentExposure.NONE)continue
            scene.panelBounds(id,entry.key)?.let(::include)
        }
        if (window != null) scene.windowSnap.addBounds(window, ::include)
        return ShellWindowFacts(id,sizing,ppm,pose,options?.minimized ?: false,
            record.contentReady && window?.currentContentPrepared == true,
            manageable = manageable(record, window),
            modal = scene.panels.modal(id), captured = (scene.interactions.capture?.window == id && grabbed?.window?.id != id),
            guestDrag = scene.sink.hasActiveGuestDrag(id),
            resizing = (window?.resizeMotion?.busy == true && window.managedSpanDrafting != true) || spanEdit?.id == id,
            accessoryLeftM=left,accessoryRightM=right,accessoryTopM=top,accessoryBottomM=bottom,
            snapOwner=scene.windowSnap.owner(id), canJoinEnvironment=scene.canJoinEnvironment(id),
            dependentWindow=scene.hasDependentWindow(id), resizePolicy=scene.host.windowResizePolicy(id),
            freeReferenceDistance=window?.freeReferenceDistance ?: memory?.referenceDistance,
            freeDistanceScaleBase=window?.freeDistanceScaleBase ?: memory?.distanceScaleBase)
    }
    private fun allFacts(): Map<WindowId,ShellWindowFacts> {
        val ids=scene.host.registry.windows.value.keys.let {if(teaching)it.filterTo(hashSetOf(),scene.onboarding::isDemo) else it}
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
    /** Hidden targets stop casting immediately; entering families wait for their complete fade. */
    internal fun occlusionCasterReady(id: WindowId): Boolean {
        val planned=plan?.windows?.get(id) ?: return false
        val window=scene.windows[id] ?: return false
        return shellManagedCasterReady(planned,window.desktopAlpha)
    }
    fun presentationBlocked(id: WindowId)=handoff?.affected?.contains(id)==true || id in revealing
    fun isInteractive(id: WindowId): Boolean {
        if (scene.windowExit.running(id)) return false
        val snapOwner = scene.windowSnap.owner(id)
        if (snapOwner != null && !isInteractive(snapOwner)) return false
        if(scene.frozenFrames.blocked(id) || scene.windowFocus.switching(id) || presentationBlocked(id) || transitions.preparing(id))return false
        if (id !in desktop.state.value.membership) return true
        return plan?.windows?.get(id)?.interactive == true
    }
    fun componentContext(window: ModelWindow,control: ModelControl? = null): ShellComponentContext {
        val sample = contexts.getOrPut(window.id) { scene.components.WindowSample() }
        val owner = sample.read { sampleWindow(window,it) }
        if (control == null) return owner
        // Only the captured corner/handle keeps its lease; a collapsed group can hide its title.
        val captured = scene.confirmedControl(window.id) == control
        val visible = owner.visible && (control != ModelControl.DRAG || scene.windowSnap.titleAllowed(window.id))
        return if (captured == owner.captured && visible == owner.visible) owner
            else owner.copy(captured=captured,visible=visible)
    }

    private fun sampleWindow(window: ModelWindow, old: ShellComponentContext?): ShellComponentContext {
        val state = desktop.state.value
        val planned = (presentationPreview ?: plan)?.windows?.get(window.id)
        val role = when {
            window.id !in state.membership -> ShellComponentRole.FREE_WINDOW
            planned?.preview == true && window.id !in outgoing -> ShellComponentRole.RACK_PREVIEW
            else -> ShellComponentRole.MANAGED_MEMBER
        }
        val pixelsReady=window.currentContentPrepared
        val waiting=scene.windowExit.running(window.id) || transitions.preparing(window.id) || presentationBlocked(window.id) || scene.windowFocus.switching(window.id) ||
            scene.windowSnap.owner(window.id)?.let { !isInteractive(it) }==true
        val ready=pixelsReady && !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        val frameReady=window.committedPresentationSize!=null && !window.resizeMotion.busy &&
            !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        // Pixels and hit readiness are independent: a failed body replacement must not erase its handle.
        // The compact title handle is certified by its own committed frame and outer geometry, not by
        // the body pixels that may still be preparing a resize.
        val handleReady=frameReady && window.dragHandlePrepared
        // Host rasters must be able to prepare a real frame while their drawable root is hidden.
        val visible = window.presentationAvailable
        val selected = state.selected == window.id
        val modal = scene.panels.modal(window.id)
        val blocked=scene.hasDependentWindow(window.id)
        val capture = scene.interactions.capture?.window == window.id
        if (old != null && old.role==role && old.ready==ready && old.frameReady==frameReady && old.handleReady==handleReady && old.visible==visible && old.selected==selected &&
            old.modal==modal && old.captured==capture && old.managementBlocked==blocked)return old
        return ShellComponentContext(role,ready,visible,selected,modal,capture,blocked,handleReady,frameReady)
    }
    fun beforeFrame(time: Long) {
        if (closed) return
        val retired=occupyingPanels.iterator()
        while(retired.hasNext()) {
            val (key,owner)=retired.next()
            val entry=scene.panels.entries[key]
            if(owner !in desktop.state.value.membership || entry==null || !entry.presented || entry.retiring && entry.alpha<=.15f ||
                scene.componentExposure(key,owner)==ShellComponentExposure.NONE) {
                retired.remove();geometryChanged(owner)
            }
        }
        for(entry in scene.panels.entries.values) {
            val owner=entry.owner?:continue
            if(owner !in desktop.state.value.membership || !entry.presented || entry.modal || entry.retiring && entry.alpha<=.15f ||
                scene.componentKind(entry.key,owner)==ShellComponentKind.WINDOW_ACTIONS ||
                scene.componentExposure(entry.key,owner)==ShellComponentExposure.NONE || entry.envelope.rect==null)continue
            if(occupyingPanels.put(entry.key,owner)!=owner)geometryChanged(owner)
        }
        scene.scheduler.configureMotion(provider.desktopPreferences.reducedMotion)
        if (anchor == null) anchor = centralReference()
        if (!restorePlanned && anchor != null) {
            restorePlanned = true
            if (desktop.state.value.mode != ShellDesktopMode.FREEFORM) replan()
        }
        if (preferences != appliedPreferences && !transitions.preparing && preview == null && anchor!=null) {
            val preferences=this.preferences
            val current=checkNotNull(anchor)
            val reference=preferences.forMode(desktop.state.value.mode).centralReference(current.position.y)
            val layoutChanged = preferences.copy(snapFreeWindows = appliedPreferences.snapFreeWindows) != appliedPreferences
            appliedPreferences=preferences
            if(layoutChanged && desktop.state.value.mode!=ShellDesktopMode.FREEFORM) {
                val outcome=request(ShellDesktopCommand.Configure(reference))
                if(immediatePreferenceApply && outcome is ShellCommandResult.Preview) applyPreview()
            }
            immediatePreferenceApply=false
        }
        preview?.second?.let {if(it.sourceRevision!=desktop.state.value.revision || it.metadataRevision!=metadata.revision)cancelPreview()}
        fun modalBlocked(candidate: ShellDesktopPlan?): WindowId? {
            return candidate?.affected?.firstOrNull {id ->
                id in scene.windows && candidate.blocksModal(id,scene.panels.modal(id),scene.hasDependentWindow(id))
            }
        }
        if(modalBlocked(preview?.second)!=null)cancelPreview()
        modalBlocked(transitions.pendingPlan)?.let {transitions.interrupt(it,ShellPlanRejection.MODAL_ACTIVE)}
        processManagedDrag()
        processNavigation()
        transitions.tick(time)
        updateSpanPreview()
        if(geometryDirty && !moving && !transitions.preparing && preview==null && grabbed==null && scene.interactions.capture==null &&
            scene.windows.values.none {window ->(!teaching || scene.onboarding.isDemo(window.id)) && window.managed && (window.resizeMotion.busy || scene.panels.modal(window.id) ||
                scene.hasDependentWindow(window.id) || scene.sink.hasActiveGuestDrag(window.id))}) {
            geometryDirty=false
            if(desktop.state.value.mode!=ShellDesktopMode.FREEFORM)replan()
        }
        finishFocus()
        if (scene.interactions.capture == null && grabbed == null && spanEdit == null && !scene.modelDragActive)
            navigationPress.reset()
    }

    private fun processNavigation() {
        val pending = pendingNavigation.firstOrNull() ?: return
        val mode = desktop.state.value.mode
        if (mode == ShellDesktopMode.TILED && transitions.preparing) return
        val turning = pending.action.rotatesTrack(mode)
        if (turning) {
            val capture = scene.interactions.capture
            if (capture != null && capture.owner != ShellInputOwner.CONTENT_SCROLL) return
            if (grabbed != null || spanEdit != null || scene.modelDragActive) return
            if (pending.waitingFor?.let { facts(it)?.busyForTransition } == true) return
        }
        val outcome = request(ShellDesktopCommand.Navigate(pending.action))
        // BUSY at submission has not started a transaction. Wait for its owner, never replay a failed plan.
        if (turning && outcome is ShellCommandResult.Rejected && outcome.reason == ShellPlanRejection.BUSY) {
            pending.waitingFor = outcome.windows.firstOrNull()
            return
        }
        pendingNavigation.removeFirst()
        pending.gesture?.let { direction ->
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_navigation",
                result = when (outcome) {
                    is ShellCommandResult.Accepted -> "accepted"
                    is ShellCommandResult.Rejected -> "rejected"
                    is ShellCommandResult.Preview -> "preview"
                    ShellCommandResult.Unchanged -> "unchanged"
                }, fields = buildMap {
                    put("direction", direction.name)
                    put("mode", desktop.state.value.mode.name)
                    put("action", pending.action.name)
                    (outcome as? ShellCommandResult.Rejected)?.let { put("reason", it.reason.name) }
                })
        }
    }

    fun afterFrame(time: Long) {
        updateFreeWindowSnap()
        if(!teaching)scene.frozenFrames.tick()
        hiddenReveal?.let {targets ->
            if(targets.none {scene.scheduler.moving(it.id)}) {
                hiddenReveal=null;revealing.clear()
                scene.scheduler.submit(ShellTransitionBatch(targets,provider.desktopPreferences.reducedMotion))
            }
        }
        // Keep endpoint teardown out of the sliding/captured frame path. Spend one cleanup slot
        // on either a real hide or a park, never retire a whole outgoing row in one display frame.
        val cleanupIdle = !moving && !transitions.preparing && grabbed==null && spanEdit==null &&
            scene.interactions.capture==null
        var cleanupBudget = if(cleanupIdle)1 else 0
        if(cleanupBudget>0) {
            val id=outgoing.firstOrNull {id ->
                scene.windows[id]?.let {it.desktopAlpha<=.001f && !scene.scheduler.moving(it.poseTarget)}!=false
            }
            if(id!=null) {
                outgoing.remove(id)
                scene.windows[id]?.let { window ->
                    window.minimize(true)
                    // Only reset the pose after the root is hidden. A cold retirement must
                    // remember the real window placement, never the backward animation angle.
                    window.minimizeRestPose?.let { if(window.presentImmediate(it))window.minimizeRestPose=null }
                }
                cleanupBudget--
            }
        }
        for((id,window) in scene.windows) {
            if(window.persistent || teaching && !scene.onboarding.isDemo(id))continue
            if(id !in outgoing && !window.minimized && !scene.scheduler.moving(window.poseTarget))
                window.minimizeRestPose=null
        }
        if(!teaching) {
            scene.windowSnap.tick()
            scene.windowFocus.tick()
        }
        scene.components.tick()
        dragFeedback?.let { feedback ->
            // An applied drag keeps its landing ghosts until the transaction is idle again: the real
            // content is on screen by then, so the grey stand-ins can retire without a timeout.
            if (feedback.applied &&
                (transitions.phase == ShellTransitionPhase.IDLE || transitions.phase == ShellTransitionPhase.FAILED))
                dragFeedback = null
        }
        // The bounded classroom preloads its other desktops; keep these few endpoints warm until lesson exit.
        residency.tick(parkBudget=if(teaching && lessonMode==ShellDesktopMode.CANOPY)0 else cleanupBudget)
    }
    private fun replan(zoomedId: WindowId? = null): Boolean {
        val state = desktop.state.value
        val reference = anchor ?: return false
        val actual = allFacts()
        // Continuous native resize commits its real pixels first. Only that member's footprint
        // follows the changed content; unchanged slots and every neighbour retain their geometry.
        val target = if (state.mode == ShellDesktopMode.CANOPY) state.withTopology(canopy = state.canopy.map {member ->
            val fact = actual[member.id]
            val before = plan?.windows?.get(member.id)?.size
            if (fact == null || before == null ||
                member.id != zoomedId && before.width == fact.sizing.width && before.height == fact.sizing.height) member
            else member.copy(width = ShellCanopyLayout.span(fact.widthM),height = ShellCanopyLayout.span(fact.heightM))
        }) else if (zoomedId != null && state.mode == ShellDesktopMode.TILED) {
            val fact = actual[zoomedId] ?: return false
            val width = ceil(fact.widthM / ShellDesktopDefaults.CELL_M).toInt()
            val height = ceil(fact.heightM / ShellDesktopDefaults.CELL_M).toInt()
            state.withTopology(rows = state.rows.map { row -> row.copy(columns = row.columns.map { column ->
                if (column.slot.id != zoomedId) column else column.copy(slot = column.slot.copy(
                    widthCells = width, heightCells = height))
            }) })
        } else state
        val input = ShellLayoutInput(state,target,metadata.revision,actual,reference,preferences.forMode(state.mode),
            allowResize = zoomedId == null && state.mode != ShellDesktopMode.CANOPY,
            geometrySource = plan, reuseGeometry = false)
        val result = when (state.mode) {
            ShellDesktopMode.TILED -> ShellTilingLayout().plan(input)
            ShellDesktopMode.FOCUS -> ShellFocusLayout().plan(input)
            ShellDesktopMode.CANOPY -> ShellCanopyLayout().plan(input)
            ShellDesktopMode.FREEFORM -> return false
        }
        if(result is ShellPlanResult.Success) {
            val accepted=transitions.submit(nextInternal--,result.plan.copy(affected=affectedPlanWindows(transitions.applied,result.plan.windows)))
            this.result=accepted
            if(accepted is ShellCommandResult.Accepted && pendingFocus!=null)pendingFocusTransition=accepted.id
            return accepted is ShellCommandResult.Accepted || accepted is ShellCommandResult.Unchanged
        } else if(result is ShellPlanResult.Rejected)this.result=ShellCommandResult.Rejected(result.reason,result.windows)
        return false
    }
    override fun usesHostLayout(id: WindowId) =
        scene.host.registry.windows.value[id]?.contentSource != WindowContentSource.LINUX
    override fun ensurePresentation(id: WindowId): Boolean {
        var window=scene.windows[id]
        if(window==null) {
            preparedHidden+=id
            openingForDesktop=id
            val restored=try {scene.host.recreateImmersiveEndpoint(id)} finally {openingForDesktop=null}
            if(!restored) {preparedHidden.remove(id);return false}
            window=scene.windows[id]?:return false
            preparedHidden+=id
        }
        if(window.minimized || id in preparedHidden) {
            preparedHidden+=id
            window.prepareDesktopReveal()
            val pose=window.shellPose()
            val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
            scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,0f)
            lease.close()
            window.minimize(false)
        } else transitions.pendingPlan?.let { stageTiledEntrant(window, it) }
        return true
    }

    private fun stageTiledEntrant(window: ModelWindow, target: ShellDesktopPlan) {
        val id = window.id
        if (window.minimized || id in preparedHidden || target.windows[id]?.interactive != true ||
            target.topology.membership[id] !is ShellMembership.Tiled ||
            desktop.state.value.membership[id] is ShellMembership.Tiled || !faded.add(id)) return
        // The producer can resize while hidden. Its next visible pose comes from the planned track.
        window.prepareDesktopReveal()
        scene.scheduler.setAlpha(window.poseTarget, 0f)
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
        // Content, revision, capture and bounds checks already ran in the coordinator. A tiled
        // row switch fades while sliding; it must not wait for an exit fade before publishing.
        if(shellTiledRowSwitch(this.plan,plan) || shellCanopyOrbit(this.plan,plan)!=null)return true
        if (plan.topology.mode == ShellDesktopMode.TILED) {
            for (id in plan.affected) scene.windows[id]?.let { stageTiledEntrant(it, plan) }
        }
        if(provider.desktopPreferences.reducedMotion)return true
        val current=desktop.state.value
        val prior=this.plan
        val changed=plan.topology.mode!=current.mode || plan.topology.membership!==current.membership ||
            plan.topology.activeRow!=current.activeRow || plan.topology.activeTask!=current.activeTask ||
            prior?.preferences?.let {it.distanceM!=plan.preferences.distanceM}==true
        if(!changed && hiddenReveal==null && handoff==null && preparedHidden.isEmpty())return true
        // Only members that really leave the visible set are faded. A member that stays visible with
        // the same role hands over in place, so an ordinary join never blanks the whole desktop.
        val leaving = plan.affected.filterTo(LinkedHashSet()) { id ->
            val target = plan.windows[id]
            target == null || !target.interactive || target.pose == null
        }
        if(handoff!==plan) {
            handoff=plan
            faded.addAll(leaving)
            for(id in leaving)scene.windows[id]?.let {window ->
                scene.windowSnap.retired(id);window.interruptMotion()
                check(scene.scheduler.fade(window.poseTarget,0f))
            }
        }
        return if(leaving.all {id ->scene.windows[id]?.desktopAlpha?.let {it<=.001f}!=false})true else null
    }
    override fun publish(plan: ShellDesktopPlan) {
        scene.windowSnap.environmentJoined(plan.topology.membership.keys)
        scene.windowFocus.environmentJoined(plan.topology.membership.keys)
        if(!teaching)scene.frozenFrames.publish(plan)
        val previous = this.plan
        if (previous?.topology?.mode == ShellDesktopMode.TILED && plan.topology.mode != ShellDesktopMode.TILED)
            pendingNavigation.clear()
        this.plan = plan; anchor = plan.reference
        val stagedIds=faded.toSet()
        faded.clear()
        handoff=null
        val reduced=provider.desktopPreferences.reducedMotion
        val targets = ArrayList<ShellTransitionTarget>()
        val reveal = ArrayList<ShellTransitionTarget>()
        val canopyOrbit = if (reduced) null else shellCanopyOrbit(previous,plan)
        val canopyTargets = ArrayList<ShellCanopyOrbitTarget>()
        val canopyPage = if (canopyOrbit != null)
            scene.scheduler.canopyPagePosition(canopyOrbit,checkNotNull(previous).topology.activeCanopy) else 0f
        if (canopyOrbit != null) scene.desktopPresentation.hideCanopyGridForSwitch()
        else if (!teaching && (plan.topology.mode != ShellDesktopMode.CANOPY || reduced)) scene.scheduler.finishCanopyOrbit()
        // Ordinary layout navigation has its own motion. Only a committed change to the
        // user-minimized option selects the backward hinge, not a hidden background row.
        val minimizeChanges = plan.metadata.filterIsInstance<WindowMetadataMutation.Put<*>>()
            .filter { it.key == ShellMetadata.windowOptions }
            .associate { it.id to (it.value as ShellWindowOptions).minimized }
        val targetBand = trackState(plan)
        val bandChanged = !reduced && previous != null && targetBand != null &&
            previous.reference == plan.reference && previous.preferences.trackSize == plan.preferences.trackSize &&
            previous.topology.mode == ShellDesktopMode.TILED &&
            previous.tiledGeometry?.tracks != plan.tiledGeometry?.tracks
        val bandStart = if (bandChanged) shellTrackStartState(previous!!,plan,scene.scheduler.trackProfiles()) else null
        val trackMembers = if (bandStart != null) trackMembers(plan, stagedIds, bandStart).filter { it.id !in minimizeChanges } else emptyList()
        val animateBand = bandChanged && bandStart != null && bandStart != targetBand && trackMembers.isNotEmpty()
        val bandMembers = if (animateBand) trackMembers.associateBy { it.id } else emptyMap()
        val startBands = bandStart?.tracks(List(plan.topology.rows.size) { ShellTrackLayout.HEIGHT_M }).orEmpty()
        val continuingPreview=dragFeedback?.let {it.applied && it.previewId==transitions.transitionId}==true
        val focusChange = if (reduced || animateBand) null else shellRowFocusChange(previous, plan,continuingPreview)
        val rowMotion = focusChange?.let { change ->
            val from = scene.scheduler.rowFocus(change.row) ?: change.from
            if (from == change.to) null else {
                val targets = plan.affected.mapNotNull { id ->
                    val target = plan.windows[id] ?: return@mapNotNull null
                    if (!target.interactive || target.pose == null || id in stagedIds || id in minimizeChanges ||
                        scene.frozenFrames.blocked(id)) return@mapNotNull null
                    val owner = plan.topology.membership[id] as? ShellMembership.Tiled
                        ?: return@mapNotNull null
                    if (owner.workspace != change.row) return@mapNotNull null
                    val geometry = plan.tiledGeometry!!.rows.getValue(owner.workspace)
                    val index = geometry.positions.getValue(id)
                    ShellRowTarget(ShellTargetId.Window(id), geometry.arcs[index], geometry.rects[index].y,
                        plan.tiledGeometry.tracks.getValue(owner.workspace),
                        geometry.bodyOffsets.getOrNull(index) ?: Vector3.ZERO, target.visibility)
                }
                if (targets.isEmpty()) null else from to targets
            }
        }
        val rowIds = rowMotion?.second.orEmpty()
            .mapTo(HashSet()) { (it.id as ShellTargetId.Window).id }
        // A new transaction owns every row it actually touches. Cancel only those rigid tracks;
        // unaffected rows keep playing, and the row targets below reacquire their own leases.
        if(!teaching || lessonMode==ShellDesktopMode.TILED) {
            if (previous != null && previous.topology.mode != plan.topology.mode) scene.scheduler.cancelRowMotion()
            else scene.scheduler.cancelRowMotion(plan.affected.mapNotNullTo(HashSet()) {
                (plan.topology.membership[it] as? ShellMembership.Tiled)?.workspace
            })
            scene.scheduler.cancelTrackMotion()
        }
        for (id in plan.affected) {
            val target=plan.windows[id]?:continue
            val window = scene.windows[id] ?: continue
            // A third page already leaving keeps its motion when another switch is committed.
            if(canopyOrbit!=null && id in outgoing && !target.interactive &&
                previous?.windows?.get(id)?.interactive!=true) continue
            if (id in plan.topology.membership) window.prop.relinquish()
            scene.windowSnap.retired(id)
            window.interruptMotion()
            // A slot-only change can commit without requesting a replacement content frame.
            if (id == plan.frameGestureOwner && window.managedSpanDrafting &&
                window.committedPresentationSize == target.size) {
                window.endManagedSpanPreview()
                window.clearManagedSpan()
            }
            val member=bandMembers[id]
            if(member!=null) {
                if(target.interactive && target.pose!=null) {
                    outgoing.remove(id)
                    if(member.startVisibility==0f)window.prepareDesktopReveal()
                }
                else {
                    outgoing+=id
                    scene.releaseInput(window)
                    if(scene.focused==id)scene.activate(null)
                }
                val initial=member.presentedPose(ShellCurvedViewport(plan.preferences),plan.reference,
                    startBands[member.rowIndex],0f)
                val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
                scene.scheduler.presentDirect(lease,initial.position,initial.rotation,initial.scale,member.startVisibility)
                lease.close()
                // Seed both the start pose and opacity before reopening the root. The next tick
                // advances movement and alpha together, including members leaving the viewport.
                window.minimize(false)
                if(target.interactive)window.applyDesktopFade(target.edgeFade)
                continue
            }
            if(id in rowIds) {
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
                if (minimizeChanges[id] == true && scene.windowSnap.contains(id)) {
                    outgoing.remove(id)
                    scene.windowExit.start(window, minimizing = true) {
                        window.minimize(true)
                        scene.scheduler.setAlpha(window.poseTarget, 0f)
                    }
                    continue
                }
                val oldOwner = previous?.topology?.membership?.get(id) as? ShellMembership.Canopy
                val oldTarget = previous?.windows?.get(id)
                if (canopyOrbit != null && oldOwner != null && oldTarget?.interactive == true &&
                    oldTarget.pose != null && !window.minimized) {
                    outgoing += id
                    // Preserve the real page-local resting pose for subsequent cold retirement.
                    window.minimizeRestPose = oldTarget.pose
                    canopyTargets += ShellCanopyOrbitTarget(window.poseTarget,oldOwner.workspace,oldTarget.pose,oldTarget.visibility)
                    continue
                }
                if(!window.minimized && window.desktopAlpha>0f && !reduced) {
                    outgoing+=id
                    val actual=window.shellPose()
                    val pose = if (minimizeChanges[id]==true ||
                        window.minimizeRestPose!=null && metadata.get(id,ShellMetadata.windowOptions)?.minimized==true) {
                        val rest=window.restingPose()
                        window.minimizeRestPose=rest
                        rest.minimizedBackward(window.geometry.heightM)
                    } else {
                        val offset=plan.reference.rotation.rotateVector(Vector3(-.16f,-.04f,-.05f))
                        actual.copy(position=actual.position+offset)
                    }
                    targets+=ShellTransitionTarget(window.poseTarget,pose,0f)
                } else if(!window.minimized) {
                    scene.scheduler.setAlpha(window.poseTarget,0f)
                    outgoing+=id
                }
            } else {
                outgoing.remove(id)
                val hidden = window.minimized || id in preparedHidden || id in stagedIds
                val recalled = id == plan.recalledWindow
                val restoringMinimized = minimizeChanges[id]==false
                val reversingMinimize = restoringMinimized && !hidden && window.minimizeRestPose!=null
                if((restoringMinimized && !reduced) || window.minimizeRestPose!=null)
                    window.minimizeRestPose=target.pose
                val owner = plan.topology.membership[id] as? ShellMembership.Canopy
                val orbitMember = if (canopyOrbit != null && owner != null)
                    ShellCanopyOrbitTarget(window.poseTarget,owner.workspace,target.pose,target.visibility) else null
                if(hidden || recalled && !reversingMinimize && orbitMember == null) {
                    val pose=if (canopyOrbit != null && orbitMember != null)
                        canopyOrbit.pose(target.pose,canopyPage-orbitMember.workspace.ordinal)
                    else if(hidden && restoringMinimized && !reduced)
                        target.pose.minimizedBackward(window.geometry.heightM) else target.pose
                    val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
                    scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,if(hidden)0f else null)
                    lease.close()
                }
                window.minimize(false)
                window.applyDesktopFade(target.edgeFade)
                if (orbitMember != null) {
                    canopyTargets += orbitMember
                    continue
                }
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
        if (canopyOrbit != null) scene.scheduler.submitCanopyOrbit(canopyOrbit,
            checkNotNull(previous).topology.activeCanopy,plan.topology.activeCanopy,canopyTargets)
        if (focusChange != null && rowMotion != null) {
            scene.scheduler.submitRow(focusChange.row, ShellCurvedViewport(plan.preferences),
                rowMotion.first, focusChange.to, plan.reference, rowMotion.second, reduced)
        }
        if (animateBand) {
            scene.scheduler.submitTracks(ShellCurvedViewport(plan.preferences), plan.reference,
                List(plan.topology.rows.size) { ShellTrackLayout.HEIGHT_M },
                bandStart!!, targetBand!!, trackMembers, reduced, plan.topology.rows.map { it.id })
        }
        residency.target(plan)
        for(id in preparedHidden)if(plan.windows[id]?.interactive!=true)outgoing+=id
        preparedHidden.clear()
        preview = null
        previewMoved = emptySet()
        dragFeedback = dragFeedback?.takeIf { it.applied }
    }
    private fun trackState(plan: ShellDesktopPlan): ShellTrackState? {
        val bands = plan.tiledGeometry?.tracks ?: return null
        val ordered = plan.topology.rows.map { bands[it.id] ?: return null }
        return ShellTrackState.from(ordered)
    }

    private fun trackMembers(plan: ShellDesktopPlan, staged: Set<WindowId>,
        start: ShellTrackState): List<ShellTrackMember> {
        val geometry = plan.tiledGeometry ?: return emptyList()
        val result = ArrayList<ShellTrackMember>()
        val startBands = start.tracks(List(plan.topology.rows.size) { ShellTrackLayout.HEIGHT_M })
        val viewport = ShellCurvedViewport(plan.preferences)
        for ((rowIndex, row) in plan.topology.rows.withIndex()) {
            val band = geometry.tracks[row.id] ?: continue
            if (!band.comfortable) continue
            val rowGeometry = geometry.rows[row.id] ?: continue
            for (position in rowGeometry.ids.indices) {
                val id = rowGeometry.ids[position]
                val target = plan.windows[id] ?: continue
                val window=scene.windows[id]?:continue
                val visible=target.interactive && target.pose!=null
                val startAlpha=if(window.minimized || id in preparedHidden)0f else window.desktopAlpha
                if ((!visible && startAlpha<=.001f) || id in staged || scene.frozenFrames.blocked(id)) continue
                val offset = rowGeometry.bodyOffsets.getOrNull(position) ?: Vector3.ZERO
                val actual = scene.scheduler.presented(ShellTargetId.Window(id)) ?: window.shellPose()
                val envelope = plan.reference.relative(actual).compose(ShellPose(offset))
                val coordinates = if (startAlpha > .001f)
                    viewport.coordinates(envelope.position, 0.0, startBands[rowIndex])
                else (rowGeometry.arcs[position] - row.focusU) to rowGeometry.rects[position].y
                result += ShellTrackMember(id, rowIndex, rowGeometry.rects[position],
                    rowGeometry.arcs[position], row.focusU, offset.x, offset.y, if(visible)target.visibility else 0f,
                    coordinates.first, coordinates.second,startAlpha)
            }
        }
        return result
    }

    private fun restoreTargets(skip: WindowId? = null, only: Set<WindowId>? = null) {
        val current = plan ?: return
        val targets=ArrayList<ShellTransitionTarget>()
        for((id,window) in scene.windows) {
            if (id == skip || only != null && id !in only) continue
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
            if(!window.presentationAvailable)continue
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
        val faded = this.faded.toMutableSet().apply {
            handoff?.let { addAll(it.affected) }
            hiddenReveal?.forEach { (it.id as? ShellTargetId.Window)?.let { window -> add(window.id) } }
        }
        this.faded.clear()
        handoff=null;hiddenReveal=null;revealing.clear()
        result = ShellCommandResult.Rejected(reason,resized.toList())
        val previewNeighbours = previewMoved
        previewMoved = emptySet()
        if (previewNeighbours.isNotEmpty()) restoreTargets(only = previewNeighbours)
        // A failed or partial transaction must leave every affected live window at its real
        // committed boundary before the old plan is re-published or re-solved.
        val affectedLive=source.affected.filter {scene.windows[it]!=null}
        for(id in affectedLive)scene.windows[id]?.adoptCommittedGeometry()
        if(resized.isEmpty()) {
            val prepared=preparedHidden.toList()
            if(faded.isEmpty()) plan?.let {publish(it)} else restoreFadedSources(faded)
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
        val preferences=plan?.preferences?:appliedPreferences.forMode(original.mode)
        fun solve(target: ShellDesktopSnapshot): ShellPlanResult? {
            val input=ShellLayoutInput(original,target,metadata.revision,actual,reference,preferences,allowResize=false,geometrySource=plan)
            return when(target.mode) {
                ShellDesktopMode.TILED ->ShellTilingLayout().plan(input)
                ShellDesktopMode.FOCUS ->ShellFocusLayout().plan(input)
                ShellDesktopMode.CANOPY ->ShellCanopyLayout().plan(input)
                ShellDesktopMode.FREEFORM ->null
            }
        }
        var state=original
        var solved=solve(state)
        if (solved is ShellPlanResult.Rejected && state.mode == ShellDesktopMode.FOCUS) {
            val tasks = state.tasks.flatMap { task ->
                val changed = task.members.filter { it.id in resized }
                if (changed.isEmpty() || task.members.size == 1) listOf(task) else {
                    val kept = task.members.filterNot { it.id in resized }
                    listOfNotNull(task.copy(members = kept).takeIf { kept.isNotEmpty() }) +
                        changed.map { ShellTask(desktop.taskId(), listOf(it.copy(xM = 0.0, yM = 0.0))) }
                }
            }
            val activeTask = tasks.firstOrNull { task -> task.members.any { it.id == original.selected } }
                ?: tasks.firstOrNull()
            state = state.withTopology(tasks = tasks).copy(activeTask = activeTask?.id)
            solved = solve(state)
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
        val fadedIds=faded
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
                window?.presentationAvailable == true && id !in outgoing &&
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
            (valid?.limited.orEmpty()+freed.associateWith {reason}), tiledGeometry = valid?.tiledGeometry)
        if(!desktop.canCommit(repaired.sourceRevision,repaired.topology) || !metadata.commit(repaired.metadataRevision,repaired.metadata))return
        check(desktop.commit(repaired.sourceRevision,repaired.topology))
        transitions.adopt(repaired)
        publish(repaired)
        for(id in prepared) {scene.windows[id]?.minimize(true);residency.park(id)}
        preparedHidden.clear()
    }
    fun opened(window: ModelWindow) { if(!window.persistent)residency.opened(window.id) }
    fun geometryChanged(id: WindowId) {
        scene.windowFocus.geometryChanged(id)
        if ((scene.windowSnap.owner(id) ?: id) in desktop.state.value.membership) geometryDirty=true
    }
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
        contexts.remove(id);residency.closed(id);outgoing.remove(id);preparedHidden.remove(id)
        desktop.remove(id)
        if(grabbed?.window?.id==id)cancelManipulation()
        if(dragFeedback?.let {id in it.ghosts}==true) {
            dragFeedback=null;previewMoved=emptySet()
        }
        if(desktop.state.value.mode==ShellDesktopMode.FREEFORM) {
            plan=null;transitions.adopt(null);controller.request(ShellDesktopCommand.Cancel);preview=null
        } else geometryDirty=true
    }
    fun retired(id: WindowId) { if(spanEdit?.id==id)endSpanEdit(true);contexts.remove(id)
        if (grabbed?.window?.id == id) clearFreeWindowSnap()
        if(dragFeedback?.let {id in it.ghosts}==true) {
            dragFeedback=null;previewMoved=emptySet()
        }
    }
    fun minimized(id: WindowId) { request(ShellDesktopCommand.Minimize(id)) }
    fun restored(id: WindowId) { if(id in desktop.state.value.membership)request(ShellDesktopCommand.Restore(id, recall = false)) }
    fun adoptPose(id: WindowId) { scene.windows[id]?.let {it.adoptDistanceBaseline();it.rememberPresentation()} }
    fun beginManipulation(hit: ModelHit): Boolean {
        if(transitions.preparing || scene.hasDependentWindow(hit.window.id))return false
        val tiled = hit.window.managed && desktop.state.value.mode == ShellDesktopMode.TILED
        val current = plan
        if (tiled && current == null) return false
        if (hit.control.isMove) {
            scene.windowSnap.beginMove(hit.window)
            scene.windowFocus.beginMove(hit.window)
        }
        grabbed=hit;candidate=null;dragOrigin=null;dragStartPoint=hit.window.shellPose().position;dragPoint=dragStartPoint
        dragTrack=null;dragTracks=emptyMap()
        focusCandidate=false;dragQueued=false
        if (tiled) {
            // A real edit takes over the paused poses. A plain frame click resumes the row.
            scene.scheduler.cancelRowMotion()
            val source=checkNotNull(current)
            val owner=desktop.state.value.membership[hit.window.id] as? ShellMembership.Tiled
            val local=source.reference.relative(hit.window.shellPose()).position
            dragTracks=source.tiledGeometry?.tracks.orEmpty()
            dragTrack=ShellCurvedViewport(source.preferences).closestTrack(local,dragTracks,
                owner?.workspace)
        }
        hit.window.interruptMotion()
        if(hit.window.managed) {
            logGesture("begin", hit.window.id, if (hit.control.isResize) "resize" else "move")
            editLease=scene.scheduler.acquire(hit.window.poseTarget,ShellPoseDriver.DIRECT)
            if (tiled && hit.control.isMove) {
                val source = current!!
                val id = hit.window.id
                val window = source.windows.getValue(id).copy(pose = hit.window.shellPose())
                dragOrigin = source.copy(windows = ShellProjectedWindows(source.windows, mapOf(id to window)),
                    affected = setOf(id))
            }
        }
        return true
    }
    internal val managedTitleDragActive get() =
        desktop.state.value.mode in setOf(ShellDesktopMode.TILED,ShellDesktopMode.CANOPY) &&
        grabbed?.let { it.window.managed && it.control.isMove } == true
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
        // Raw input is the gesture's source of truth. Feeding the projected body back into this
        // accumulator discards the normal component on every packet, especially on pitched rows.
        val point=(dragPoint?:return)+delta
        dragPoint=point
        dragQueued=true
        if(desktop.state.value.mode==ShellDesktopMode.TILED) {
            val reference=plan?.reference?:return
            val current=plan?:return
            val viewport=ShellCurvedViewport(current.preferences)
            val local=reference.relative(ShellPose(point)).position
            val receiving=viewport.closestTrack(local,dragTracks,dragTrack?.workspace)?:return
            dragTrack=receiving
            val surface=viewport.trackPoint(receiving.relativeU,receiving.localY,0.0,receiving.track)
            val pose=reference.compose(surface)
            editLease?.let {scene.scheduler.presentDirect(it,pose.position,pose.rotation,pose.scale)}
        }
    }

    private fun sampleCanopyDrag(current: ShellDesktopPlan, displayed: ShellDesktopPlan): ShellCanopyDragSample {
        val surface = current.preferences.canopySurface
        val measured = LinkedHashMap<WindowId, ShellCanopyMember>()
        for (member in displayed.topology.activeCanopyMembers) {
            val window = scene.windows[member.id]?.takeIf { it.placed && !it.minimized } ?: continue
            val goal = displayed.windows[member.id]?.pose ?: continue
            val centre = (member.x + member.width / 2) * surface.step to (member.y + member.height / 2) * surface.step
            val goalCoordinates = surface.coordinates(current.reference.relative(goal).position, centre)
            val actual = surface.coordinates(current.reference.relative(window.shellPose()).position, goalCoordinates)
            // Remove the goal's centring bias; retain only the presented displacement.
            measured[member.id] = member.copy(x = member.x + (actual.first - goalCoordinates.first) / surface.step,
                y = member.y + (actual.second - goalCoordinates.second) / surface.step)
        }
        return ShellCanopyDragSample(displayed.topology.activeCanopyMembers.associateBy { it.id }, measured)
    }

    private fun processManagedDrag() {
        if(!dragQueued)return
        dragQueued=false
        val hit=grabbed?:return
        val rawPose = hit.window.shellPose().copy(position = dragPoint ?: return)
        if (updateSmallContainerPreview(hit.window, rawPose)) {
            if (preview != null) cancelPreview(skip = hit.window.id)
            focusCandidate = false
            return
        }
        val state=desktop.state.value
        if(state.mode==ShellDesktopMode.CANOPY) {
            val current=plan?:return
            val point=current.reference.relative(ShellPose(dragPoint?:return)).position
            val slot=state.canopy.first {it.id==hit.window.id}
            val near=(if(focusCandidate)focusX+slot.width/2.0 else slot.x+slot.width/2.0)*ShellDesktopDefaults.SNAP_STEP_M to
                (if(focusCandidate)focusY+slot.height/2.0 else slot.y+slot.height/2.0)*ShellDesktopDefaults.SNAP_STEP_M
            val surface=current.preferences.canopySurface
            // Resolve displacement from the committed region centre; the displayed body must
            // never become the next packet's accumulated input.
            val origin=current.reference.relative(ShellPose(dragStartPoint)).position
            val originCoordinates=surface.coordinates(origin,(slot.x+slot.width/2)*surface.step to
                (slot.y+slot.height/2)*surface.step)
            val coordinates=surface.coordinates(point,near)
            var x=round(slot.x+(coordinates.first-originCoordinates.first)/surface.step)
                .coerceIn(ShellCanopyBounds.LEFT.toDouble(),ShellCanopyBounds.RIGHT-slot.width)
            var y=round(slot.y+(coordinates.second-originCoordinates.second)/surface.step)
                .coerceIn(ShellCanopyBounds.BOTTOM.toDouble(),ShellCanopyBounds.TOP-slot.height)
            if(teaching)scene.onboarding.canopyMoveTarget(hit.window.id,x,y)?.let {x=it.x;y=it.y}
            if(focusCandidate && focusX==x && focusY==y)return
            focusCandidate=true;focusX=x;focusY=y
            val value=execute(ShellDesktopCommand.EditCanopyMember(hit.window.id,x,y,
                drag=sampleCanopyDrag(current, preview?.second ?: current)),true)
            if(value is ShellCommandResult.Preview) {
                dragFeedback = DragFeedback(value.id, emptySet())
                presentDragPreview(hit.window.id, value.plan)
            } else if(value is ShellCommandResult.Rejected && value.reason==ShellPlanRejection.NO_FEASIBLE_LAYOUT) {
                // Keep the legal preview and pose lease; normal release commits this preview.
                Unit
            } else {
                cancelPreview()
                current.windows[hit.window.id]?.pose?.let {pose ->editLease?.let {
                    scene.scheduler.animateOwned(it,pose,provider.desktopPreferences.reducedMotion)
                }}
            }
            return
        }
        if(state.mode==ShellDesktopMode.FOCUS) {
            val point=dragPoint?:return
            val eye=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}
            if(eye==null) {cancelPreview();focusCandidate=false;return}
            val local=anchor?.let {shellDragIntersection(it,eye,point)}
            if(local==null) {cancelPreview();focusCandidate=false;return}
            val x=local.x.toDouble();val y=local.y.toDouble()
            if(focusCandidate && focusX==x && focusY==y)return
            focusX=x;focusY=y;focusCandidate=true
            val value=execute(ShellDesktopCommand.MoveFocusMember(hit.window.id,x,y),true)
            if(value is ShellCommandResult.Rejected || value==ShellCommandResult.Unchanged)cancelPreview()
            if(value is ShellCommandResult.Preview) {
                val feedback=DragFeedback(value.id,setOf(hit.window.id))
                dragFeedback=feedback
                presentDragPreview(hit.window.id,value.plan)
            }
            return
        }
        val current=plan?:return
        val destination = ShellTiledDragTarget.resolve(current, hit.window.id, dragTrack ?: return, candidate)
        if(destination==null) {dropDragCandidate(hit.window.id);return}
        if(destination==candidate && dragFeedback!=null)return
        candidate=destination
        val value = execute(ShellDesktopCommand.Move(listOf(hit.window.id), destination, keepViewport = true), true)
        if(value !is ShellCommandResult.Preview) {dropDragCandidate(hit.window.id);return}
        dragFeedback = DragFeedback(value.id, setOf(hit.window.id))
        presentDragPreview(hit.window.id, value.plan)
    }

    private fun dropDragCandidate(skip: WindowId) {
        candidate=null
        cancelPreview(skip)
    }

    private fun freeWindowDestination(window: ModelWindow): ShellDestination? {
        if (!preferences.snapFreeWindows || scene.windows[window.id] !== window ||
            !window.placed || window.minimized || !scene.canJoinEnvironment(window.id)) return null
        val source = plan?.takeIf { it.topology.mode == desktop.state.value.mode } ?: return null
        val viewer = scene.placementPose()?.position?.let { scene.owner.convertPositionFrom(it, null) }
        val body = (window.prop.raw ?: window.shellPose()).compose(ShellPose(window.contentOffset))
        val geometry = window.contentGeometry
        val candidate=shellFreeWindowSnapDestination(source, viewer, body, geometry.widthM, geometry.heightM,
            freeWindowSnap?.destination)
        return if(teaching) {
            if(source.topology.mode==ShellDesktopMode.TILED)scene.onboarding.trackJoinDestination(window.id,candidate,body)
            else scene.onboarding.canopyJoinDestination(window.id,candidate)
        } else candidate
    }

    /** Teaching uses the same real title grab and snap candidate; no desktop-layout transaction. */
    fun updateOnboardingSmallContainer() {
        val hit=grabbed?:return
        if(hit.control.isMove && scene.onboarding.isDemo(hit.window.id))
            updateSmallContainerPreview(hit.window,hit.window.prop.raw ?: hit.window.shellPose())
    }

    private fun updateSmallContainerPreview(window: ModelWindow, pose: ShellPose): Boolean {
        val shelfOwnsDrop = scene.windowFocus.updatePreview(window, pose)
        return scene.windowSnap.updatePreview(window, pose, shelfOwnsDrop) || shelfOwnsDrop
    }

    private fun updateFreeWindowSnap() {
        val hit = grabbed?.takeIf { it.control.isMove && !it.window.managed } ?: return
        val window = hit.window
        val small = updateSmallContainerPreview(window, window.prop.raw ?: window.shellPose())
        if (small || window.snapEdge != null) {
            clearFreeWindowSnap()
            window.prop.preview(!small && window.snapEdge==null)
            return
        }
        val previous = freeWindowSnap
        val pending = controller.pendingPreview
        if (pending != null && pending.first != previous?.previewId) { clearFreeWindowSnap(); window.prop.preview(false); return }
        val revision = desktop.state.value.revision
        val metadataRevision = metadata.revision
        val legal = pending?.takeIf {
            it.second.sourceRevision == revision && it.second.metadataRevision == metadataRevision
        }
        val destination = freeWindowDestination(window)
        if (destination == null) { clearFreeWindowSnap(); window.prop.preview(true); return }
        window.prop.preview(false)
        val next = FreeWindowSnap(destination, revision, metadataRevision, legal?.first)
        if (previous == next) return
        val request = if (destination is ShellDestination.Canopy) {
            val current = plan ?: return
            destination.copy(drag = sampleCanopyDrag(current, legal?.second ?: current))
        } else destination
        val candidate = controller.request(ShellDesktopCommand.Join(listOf(window.id), request, keepViewport = true))
        if (candidate is ShellCommandResult.Preview) {
            val target = candidate.plan.windows[window.id]
            if (target?.pose != null && target.interactive) {
                freeWindowSnap = next.copy(previewId = candidate.id)
                presentDragPreview(window.id, candidate.plan)
                return
            }
            controller.request(ShellDesktopCommand.Cancel)
        } else if (candidate is ShellCommandResult.Rejected && candidate.reason == ShellPlanRejection.NO_FEASIBLE_LAYOUT &&
            destination is ShellDestination.Canopy && legal != null) {
            // As with a member drag, a blocked contact keeps the last legal frame and pushed neighbours.
            freeWindowSnap = next
            return
        }
        clearFreeWindowSnap()
        freeWindowSnap = next.copy(previewId = null)
    }

    private fun clearFreeWindowSnap() {
        val snap = freeWindowSnap ?: return
        freeWindowSnap = null
        val id = snap.previewId
        if (id != null && controller.pendingPreview?.first == id) controller.request(ShellDesktopCommand.Cancel)
        if (!closed && previewMoved.isNotEmpty()) restoreTargets(only = previewMoved)
        previewMoved = emptySet()
    }

    private fun applyFreeWindowSnap(window: ModelWindow): Boolean {
        val candidate = freeWindowSnap ?: return false
        val id = candidate.previewId ?: return false
        if (controller.pendingPreview?.first != id) return false
        val receiver = freeWindowDestination(window)
        val sameSurface = when (val target = candidate.destination) {
            is ShellDestination.Canopy -> receiver is ShellDestination.Canopy
            is ShellDestination.Workspace -> receiver is ShellDestination.Workspace && receiver.id == target.id
            else -> false
        }
        if (!sameSurface) return false
        if (request(ShellDesktopCommand.Apply(id)) !is ShellCommandResult.Accepted) return false
        freeWindowSnap = null
        window.interruptMotion()
        return true
    }

    private fun freeWindowSnapPlan() = controller.pendingPreview?.takeIf { it.first == freeWindowSnap?.previewId }?.second

    internal val freeLandingTarget: ShellLandingTarget? get() {
        val window = grabbed?.window ?: return null
        val source = freeWindowSnapPlan()?.takeIf { it.topology.mode == ShellDesktopMode.TILED } ?: return null
        return shellDesktopLandingTarget(source, window.id, window.pixelsPerMeter)?.copy(cornerRadiusM=window.previewCornerRadiusM)
    }

    internal val managedLandingTarget: ShellLandingTarget? get() {
        if (desktop.state.value.mode != ShellDesktopMode.TILED) return null
        spanEdit?.let {edit -> edit.target?.let { return ShellLandingTarget(it.pose,it.widthM,it.heightM,scene.windows[edit.id]?.previewCornerRadiusM?:.02f) }}
        val window = previewGhosts.firstOrNull()?.let(scene.windows::get) ?: return null
        val source = presentationPreview ?: plan ?: return null
        return shellDesktopLandingTarget(source, window.id, window.pixelsPerMeter)?.copy(cornerRadiusM=window.previewCornerRadiusM)
    }

    internal val canopyLandingTarget: ShellCanopyOutline? get() {
        if (desktop.state.value.mode != ShellDesktopMode.CANOPY) return null
        val grabbedWindow = grabbed?.takeIf { it.control.isMove }?.window
        val id = spanEdit?.id ?: grabbedWindow?.id ?: return null
        val source = (if (grabbedWindow?.managed == false) freeWindowSnapPlan() else preview?.second ?: plan)
            ?.takeIf { it.topology.mode == ShellDesktopMode.CANOPY } ?: return null
        val member = source.topology.canopy.firstOrNull { it.id == id } ?: return null
        return ShellCanopyOutline(source.reference, source.preferences, member)
    }

    /**
     * A preview moves the real window of every member that is already expanded on this desktop, so
     * it gives way continuously instead of leaving a duplicate grey copy. New or unexpanded targets
     * keep their ghost, drawn by the candidate presentation.
     */
    private fun presentPreview(candidate: ShellDesktopPlan, skip: WindowId? = null, holdDeparting: Boolean = false) {
        val membership = desktop.state.value.membership
        if (membership.isEmpty()) return
        val targets = ArrayList<ShellTransitionTarget>()
        for (id in candidate.affected) {
            // An explicit release starts only once the membership and size transaction commits.
            if (id == skip || id !in membership || holdDeparting && id !in candidate.topology.membership) continue
            val planned = candidate.windows[id] ?: continue
            val pose = planned.pose ?: continue
            if (!planned.interactive) continue
            val window = scene.windows[id] ?: continue
            if (window.minimized || !window.placed || !window.root.enabledInHierarchy) continue
            targets += ShellTransitionTarget(window.poseTarget, pose)
        }
        if (targets.isNotEmpty()) scene.scheduler.submit(
            ShellTransitionBatch(targets, provider.desktopPreferences.reducedMotion))
    }

    /**
     * Drag-specific give-way. It walks the union of the previous and the new candidate, so a member
     * that stops being affected returns to its committed target instead of staying where the last
     * preview left it.
     */
    private fun presentDragPreview(dragged: WindowId, candidate: ShellDesktopPlan) {
        if (desktop.state.value.mode != ShellDesktopMode.TILED) candidate.windows[dragged]?.pose?.let { pose ->
            editLease?.let {
                if(desktop.state.value.mode==ShellDesktopMode.CANOPY)
                    scene.scheduler.animateOwned(it,pose,provider.desktopPreferences.reducedMotion)
                else scene.scheduler.presentDirect(it, pose.position, pose.rotation, pose.scale)
            }
        }
        val committed = plan ?: return
        val targets = ArrayList<ShellTransitionTarget>()
        val moved = LinkedHashSet<WindowId>()
        val touched = LinkedHashSet<WindowId>(previewMoved)
        touched += candidate.affected
        for (id in touched) {
            if (id == dragged) continue
            val window = scene.windows[id] ?: continue
            if (window.minimized || !window.placed || !window.root.enabledInHierarchy) continue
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
        val pose = hit.window.shellPose()
        val rawPose = if (hit.window.managed) pose.copy(position = dragPoint ?: pose.position) else hit.window.prop.raw ?: pose
        val cancelSmall = cancelled || !hit.control.isMove
        val focusDrop = scene.windowFocus.finish(hit.window, rawPose, cancelSmall)
        val snapPlacement = scene.windowSnap.finish(hit.window, rawPose, cancelSmall || focusDrop != null)
        grabbed=null;dragOrigin=null;dragPoint=null;managedPointer=null;dragQueued=false;focusCandidate=false
        dragTrack=null;dragTracks=emptyMap()
        logGesture("end", hit.window.id, if (hit.control.isResize) "resize" else "move",
            if (cancelled) "cancelled" else if (preview == null) "no_preview" else "commit")
        editLease?.close();editLease=null
        if(hit.window.managed) {
            if (snapPlacement != null || focusDrop != null) {
                val detached = request(ShellDesktopCommand.Remove(listOf(hit.window.id), retainPlacement = true))
                val applied = if (detached is ShellCommandResult.Preview) applyPreview() else detached
                if (applied is ShellCommandResult.Accepted) {
                    if (focusDrop != null) scene.windowFocus.transfer(focusDrop, applied.id)
                    if (snapPlacement != null) scene.windowSnap.transfer(hit.window, snapPlacement, applied.id)
                } else cancelPreview()
            } else if(cancelled || preview==null || teaching && !scene.onboarding.canopyMoveCommitAllowed(hit.window.id,preview?.second,focusX,focusY))
                cancelPreview() else applyPreview()
        } else if (hit.control.isMove && hit.window.snapEdge != null) {
            scene.windowSnap.finishMemberMove(hit.window, snapPlacement)
            clearFreeWindowSnap()
        } else {
            if (snapPlacement != null) scene.windowSnap.attach(hit.window, snapPlacement)
            if (focusDrop != null) scene.windowFocus.store(focusDrop)
            val snapped = snapPlacement != null || focusDrop != null ||
                !cancelled && hit.control.isMove && applyFreeWindowSnap(hit.window)
            clearFreeWindowSnap()
            hit.window.prop.finish(cancelled,snapped)
            if (!snapped && !hit.window.finishingTitleDepth) adoptPose(hit.window.id)
        }
        candidate=null
    }
    fun cancelManipulation() {grabbed?.window?.cancel();endManipulation(true)}
    val spanEditActive get() = spanEdit != null
    /**
     * Starts a continuous managed size draft. Only the presented geometry and the grey stand-in
     * move; the real content size, persisted span and topology change on release, once.
     */
    fun beginSpanEdit(hit: ModelHit): Boolean {
        if (closed || transitions.preparing || scene.hasDependentWindow(hit.window.id)) return false
        // One size gesture owns the draft; a second corner cannot overwrite its lease.
        if (spanEdit != null) return false
        if (!hit.control.isResize) return false
        val id = hit.window.id
        val state = desktop.state.value
        if (state.mode == ShellDesktopMode.CANOPY) return beginCanopySpanEdit(hit, state)
        val owner = state.membership[id] as? ShellMembership.Tiled ?: return false
        val rowIndex = state.topology.rowPositions[owner.workspace] ?: return false
        val row = state.rows.getOrNull(rowIndex) ?: return false
        val column = row.columns.firstOrNull { it.id == owner.column } ?: return false
        val fact = facts(id) ?: return false
        val widthCells = tiling.widthRange(fact) ?: return false
        val heightRange = tiling.heightRange(fact) ?: return false
        val slot = column.slot
        val window = scene.windows[id] ?: return false
        val lease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.RESIZE) ?: return false
        if (!window.beginManagedSpanPreview()) { lease.close(); return false }
        val start = window.geometry
        val startPose = window.shellPose()
        val anchor = ShellSpanAnchor(hit.control, startPose, start.widthM, start.heightM)
        if (!anchor.valid) {
            lease.close(); window.endManagedSpanPreview(); return false
        }
        scene.scheduler.cancelRowMotion()
        window.interruptMotion()
        val cell = ShellDesktopDefaults.CELL_M.toFloat()
        // A fixed axis keeps its real body size; the integer slot may still pad around it.
        val lowWidth = if (fact.sizing.minWidth == fact.sizing.maxWidth) start.widthM
            else minOf(start.widthM, widthCells.first * cell)
        val highWidth = if (fact.sizing.minWidth == fact.sizing.maxWidth) start.widthM
            else maxOf(start.widthM, widthCells.last * cell)
        val lowHeight = if (fact.sizing.minHeight == fact.sizing.maxHeight) start.heightM
            else minOf(start.heightM, heightRange.first * cell)
        val highHeight = if (fact.sizing.minHeight == fact.sizing.maxHeight) start.heightM
            else maxOf(start.heightM, heightRange.last * cell)
        spanEdit = SpanEdit(id, hit.control, startPose, anchor,
            ShellSpanDraft(hit.control, start.widthM, start.heightM, lowWidth..highWidth, lowHeight..highHeight),
            lease, widthCells, heightRange, slot.widthCells, slot.heightCells,
            HashMap(allFacts()),
            ShellScalarMotion(start.widthM), ShellScalarMotion(start.heightM), start.widthM, start.heightM,
            state.revision, window.pixelsPerMeter, fact.sizing, fact.resizePolicy, start.widthM, start.heightM,
            resizeGrid(anchor, hit.control, highWidth, highHeight))
        spanPreview = null
        logGesture("begin", id, "span", hit.control.name)
        return true
    }

    private fun beginCanopySpanEdit(hit: ModelHit,state: ShellDesktopSnapshot): Boolean {
        val window = hit.window
        val fact = facts(window.id) ?: return false
        val source = plan ?: return false
        val member = state.canopy.first {it.id == window.id}
        val lease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.RESIZE) ?: return false
        if (!window.beginManagedSpanPreview()) { lease.close(); return false }
        val start = window.geometry
        val pose = window.shellPose()
        val anchor = ShellSpanAnchor(hit.control,pose,start.widthM,start.heightM)
        if (!anchor.valid) {lease.close();window.endManagedSpanPreview();return false}
        val surface = source.preferences.canopySurface
        val limit=ShellCanopyLayout.resizeFromCorner(member,hit.control.resizeX,hit.control.resizeY,
            ShellCanopyBounds.WIDTH.toDouble(),ShellCanopyBounds.HEIGHT.toDouble())
        // Whole reference cells bound the edit; keep the exact pixel target inside that area.
        val widths=fact.sizing.minWidth..minOf(fact.sizing.maxWidth,floor(limit.width*surface.step*fact.pixelsPerMeter).toInt())
        val heights=fact.sizing.minHeight..minOf(fact.sizing.maxHeight,floor(limit.height*surface.step*fact.pixelsPerMeter).toInt())
        val minWidth=minOf(start.widthM,fact.sizing.minWidth/fact.pixelsPerMeter)
        val minHeight=minOf(start.heightM,fact.sizing.minHeight/fact.pixelsPerMeter)
        val maxWidth=minOf(maxOf(start.widthM,fact.sizing.maxWidth/fact.pixelsPerMeter),widths.last/fact.pixelsPerMeter)
        val maxHeight=minOf(maxOf(start.heightM,fact.sizing.maxHeight/fact.pixelsPerMeter),heights.last/fact.pixelsPerMeter)
        if(maxWidth<minWidth || maxHeight<minHeight) {lease.close();window.endManagedSpanPreview();return false}
        window.interruptMotion()
        spanEdit = SpanEdit(window.id,hit.control,pose,anchor,
            ShellSpanDraft(hit.control,start.widthM,start.heightM,minWidth..maxWidth,minHeight..maxHeight),
            lease,widths,heights,
            fact.sizing.width,fact.sizing.height,emptyMap(),
            ShellScalarMotion(start.widthM),ShellScalarMotion(start.heightM),start.widthM,start.heightM,
            state.revision,window.pixelsPerMeter,fact.sizing,fact.resizePolicy,start.widthM,start.heightM,null,canopy=member)
        spanPreview=null
        updateSpanTarget(checkNotNull(spanEdit))
        logGesture("begin",window.id,"span",hit.control.name)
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

    fun beginSpanPointer(point: Vector3) { spanEdit?.mousePoint = point }

    /** The mouse's absolute Stage samples drive the same draft as spatial gesture increments. */
    fun spanPointer(point: Vector3) {
        val edit = spanEdit ?: return
        val previous = edit.mousePoint ?: return
        edit.mousePoint = point
        val viewer = scene.placementPose()?.position?.let { scene.owner.convertPositionFrom(it, null) }
        val from = viewer?.let { shellDragIntersection(edit.startPose, it, previous) }
        val to = viewer?.let { shellDragIntersection(edit.startPose, it, point) }
        if (from != null && to != null) {
            val delta = to - from
            updateSpanDraft(edit, delta.x, delta.y)
        } else spanDrag(point - previous)
    }

    fun spanDrag(delta: Vector3) {
        val edit = spanEdit ?: return
        val local = localDelta(edit.startPose.rotation, delta)
        updateSpanDraft(edit, local.x / edit.startPose.scale, local.y / edit.startPose.scale)
    }

    private fun updateSpanDraft(edit: SpanEdit, dx: Float, dy: Float) {
        val window = scene.windows[edit.id] ?: return
        if (!spanEditValid(edit)) { endSpanEdit(true); return }
        // Only one input stream supplies incremental local metres.
        edit.draft.addLocalDelta(dx, dy)
        val (width, height) = spanDraftSize(edit)
        if (abs(width - edit.startWidthM) > .001f) edit.editedX = true
        if (abs(height - edit.startHeightM) > .001f) edit.editedY = true
        val pose = edit.anchor.pose(width, height)
        scene.scheduler.presentDirect(edit.lease, pose.position, pose.rotation, pose.scale)
        window.draftManagedSpan(width, height)
        val now = System.nanoTime()
        val reduced = provider.desktopPreferences.reducedMotion
        edit.previewWidth.target(width, now, reduced)
        edit.previewHeight.target(height, now, reduced)
        updateSpanTarget(edit)
    }

    private fun spanDraftSize(edit: SpanEdit): Pair<Float, Float> {
        val policy = edit.resizePolicy
        if (policy.aspect == null) return edit.draft.widthM to edit.draft.heightM
        val bounds = if (edit.canopy == null) edit.sizing else edit.sizing.copy(
            minWidth = edit.widthCells.first, maxWidth = edit.widthCells.last,
            minHeight = edit.heightCells.first, maxHeight = edit.heightCells.last)
        val ppm = edit.pixelsPerMeter
        val size = policy.constrain(bounds, (edit.draft.widthM * ppm).roundToInt(),
            (edit.draft.heightM * ppm).roundToInt(), drag = true)
        return size.width / ppm to size.height / ppm
    }

    /** A constraint change under the hand ends the gesture instead of committing a stale target. */
    private fun spanEditValid(edit: SpanEdit): Boolean {
        if (desktop.state.value.revision != edit.revision) return false
        val fact = facts(edit.id) ?: return false
        return fact.pixelsPerMeter == edit.pixelsPerMeter && fact.sizing == edit.sizing &&
            fact.resizePolicy == edit.resizePolicy
    }

    private fun snapSpanCells(edit: SpanEdit): Pair<Int, Int> {
        val (draftWidth, draftHeight) = spanDraftSize(edit)
        val width = ShellSpanSnap.nearest(draftWidth.toDouble(), edit.widthCells,
            edit.originalWidthCells, keepOriginal = !edit.editedX) ?: edit.originalWidthCells
        val height = ShellSpanSnap.nearest(draftHeight.toDouble(), edit.heightCells,
            edit.originalHeightCells, keepOriginal = !edit.editedY) ?: edit.originalHeightCells
        return width to height
    }

    /**
     * Chooses the discrete size the gesture currently shows. The same preview is what release
     * applies, so the outline, the label and the committed pixels can never disagree.
     */
    private fun updateSpanTarget(edit: SpanEdit) {
        val (snapWidth, snapHeight) = if(edit.canopy!=null)canopyDraftPixels(edit) else snapSpanCells(edit)
        val key = SpanTargetKey(snapWidth, snapHeight, edit.editedX, edit.editedY, edit.revision)
        val cached = edit.target
        if (key == edit.targetKey && cached != null && controller.pendingPreview?.first == cached.previewId) return
        val result = searchSpanTarget(edit)
        val size = (result as? ShellCommandResult.Preview)?.plan?.windows?.get(edit.id)?.size
        if (result !is ShellCommandResult.Preview || size == null) {
            edit.target = null
            edit.targetKey = null
            if(edit.canopy!=null)cancelPreview(skip=edit.id)
            return
        }
        val windowPlan = result.plan.windows.getValue(edit.id)
        val canopy = result.plan.topology.canopy.firstOrNull {it.id == edit.id}
        val spans = if (canopy != null) size.width to size.height else {
            val owner = result.plan.topology.membership.getValue(edit.id) as ShellMembership.Tiled
            val column = result.plan.topology.rows.first { it.id == owner.workspace }.columns.first { it.id == owner.column }
            val slot = column.slot
            slot.widthCells to slot.heightCells
        }
        if (canopy != null) {
            dragFeedback = DragFeedback(result.id, emptySet())
            presentDragPreview(edit.id, result.plan)
        }
        val widthM = size.width / edit.pixelsPerMeter
        val heightM = size.height / edit.pixelsPerMeter
        edit.target = SpanTarget(spans.first, spans.second, widthM, heightM, size, result.id,
            windowPlan.pose ?: edit.anchor.pose(widthM, heightM))
        edit.targetKey = key
    }

    /** Stable neighbour give-way: the dragged body follows the hand, the row follows damped values. */
    private fun updateSpanPreview() {
        val edit = spanEdit ?: return
        if (edit.canopy != null) return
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

    /** CANOPY edits preserve pixel precision instead of quantizing to the reference lattice. */
    private fun canopyDraftPixels(edit: SpanEdit): Pair<Int,Int> {
        val (width, height) = spanDraftSize(edit)
        return (if(edit.editedX)(width*edit.pixelsPerMeter).roundToInt().coerceIn(edit.widthCells) else edit.originalWidthCells) to
            (if(edit.editedY)(height*edit.pixelsPerMeter).roundToInt().coerceIn(edit.heightCells) else edit.originalHeightCells)
    }

    /** CANOPY follows pixel targets; TILED retains its bounded search of legal integer spans. */
    private fun searchSpanTarget(edit: SpanEdit): ShellCommandResult {
        edit.canopy?.let {member ->
            val (w,h)=canopyDraftPixels(edit)
            val target=ShellCanopyLayout.resizeFromCorner(member,edit.control.resizeX,edit.control.resizeY,
                ShellCanopyLayout.span(w.toDouble()/edit.pixelsPerMeter),ShellCanopyLayout.span(h.toDouble()/edit.pixelsPerMeter))
            return execute(ShellDesktopCommand.EditCanopyMember(edit.id,target.x,target.y,ShellContentSize(w,h)),true)
        }
        val cell = ShellDesktopDefaults.CELL_M.toFloat()
        // An axis the user did not move keeps its committed span; only edited axes are re-chosen.
        val widths = if (edit.editedX)
            ShellSpanSnap.candidates(edit.widthCells, edit.originalWidthCells, keepOriginal = false)
        else intArrayOf(edit.originalWidthCells)
        val heights = if (edit.editedY)
            ShellSpanSnap.candidates(edit.heightCells, edit.originalHeightCells, keepOriginal = false)
        else intArrayOf(edit.originalHeightCells)
        val candidates = ArrayList<Pair<Int,Int>>(widths.size * heights.size)
        for (w in widths) for (h in heights) candidates += w to h
        if (candidates.isEmpty())
            return ShellCommandResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(edit.id))
        val (draftWidth, draftHeight) = spanDraftSize(edit)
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

    internal val canopyGridActive: Boolean get() = desktop.state.value.mode == ShellDesktopMode.CANOPY &&
        (spanEdit != null || grabbed?.let {it.window.managed && it.control.isMove} == true)

    /** The size gesture's own flat lattice; title movement uses only its landing frame. */
    internal val resizeGrid: ShellResizeGrid? get() = spanEdit?.grid

    private fun localDelta(rotation: com.pico.spatial.core.math.Quat, delta: Vector3): Vector3 {
        val x = rotation.rotateVector(Vector3(1f,0f,0f))
        val y = rotation.rotateVector(Vector3(0f,1f,0f))
        return Vector3(delta.x*x.x+delta.y*x.y+delta.z*x.z, delta.x*y.x+delta.y*y.y+delta.z*y.z, 0f)
    }

    fun pause(nowNanos: Long) {cancelManipulation();if(spanEdit!=null)endSpanEdit(true);pendingNavigation.clear();transitions.pause(nowNanos)}
    fun resume(nowNanos: Long) {transitions.resume(nowNanos)}
    fun enqueue(action: DesktopAction, gesture: GestureDirection? = null) {
        // Preserve distinct turns arriving before the next frame. Other navigation still coalesces.
        val mode = desktop.state.value.mode
        if (!action.rotatesTrack(mode) || pendingNavigation.lastOrNull()?.action?.rotatesTrack(mode) != true)
            pendingNavigation.clear()
        pendingNavigation.addLast(PendingNavigation(action, gesture))
    }
    /** Recognition runs inside the current presentation frame. Like keyboard navigation,
     * commit at the next desktop prepare boundary, not between scheduler and window ticks. */
    fun enqueueGesture(direction: GestureDirection) {
        val mode = desktop.state.value.mode
        val action = direction.navigationAction(mode)
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_recognized",
            result = if (action == null) "not_applicable" else "queued",
            fields = mapOf("direction" to direction.name, "mode" to mode.name))
        action?.let { enqueue(it, direction) }
    }
    override fun protections(id: WindowId): Int {
        val window=scene.windows[id]?:return 0
        var bits=0
        fun protect(reason: ShellResidencyProtection) {bits=bits or (1 shl reason.ordinal)}
        if(scene.interactions.capture?.window==id || window.dragging)protect(ShellResidencyProtection.CAPTURE)
        if(scene.panels.modal(id) || scene.hasDependentWindow(id) || scene.imeActive(id) ||
            scene.focused==id && window.hostUiView?.findFocus()?.onCheckIsTextEditor()==true)protect(ShellResidencyProtection.MODAL_IME)
        if(scene.sink.hasActiveGuestDrag(id))protect(ShellResidencyProtection.GUEST_DRAG)
        if(window.resizeMotion.busy || transitions.preparing(id))protect(ShellResidencyProtection.CONTENT_PREPARATION)
        if(scene.windowExit.running(id) || scene.scheduler.moving(window.poseTarget) || scene.scheduler.rowMoving || window.hasPresentationMotion)protect(ShellResidencyProtection.MOTION)
        if(scene.captureHeld(id))protect(ShellResidencyProtection.SCREENSHOT)
        if(scene.host.contentSessions.playing(id))protect(ShellResidencyProtection.MEDIA_PLAYBACK)
        if(scene.windowFocus.stored(id))protect(ShellResidencyProtection.FOCUS_SHELF)
        return bits
    }
    // Outgoing revokes input immediately, but only afterFrame's real hide makes a window parkable.
    override fun hidden(id: WindowId)=scene.windows[id]?.minimized==true
    override fun restore(id: WindowId)=ensurePresentation(id)
    override fun park(id: WindowId, reason: ShellParkReason): Boolean {
        if (!android.os.Trace.isEnabled()) return scene.park(id)
        val source = if (usesHostLayout(id)) "host" else "linux"
        return ModelRenderTrace.section("ss.window.park.$source.$reason.${id.raw.hashCode()}") { scene.park(id) }
    }
    override fun close() {
        if(closed)return
        closed=true
        cancelSpanEdit()
        clearFreeWindowSnap()
        editLease?.close();editLease=null
        pendingNavigation.clear()
        transitions.close();residency.clear()
        contexts.clear();occupyingPanels.clear()
        handoff=null;hiddenReveal=null;revealing.clear();preparedHidden.clear();outgoing.clear();faded.clear()
        pendingFocus=null;pendingFocusTransition=null;grabbed=null;dragPoint=null;managedPointer=null
        navigationPress.reset()
        dragOrigin=null;dragFeedback=null;dragTrack=null;dragTracks=emptyMap();previewMoved=emptySet()
    }

    /** Drops a held span without scheduling anything on a closing Stage. */
    private fun cancelSpanEdit() {
        spanPreview=null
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
