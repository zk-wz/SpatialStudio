package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlin.math.*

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
    private var geometryDirty=false
    var result by mutableStateOf<ShellCommandResult>(ShellCommandResult.Unchanged); private set
    var preview by mutableStateOf<Pair<Long, ShellDesktopPlan>?>(null); private set
    private val contexts = mutableMapOf<WindowId, ShellComponentContext>()
    private var grabbed: ModelHit? = null
    private var candidate: ShellDestination? = null
    private var dragPoint: Vector3? = null
    private var managedPointer: Vector3? = null
    private var editLease: ShellPoseLease? = null
    private var dragQueued=false
    private var receiver: WindowId?=null
    private var receiverZone=0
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
        if(grabbed!=null && !fromDrag && command!=ShellDesktopCommand.Cancel)
            return ShellCommandResult.Rejected(ShellPlanRejection.BUSY).also {result=it}
        val resolved = if (command is ShellDesktopCommand.Navigate && command.action == DesktopAction.RELOCATE)
            freshReference()?.let(ShellDesktopCommand::Relocate) ?: return ShellCommandResult.Rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE).also { result = it }
        else command
        val requestedFocus=when(resolved) {
            is ShellDesktopCommand.Restore ->resolved.id
            is ShellDesktopCommand.Select ->resolved.id
            is ShellDesktopCommand.Join ->resolved.ids.firstOrNull()
            is ShellDesktopCommand.Move ->resolved.ids.firstOrNull()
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
        when(value) {
            is ShellCommandResult.Preview ->previewFocus=requestedFocus?:value.plan.topology.selected
            is ShellCommandResult.Accepted -> {
                val id=if(resolved is ShellDesktopCommand.Navigate)value.plan?.topology?.selected?:desktop.state.value.selected else requestedFocus
                if(id!=null) {pendingFocus=id;pendingFocusTransition=value.id.takeIf {value.plan!=null}}
                previewFocus=null
            }
            ShellCommandResult.Unchanged ->if(resolved is ShellDesktopCommand.Restore) {pendingFocus=resolved.id;pendingFocusTransition=null}
            is ShellCommandResult.Rejected ->Unit
        }
        if(resolved==ShellDesktopCommand.Cancel)previewFocus=null
        return value
    }
    fun applyPreview(): ShellCommandResult = preview?.let { request(ShellDesktopCommand.Apply(it.first)) } ?: ShellCommandResult.Unchanged
    fun cancelPreview() { request(ShellDesktopCommand.Cancel); candidate = null; restoreTargets() }
    fun target(id: WindowId): ShellPose? = plan?.windows?.get(id)?.pose ?: scene.windows[id]?.takeIf { it.placed }?.shellPose()
        ?: metadata.get(id,ShellMetadata.presentation)?.let(::resolvePresentation)
    private fun resolvePresentation(memory: ShellPresentationMemory): ShellPose =
        memory.resolve(scene.owner.convertPositionTo(Vector3.ZERO,null),
            scene.owner.convertRotationTo(com.pico.spatial.core.math.Quat(),null),
            scene.owner.convertScaleTo(Vector3(1f),null).x)
    internal fun suppressOpeningFocus(id: WindowId)=openingForDesktop==id
    fun inputFocused(id: WindowId) {if(pendingFocus!=id){pendingFocus=null;pendingFocusTransition=null}}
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
        val length = sqrt(forward.x*forward.x+forward.y*forward.y+forward.z*forward.z)
        if (!length.isFinite() || length < .001f) return null
        val unit = forward * (1f/length)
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
        val sizing = window?.let { it.normalizedSizing(it.sizing).copy(width=it.geometry.widthPx,height=it.geometry.heightPx) }
            ?: scene.host.immersiveWindowSizing(id) ?: return null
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
            guestDrag = scene.sink.hasActiveGuestDrag(id), resizing = window?.resizeMotion?.busy == true,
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
        if(scene.frozenFrames.blocked(id) || presentationBlocked(id) || transitions.preparing(id))return false
        val owner=scene.host.workspace.accessories.binding(id)?.takeIf {it.policy==ShellAccessoryPolicy.FLEX}?.owner
        if(owner?.let {transitions.preparing(it) || presentationBlocked(it)}==true)return false
        if (id !in desktop.state.value.membership) return true
        return plan?.windows?.get(id)?.interactive == true
    }
    fun componentContext(window: ModelWindow): ShellComponentContext {
        val state = desktop.state.value
        val planned = plan?.windows?.get(window.id)
        val role = when {
            window.id !in state.membership -> ShellComponentRole.FREE_WINDOW
            planned?.preview == true && window.id !in outgoing -> ShellComponentRole.RACK_PREVIEW
            else -> ShellComponentRole.MANAGED_MEMBER
        }
        val pixelsReady=window.currentContentPrepared
        val follow=scene.host.workspace.accessories.binding(window.id)?.takeIf {it.policy==ShellAccessoryPolicy.FLEX}?.owner
        val waiting=transitions.preparing(window.id) || presentationBlocked(window.id) ||
            follow?.let {transitions.preparing(it) || presentationBlocked(it)}==true
        val ready=pixelsReady && !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        val frameReady=window.committedContentSize!=null && !window.resizeMotion.busy &&
            !waiting && window.id !in outgoing && window.desktopAlpha>.15f
        // Pixels and hit readiness are independent: a failed body replacement must not erase its handle.
        // The compact title handle is certified by its own committed frame and outer geometry, not by
        // the body pixels that may still be preparing a resize.
        val handleReady=frameReady && window.dragHandlePrepared
        val visible = window.placed && !window.minimized && window.root.enabled
        val selected = state.selected == window.id
        val modal = scene.panels.modal(window.id)
        val blocked=scene.hasDependentWindow(window.id)
        val capture = scene.interactions.capture?.window == window.id
        val old = contexts[window.id]
        if (old != null && old.role==role && old.ready==ready && old.frameReady==frameReady && old.handleReady==handleReady && old.visible==visible && old.selected==selected && old.arranging==state.arranging &&
            old.modal==modal && old.captured==capture && old.managementBlocked==blocked)return old
        return ShellComponentContext(role,ready,visible,selected,state.arranging,modal,capture,blocked,handleReady,frameReady).also { contexts[window.id]=it }
    }
    fun chromeExposure(window: ModelWindow,part: ModelChromePart): ShellComponentExposure =
        if(part!=ModelChromePart.TITLE && (window.persistent || window.managed)) ShellComponentExposure.NONE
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
            if(desktop.state.value.mode!=ShellDesktopMode.FREEFORM)request(ShellDesktopCommand.Configure(reference))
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
        if(geometryDirty && !transitions.preparing && preview==null && grabbed==null && scene.interactions.capture==null &&
            scene.windows.values.none {window ->window.managed && (window.resizeMotion.busy || scene.panels.modal(window.id) ||
                scene.hasDependentWindow(window.id) || scene.sink.hasActiveGuestDrag(window.id) || accessoryMotion.blocksOwner(window.id))}) {
            geometryDirty=false
            if(desktop.state.value.mode!=ShellDesktopMode.FREEFORM)replan()
        }
        finishFocus()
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
            val shown=window.placed && !window.minimized && window.desktopAlpha>.001f && window.committedContentSize!=null
            if(presented[id]!=shown) {
                presented[id]=shown
                if(changes==null)changes=ArrayList()
                changes.add(id to shown)
            }
        }
        changes?.forEach {(id,shown) ->accessoryMotion.presentationChanged(id,shown)}
        accessoryMotion.afterFrame()
        scene.components.tick()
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
    override fun committedContentSize(id: WindowId): ShellContentSize? = scene.windows[id]?.committedContentSize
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
        if(handoff!==plan) {
            handoff=plan
            for(id in plan.affected)scene.windows[id]?.let {window ->
                accessoryMotion.retired(id);window.interruptMotion()
                check(scene.scheduler.fade(window.poseTarget,0f))
            }
        }
        return if(plan.affected.all {id ->scene.windows[id]?.desktopAlpha?.let {it<=.001f}!=false})true else null
    }
    override fun publish(plan: ShellDesktopPlan) {
        scene.frozenFrames.publish(plan)
        this.plan = plan; anchor = plan.reference
        val staged=handoff===plan || hiddenReveal!=null
        handoff=null
        val reduced=provider.desktopPreferences.reducedMotion
        val targets = ArrayList<ShellTransitionTarget>()
        for (id in plan.affected) {
            val target=plan.windows[id]?:continue
            val window = scene.windows[id] ?: continue
            window.interruptMotion()
            if (id in plan.topology.membership && scene.host.workspace.accessories.binding(id)?.policy?.let { it==ShellAccessoryPolicy.FLEX || it==ShellAccessoryPolicy.ANCHORED } == true) {
                check(scene.host.workspace.accessories.setPolicy(id,ShellAccessoryPolicy.DETACHED,null,window.shellPose()))
                setDerivedHidden(id,false)
            }
            if(scene.frozenFrames.blocked(id)) {
                target.pose?.let {pose ->
                    val lease=checkNotNull(scene.scheduler.acquire(window.poseTarget,ShellPoseDriver.DESKTOP))
                    scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,0f);lease.close()
                }
                continue
            }
            if (!target.interactive || target.pose==null) {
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
                targets += ShellTransitionTarget(window.poseTarget,target.pose,1f)
            }
        }
        revealing.clear()
        if(staged && !reduced) {
            hiddenReveal=targets.filter {it.alpha>0f}
            for(target in hiddenReveal.orEmpty())(target.id as? ShellTargetId.Window)?.let {revealing+=it.id}
            scene.scheduler.submit(ShellTransitionBatch(targets.map {if(it.alpha>0f)it.copy(alpha=0f)else it}))
        } else {
            hiddenReveal=null
            scene.scheduler.submit(ShellTransitionBatch(targets,reduced))
            if(reduced)for(target in targets)scene.scheduler.currentLease(target.id)?.let {
                scene.scheduler.presentDirect(it,target.pose.position,target.pose.rotation,target.pose.scale,target.alpha)
            }
        }
        residency.target(plan)
        for(id in preparedHidden)if(plan.windows[id]?.interactive!=true)scene.windows[id]?.minimize(true)
        preparedHidden.clear()
        preview = null
    }
    private fun restoreTargets() {
        val current = plan ?: return
        val targets=ArrayList<ShellTransitionTarget>()
        for((id,window) in scene.windows) {
            val target=current.windows[id]?:continue
            if(target.interactive && target.pose!=null)targets+=ShellTransitionTarget(window.poseTarget,target.pose,1f)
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
            val pose=if(id in state.membership) {
                val target=committed?.windows?.get(id) ?:continue
                if(!target.interactive || target.pose==null)continue
                target.pose
            } else window.shellPose()
            targets+=ShellTransitionTarget(window.poseTarget,pose,1f)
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
            scene.windows[id]?.committedContentSize?.let {size ->fact.copy(sizing=fact.sizing.copy(width=size.width,height=size.height))}?:fact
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
        val committed=scene.windows[id]?.committedContentSize?:return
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
        contexts.remove(id);residency.closed(id);accessoryMotion.retired(id);outgoing.remove(id);preparedHidden.remove(id);presented.remove(id)
        desktop.remove(id)
        if(grabbed?.window?.id==id)cancelManipulation()
        if(desktop.state.value.mode==ShellDesktopMode.FREEFORM) {
            plan=null;transitions.adopt(null);controller.request(ShellDesktopCommand.Cancel);preview=null
        } else geometryDirty=true
    }
    fun retired(id: WindowId) { contexts.remove(id);accessoryMotion.retired(id);presented.remove(id) }
    fun minimized(id: WindowId) { request(ShellDesktopCommand.Minimize(id)) }
    fun restored(id: WindowId) { if(id in desktop.state.value.membership)request(ShellDesktopCommand.Restore(id)) }
    fun adoptPose(id: WindowId) { scene.windows[id]?.let {it.adoptDistanceBaseline();it.rememberPresentation()} }
    fun beginManipulation(hit: ModelHit): Boolean {
        if(transitions.preparing || scene.panels.modal(hit.window.id) || scene.hasDependentWindow(hit.window.id))return false
        grabbed=hit;candidate=null;dragPoint=hit.window.shellPose().position
        receiver=null;focusCandidate=false;dragQueued=false
        hit.window.interruptMotion()
        if(hit.window.managed)editLease=scene.scheduler.acquire(hit.window.poseTarget,ShellPoseDriver.DIRECT)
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
        val point=dragPoint?:return
        val eye=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}
        if(eye==null) {cancelPreview();receiver=null;focusCandidate=false;return}
        val state=desktop.state.value
        if(state.mode==ShellDesktopMode.FOCUS) {
            val local=anchor?.let {dragIntersection(it,eye,point)}
            if(local==null) {cancelPreview();focusCandidate=false;return}
            val x=local.x.toDouble();val y=local.y.toDouble()
            if(focusCandidate && focusX==x && focusY==y)return
            focusX=x;focusY=y;focusCandidate=true
            val value=execute(ShellDesktopCommand.MoveFocusMember(hit.window.id,x,y),true)
            if(value is ShellCommandResult.Rejected || value==ShellCommandResult.Unchanged)cancelPreview()
            if(value is ShellCommandResult.Preview)presentDragPreview(hit.window.id,value.plan)
            return
        }
        val current=plan?:return
        var nearest: ModelWindow?=null
        var localPoint: Vector3?=null
        var best=Float.POSITIVE_INFINITY
        for((id,window) in scene.windows) {
            if(id==hit.window.id || window.minimized || window.desktopAlpha<=.15f || state.membership[id] !is ShellMembership.Tiled)continue
            val target=current.windows[id]?.takeIf {it.interactive}?:continue
            val local=dragIntersection(window.shellPose(),eye,point)?:continue
            val fact=facts(id)?:continue
            val x=local.x-fact.envelopeOffsetX.toFloat();val y=local.y-fact.envelopeOffsetY.toFloat()
            val width=target.rect.width.toFloat();val height=target.rect.height.toFloat()
            val margin=if(id==receiver).08f else .04f
            if(abs(x)>width/2+margin || abs(y)>height/2+margin)continue
            val score=x*x/(width*width)+y*y/(height*height)
            if(id==receiver || score<best) {
                nearest=window;localPoint=Vector3(x,y,0f);best=score
                if(id==receiver)break
            }
        }
        val other=nearest
        val local=localPoint
        if(other==null || local==null) {cancelPreview();receiver=null;return}
        val target=current.windows.getValue(other.id)
        val side=target.rect.width.toFloat()/3
        var zone=when {local.x < -side ->-2;local.x>side ->2;local.y>=0f ->0;else ->1}
        if(receiver==other.id)zone=when {
            receiverZone==-2 && local.x < -side+.035f ->-2
            receiverZone==2 && local.x > side-.035f ->2
            abs(local.x)<=side+.035f && receiverZone==0 && local.y>=-.035f ->0
            abs(local.x)<=side+.035f && receiverZone==1 && local.y<.035f ->1
            else ->zone
        }
        if(receiver==other.id && receiverZone==zone && candidate!=null)return
        receiver=other.id;receiverZone=zone
        val owner=state.membership.getValue(other.id) as ShellMembership.Tiled
        val row=state.rows[state.topology.rowPositions.getValue(owner.workspace)]
        val column=row.columns.first {it.id==owner.column}
        val destination=if(zone==-2 || zone==2) {
            var index=0
            for(col in row.columns) {
                if(col.members.size==1 && col.members[0].id==hit.window.id)continue
                if(col.id==column.id)break
                index++
            }
            ShellDestination.Workspace(row.id,null,index+if(zone==2)1 else 0)
        } else {
            var index=0
            for(member in column.members) {
                if(member.id==hit.window.id)continue
                if(member.id==other.id)break
                index++
            }
            ShellDestination.Workspace(row.id,column.id,index+zone)
        }
        val value=execute(ShellDesktopCommand.Move(listOf(hit.window.id),destination),true)
        if(value is ShellCommandResult.Rejected || value==ShellCommandResult.Unchanged)cancelPreview()
        if(value is ShellCommandResult.Preview)presentDragPreview(hit.window.id,value.plan)
        candidate=destination
    }
    private fun presentDragPreview(id: WindowId, candidate: ShellDesktopPlan) {
        val targets=ArrayList<ShellTransitionTarget>()
        for(affected in candidate.affected) {
            val planned=candidate.windows[affected]?:continue
            val pose=planned.pose?:continue
            if(affected==id)editLease?.let {scene.scheduler.presentDirect(it,pose.position,pose.rotation,pose.scale)}
            else if(planned.interactive)targets+=ShellTransitionTarget(ShellTargetId.Window(affected),pose)
        }
        if(targets.isNotEmpty())scene.scheduler.submit(ShellTransitionBatch(targets,provider.desktopPreferences.reducedMotion))
    }
    fun endManipulation(cancelled: Boolean=false) {
        val hit=grabbed?:return
        if(!cancelled)processManagedDrag()
        grabbed=null;dragPoint=null;managedPointer=null;dragQueued=false;receiver=null;focusCandidate=false
        editLease?.close();editLease=null
        if(hit.window.managed) {
            if(cancelled || preview==null)cancelPreview()else applyPreview()
        } else adoptPose(hit.window.id)
        accessoryMotion.released(hit.window.id);candidate=null
    }
    fun cancelManipulation() {grabbed?.window?.cancel();endManipulation(true)}
    fun pause(nowNanos: Long) {cancelManipulation();pendingKey=null;transitions.pause(nowNanos)}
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
        if(scene.scheduler.moving(window.poseTarget) || window.hasPresentationMotion)protect(ShellResidencyProtection.MOTION)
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
        editLease?.close();editLease=null
        transitions.close();accessoryMotion.close();residency.clear()
        contexts.clear();presented.clear();occupyingPanels.clear()
        handoff=null;hiddenReveal=null;revealing.clear();preparedHidden.clear();outgoing.clear()
        pendingFocus=null;pendingFocusTransition=null;grabbed=null;dragPoint=null;managedPointer=null
    }
}
