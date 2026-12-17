package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlin.math.sqrt

/** Each folded window resizes around the centre of its edge next to the main window. */
internal enum class ShellWindowSnapEdge {
    TOP, LEFT, RIGHT;

    fun resizeDelta(delta: Vector3): Vector3 = when (this) {
        TOP -> Vector3(2f * delta.x, delta.y, delta.z)
        LEFT, RIGHT -> Vector3(delta.x, 2f * delta.y, delta.z)
    }

    fun resizeShift(control: ModelControl, shift: Vector3): Vector3 = when (this) {
        TOP -> Vector3(0f, control.resizeY * shift.y, 0f)
        LEFT -> Vector3(-control.resizeX * shift.x, 0f, 0f)
        RIGHT -> Vector3(control.resizeX * shift.x, 0f, 0f)
    }

    fun pose(main: ModelGeometry, child: ModelGeometry, scale: Float): ShellPose =
        hinge(main).compose(ShellPose(bodyCenter(child) * scale, scale = scale))

    /** The body's centre moves as its compensated scale changes, while the inner edge stays fixed. */
    fun compensatedPose(main: ShellPose, mainGeometry: ModelGeometry, child: ModelGeometry,
        source: ShellPose, eye: Vector3): ShellPose {
        val seam = main.compose(hinge(mainGeometry))
        val centerDirection = seam.rotation.rotateVector(bodyCenter(child))
        fun distance(offset: Vector3) = sqrt(offset.x * offset.x + offset.y * offset.y + offset.z * offset.z)
        val referenceDistance = distance(source.position - eye)
        var scale = source.scale
        repeat(6) {
            val center = seam.position + centerDirection * scale
            scale = source.scale * ModelDistanceScale.normalizedFactor(distance(center - eye), referenceDistance)
        }
        return ShellPose(seam.position + centerDirection * scale, seam.rotation, scale)
    }

    private fun hinge(main: ModelGeometry): ShellPose {
        val fold = when (this) {
            TOP -> EulerAngles(20f, 0f, 0f)
            LEFT -> EulerAngles(0f, 20f, 0f)
            RIGHT -> EulerAngles(0f, -20f, 0f)
        }.toQuat()
        val seam = when (this) {
            TOP -> Vector3(0f, main.heightM / 2f + .024f, 0f)
            LEFT -> Vector3(-main.widthM / 2f - .024f, 0f, 0f)
            RIGHT -> Vector3(main.widthM / 2f + .024f, 0f, 0f)
        }
        return ShellPose(seam, fold)
    }

    private fun bodyCenter(child: ModelGeometry): Vector3 = when (this) {
        TOP -> Vector3(0f, child.heightM / 2f, 0f)
        LEFT -> Vector3(-child.widthM / 2f, 0f, 0f)
        RIGHT -> Vector3(child.widthM / 2f, 0f, 0f)
    }
}

/** One Stage owns the relationships. The main window remains the desktop's pose owner. */
internal class ShellWindowSnap(private val scene: ImmersiveScene) : AutoCloseable {
    data class Slot(val main: WindowId, val edge: ShellWindowSnapEdge)
    data class Placement(val slot: Slot, val relativeScale: Float)
    private data class Preview(val window: WindowId, val placement: Placement)
    private data class Transfer(val target: Preview, val transition: Long)

    private val enabled = mutableStateMapOf<WindowId, Unit>()
    private val attachments = mutableStateMapOf<WindowId, Placement>()
    private val leases = mutableMapOf<WindowId, ShellPoseLease>()
    private val landings = mutableMapOf<WindowId, ShellSnapMotion>()
    val landingActive get() = landings.any { (id, track) ->
        track.running && scene.windows[id]?.let { it.placed && !it.manipulating && !it.minimized } == true
    }
    private val hiddenWithOwner = mutableSetOf<WindowId>()
    private var preview: Preview? = null
    private var dragStart: Pair<WindowId, ShellPose>? = null
    private var revealedTitle by mutableStateOf<WindowId?>(null)
    private var transfer: Transfer? = null
    private var activationOwner: WindowId? = null
    private var activationStarted=0L
    private val activationPreviews=mutableMapOf<ShellWindowSnapEdge,ShellLandingPreview>()
    val activationPreviewIds get()=activationPreviews.values.filter {it.visible}.map {it.stackId}

    var landing: ShellLandingTarget? = null
        private set

    fun enabled(id: WindowId) = id in enabled
    fun contains(id: WindowId) = enabled(id) || owner(id) != null
    fun owner(id: WindowId) = attachments[id]?.slot?.main
    private fun hasMembers(id: WindowId) = attachments.values.any { it.slot.main == id }
    fun canJoinEnvironment(id: WindowId) = owner(id) == null && !hasMembers(id)
    private fun canReceive(id: WindowId) = owner(id) == null && id !in scene.shell.desktop.state.value.membership

    fun environmentJoined(members: Set<WindowId>) {
        enabled.keys.filter { it in members }.forEach(::disable)
    }
    fun edge(id: WindowId) = attachments[id]?.slot?.edge
    fun rootId(id: WindowId) = owner(id) ?: id
    fun titleAllowed(id: WindowId) = edge(id) != ShellWindowSnapEdge.TOP || revealedTitle == id

    fun confirmClick(id: WindowId) {
        if (edge(id) == ShellWindowSnapEdge.TOP && scene.focused == id) revealedTitle = id
    }

    fun focusChanged(id: WindowId?) {
        if (revealedTitle != id) revealedTitle = null
    }

    /** The group's tools keep their own session but follow this right edge in the main window's space. */
    fun rightAnchor(main: ModelWindow): ShellPose? {
        val right = attachments.entries.firstOrNull {
            it.value.slot.main == main.id && it.value.slot.edge == ShellWindowSnapEdge.RIGHT
        } ?: return null
        val member = scene.windows[right.key]?.takeIf(::shown) ?: return null
        val pose = if (member.id in landings) main.shellPose().relative(member.shellPose())
            else right.value.slot.edge.pose(main.geometry, member.geometry, right.value.relativeScale)
        return pose.compose(ShellPose(Vector3(member.geometry.widthM / 2f, 0f, 0f)))
    }

    fun toggle(id: WindowId, release: Boolean = true) {
        if (!canReceive(id)) return
        if (enabled(id)) {
            disable(id)
            attachments.keys.filter { owner(it) == id }.forEach { detach(it, release) }
        } else {
            enabled[id] = Unit
            if(!scene.onboarding.active) {
                clearActivationFeedback()
                activationOwner=id
                activationStarted=scene.frameTimeNanos
            }
        }
    }

    private fun disable(id: WindowId) {
        if(activationOwner==id)clearActivationFeedback()
        enabled.remove(id)
        if (preview?.placement?.slot?.main == id) clearPreview()
        cancelTransfer(id)
    }

    fun detach(id: WindowId, release: Boolean = true) {
        val visible=scene.windows[id]?.let(::shown)==true
        val relation = attachments.remove(id) ?: return
        landings.remove(id)
        leases.remove(id)?.close()
        scene.shell.setDerivedHidden(id, false)
        if (hiddenWithOwner.remove(id) && !userMinimized(id)) scene.shell.restoreFollower(id)
        scene.windows[id]?.let { child ->
            scene.scheduler.setAlpha(child.poseTarget, 1f)
            if(release && visible)child.releaseFromContainer() else scene.shell.adoptPose(id)
            if(scene.focused==id)scene.activate(id)
        }
        scene.shell.geometryChanged(relation.slot.main)
        scene.invalidateMasks()
    }

    fun removed(id: WindowId) {
        landings.remove(id)
        if(activationOwner==id)clearActivationFeedback()
        enabled.remove(id)
        attachments.keys.filter { owner(it) == id }.forEach { detach(it, release=false) }
        attachments.remove(id)?.let { relation ->
            leases.remove(id)?.close()
            scene.shell.geometryChanged(relation.slot.main)
        }
        hiddenWithOwner.remove(id)
        if (dragStart?.first == id) dragStart = null
        if (preview?.let { it.window == id || it.placement.slot.main == id } == true) clearPreview()
        cancelTransfer(id)
    }

    private fun cancelTransfer(id: WindowId) {
        val pending = transfer?.takeIf { it.target.window == id || it.target.placement.slot.main == id } ?: return
        transfer = null
        val transitions = scene.shell.transitions
        if (transitions.transitionId == pending.transition)
            transitions.interrupt(pending.target.window, ShellPlanRejection.PRESENTATION_UNAVAILABLE)
    }

    fun retired(id: WindowId) { landings.remove(id); leases.remove(id)?.close() }

    fun groups(): Map<WindowId, ModelWindowGroup> {
        if (enabled.isEmpty()) return emptyMap()
        val byMain = attachments.entries.groupBy { it.value.slot.main }
        return buildMap {
            for (main in enabled.keys) {
                if (owner(main) != null) continue
                val pinned = scene.windows[main]?.pinned == true
                val members = byMain[main].orEmpty()
                if (members.isNotEmpty() || pinned)
                    put(main, ModelWindowGroup(main, members.mapTo(linkedSetOf<Any>(main)) { it.key }, pinned))
            }
        }
    }

    fun promoteOrder(id: WindowId): List<WindowId> {
        val main = owner(id) ?: id
        if (main == id && attachments.values.none { it.slot.main == main }) return listOf(id)
        return scene.occlusion.priority.snapshot().filterIsInstance<WindowId>().filter {
            it != id && it in scene.windows && (it == main || owner(it) == main)
        } + id
    }

    fun addBounds(window: ModelWindow, include: (ShellFrameRect) -> Unit) {
        for ((id, relation) in attachments) {
            if (relation.slot.main != window.id || userMinimized(id)) continue
            val child = scene.windows[id] ?: continue
            val geometry = child.geometry
            val relative = relation.slot.edge.pose(window.geometry, geometry, relation.relativeScale)
            val hw = geometry.widthM * relative.scale / 2f
            val hh = geometry.heightM * relative.scale / 2f
            val corners = listOf(Vector3(-hw, -hh, 0f), Vector3(-hw, hh, 0f),
                Vector3(hw, -hh, 0f), Vector3(hw, hh, 0f)).map { relative.position + relative.rotation.rotateVector(it) }
            include(ShellFrameRect(corners.minOf { it.x }, corners.minOf { it.y },
                corners.maxOf { it.x }, corners.maxOf { it.y }))
        }
    }

    fun beginMove(window: ModelWindow) {
        landings.remove(window.id)
        clearActivationFeedback()
        clearPreview()
        dragStart = window.id to window.shellPose()
    }

    /** Snap feedback shares the real title capture. Position is unprojected during a desktop drag. */
    fun updatePreview(window: ModelWindow, pose: ShellPose, shelfOwnsDrop: Boolean = false): Boolean {
        val target = if (shelfOwnsDrop) null else destination(window, pose)
        if (target == null) {
            clearPreview()
            return false
        }
        val (placement, landing) = target
        preview = Preview(window.id, placement)
        val geometry = window.geometry
        this.landing = ShellLandingTarget(landing, geometry.widthM, geometry.heightM,window.previewCornerRadiusM)
        return true
    }

    fun finish(window: ModelWindow, pose: ShellPose, cancelled: Boolean): Placement? {
        val candidate = preview?.takeIf { it.window == window.id }?.placement
        val guide=scene.onboarding
        val teachingDrag=guide.active && guide.page.snapLesson && guide.isDemo(window.id) && dragStart?.first==window.id
        var reason=if(cancelled)"cancelled" else "no_displayed_candidate"
        val resolved=if(!cancelled && (candidate!=null || teachingDrag))destination(window,pose) {reason=it} else null
        val accepted=candidate?.takeIf {resolved?.first?.slot==it.slot}
        if(teachingDrag) {
            if(resolved!=null)reason=if(accepted!=null)"accepted" else if(candidate==null)"release_without_displayed_candidate" else "candidate_changed"
            StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_snap_release",windowId=window.id.raw,
                fields=mapOf("page" to guide.page.name,"expected_edge" to (guide.snapTargetEdge?.name?:"none"),
                    "displayed_edge" to (candidate?.slot?.edge?.name?:"none"),"release_edge" to (resolved?.first?.slot?.edge?.name?:"none"),
                    "relation_edge" to (edge(window.id)?.name?:"none"),"source_alpha" to window.desktopAlpha.toString(),
                    "source_placed" to window.placed.toString(),"source_enabled" to window.root.enabledInHierarchy.toString(),"reason" to reason))
        }
        clearPreview()
        dragStart = null
        return accepted
    }

    fun transfer(window: ModelWindow, placement: Placement, transition: Long) {
        transfer = Transfer(Preview(window.id, placement), transition)
    }

    fun attach(window: ModelWindow, placement: Placement) {
        val main = scene.windows[placement.slot.main] ?: return
        if (!available(placement.slot, window.id) || window.managed || !shown(main)) return
        scene.windowFocus.environmentJoined(setOf(window.id))
        window.interruptMotion()
        if (revealedTitle == window.id) revealedTitle = null
        attachments[window.id] = placement
        if(scene.onboarding.active && scene.onboarding.page.snapLesson && scene.onboarding.isDemo(window.id))
            StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"onboarding_snap_attached",windowId=window.id.raw,
                fields=mapOf("page" to scene.onboarding.page.name,"edge" to placement.slot.edge.name))
        main.prop.relinquish(); window.prop.relinquish()
        beginLanding(window, main, placement)
        follow(window, main, placement)
        scene.shell.geometryChanged(main.id)
        if (scene.focused == window.id) scene.activate(window.id)
        scene.invalidateMasks()
    }

    private fun clearPreview() {
        if (preview == null) return
        preview = null
        landing = null
    }

    /** The original relation keeps the slot reserved until the release commits another slot. */
    fun finishMemberMove(window: ModelWindow, placement: Placement?) {
        if (placement != null && attachments[window.id]?.slot != placement.slot) {
            attach(window, placement)
        } else {
            val relation = attachments[window.id] ?: return
            window.interruptMotion()
            scene.windows[relation.slot.main]?.let { beginLanding(window, it, relation); follow(window, it, relation) }
        }
    }

    private fun destination(window: ModelWindow, pose: ShellPose, rejected: ((String)->Unit)?=null): Pair<Placement, ShellPose>? {
        fun reject(reason: String): Pair<Placement,ShellPose>? {rejected?.invoke(reason);return null}
        if(enabled.isEmpty())return reject("no_enabled_main")
        if(hasMembers(window.id))return reject("source_has_members")
        if(!shown(window))return reject("source_not_shown")
        if(!scene.windowFocus.canJoinEnvironment(window.id))return reject("source_focus_owned")
        if(!scene.smallContainerDragSource(window))return reject("source_not_independent")
        val eye=scene.smallContainerViewer()?:return reject("viewer_unavailable")
        val relation = attachments[window.id]
        val geometry = window.geometry
        val body = pose.compose(ShellPose(window.contentOffset)).position
        val start = dragStart?.takeIf { it.first == window.id }?.second ?: window.shellPose()
        var best: Pair<Placement, ShellPose>? = null
        var bestScore = Float.POSITIVE_INFINITY
        var eligibleSlot=false
        for (id in enabled.keys) {
            if (id == window.id || relation != null && relation.slot.main != id || owner(id) != null) continue
            val main = scene.windows[id]?.takeIf(::shown) ?: continue
            if (!scene.shell.isInteractive(id)) continue
            val base = main.shellPose()
            val reference = relation?.let { base.compose(it.slot.edge.pose(main.geometry, geometry, it.relativeScale)) } ?: start
            for (edge in ShellWindowSnapEdge.entries) {
                val slot = Slot(id, edge)
                if (!available(slot, window.id) || !scene.onboarding.snapCandidateAllowed(window.id,id,edge)) continue
                eligibleSlot=true
                val landing=landingPose(slot,relation,base,main.geometry,geometry,reference,eye)
                val score = shellWindowSnapScore(eye, body, landing, geometry.widthM, geometry.heightM) ?: continue
                if (score < bestScore) {
                    val placement = relation?.takeIf { it.slot == slot } ?: Placement(slot, landing.scale / base.scale)
                    best = placement to landing
                    bestScore = score
                }
            }
        }
        if(best==null)rejected?.invoke(if(eligibleSlot)"body_projection_outside_target" else "no_eligible_slot")
        return best
    }

    fun lessonTargets(mainId: WindowId,childId: WindowId): Map<ShellWindowSnapEdge,ShellLandingTarget> {
        val main=scene.windows[mainId]?.takeIf {it.placed}?:return emptyMap()
        val child=scene.windows[childId]?.takeIf {it.placed}?:return emptyMap()
        val eye=scene.smallContainerViewer()?:return emptyMap()
        val base=main.shellPose()
        val geometry=child.geometry
        val relation=attachments[childId]
        val reference=relation?.let {base.compose(it.slot.edge.pose(main.geometry,geometry,it.relativeScale))}
            ?:dragStart?.takeIf {it.first==childId}?.second ?: child.shellPose()
        return ShellWindowSnapEdge.entries.mapNotNull {edge ->
            val slot=Slot(mainId,edge)
            if(!available(slot,childId))null else {
                val pose=landingPose(slot,relation,base,main.geometry,geometry,reference,eye)
                edge to ShellLandingTarget(pose,geometry.widthM,geometry.heightM,child.previewCornerRadiusM)
            }
        }.toMap()
    }

    private fun landingPose(slot: Slot,relation: Placement?,base: ShellPose,main: ModelGeometry,
        child: ModelGeometry,reference: ShellPose,eye: Vector3): ShellPose =
        if(relation?.slot==slot)reference else slot.edge.compensatedPose(base,main,child,reference,eye)

    private fun available(slot: Slot, window: WindowId) =
        enabled(slot.main) && canReceive(slot.main) &&
            shellSnapSlotAvailable(window, attachments.entries.firstOrNull { it.value.slot == slot }?.key)
    private fun shown(window: ModelWindow) = window.placed && !window.minimized && window.root.enabledInHierarchy && window.desktopAlpha > .001f
    private fun userMinimized(id: WindowId) =
        scene.host.workspace.metadata.get(id, ShellMetadata.windowOptions)?.minimized == true

    private fun beginLanding(child: ModelWindow, main: ModelWindow, relation: Placement) {
        val goal = main.shellPose().compose(relation.slot.edge.pose(main.geometry, child.geometry, relation.relativeScale))
        landings[child.id] = ShellSnapMotion().apply { begin(child.shellPose(), goal, scene.frameTimeNanos) }
    }

    private fun follow(child: ModelWindow, main: ModelWindow, relation: Placement) {
        if (child.manipulating || child.minimized || !child.placed) return
        val goal = main.shellPose().compose(relation.slot.edge.pose(main.geometry, child.geometry, relation.relativeScale))
        val reduced = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val pose = landings[child.id]?.let { track ->
            track.sample(goal, scene.frameTimeNanos, reduced).also { if (!track.running) landings.remove(child.id) }
        } ?: goal
        if (child.shellPose() == pose && child.desktopAlpha == main.desktopAlpha) return
        val lease = leases[child.id]?.takeIf { it.valid }
            ?: scene.scheduler.acquire(child.poseTarget, ShellPoseDriver.ACCESSORY)?.also { leases[child.id] = it }
            ?: return
        scene.scheduler.presentDirect(lease, pose.position, pose.rotation, pose.scale, main.desktopAlpha)
    }

    /** A newly enabled main advertises its empty slots without creating a drag candidate. */
    private fun tickActivationFeedback() {
        val id=activationOwner ?: return
        val main=scene.windows[id]?.takeIf(::shown)
        val reduced=(scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val alpha=snapEnablePreviewAlpha(scene.frameTimeNanos-activationStarted,reduced)
        if(main==null || !enabled(id) || scene.onboarding.active || scene.windowExit.running(id) || alpha==0f &&
            scene.frameTimeNanos-activationStarted>=SNAP_ENABLE_PREVIEW_DURATION_NS) {
            clearActivationFeedback()
            return
        }
        val base=main.shellPose()
        val geometry=main.geometry
        val eye=scene.smallContainerViewer() ?: return
        for(edge in ShellWindowSnapEdge.entries) {
            val slot=Slot(id,edge)
            if(available(slot,id)) {
                val pose=landingPose(slot,null,base,geometry,geometry,base,eye)
                val target=ShellLandingTarget(pose,geometry.widthM,geometry.heightM,main.previewCornerRadiusM)
                activationPreviews.getOrPut(edge) {ShellLandingPreview(scene)}.showVisual(target,alpha)
            } else activationPreviews[edge]?.showVisual(null,0f)
        }
    }

    fun clearActivationFeedback() {
        activationOwner=null
        activationPreviews.values.forEach {it.close()}
        activationPreviews.clear()
    }

    fun tick() {
        tickActivationFeedback()
        transfer?.let { pending ->
            val transitions = scene.shell.transitions
            val child = scene.windows[pending.target.window]
            val main = scene.windows[pending.target.placement.slot.main]
            if (child == null || transitions.transitionId != pending.transition || transitions.phase == ShellTransitionPhase.FAILED) {
                transfer = null
            } else if (main == null || !shown(main)) {
                cancelTransfer(pending.target.placement.slot.main)
            } else if (!child.managed && !transitions.preparing(child.id)) {
                transfer = null
                attach(child, pending.target.placement)
            }
        }
        for ((id, relation) in attachments) {
            // The exit or desktop minimize owns the child pose until it is hidden.
            if (scene.windowExit.running(id) || scene.windowExit.closing(relation.slot.main)) {
                landings.remove(id)
                leases.remove(id)?.close()
                continue
            }
            val main = scene.windows[relation.slot.main]?.takeIf(::shown)
            if (main == null) {
                landings.remove(id)
                if (hiddenWithOwner.add(id)) scene.shell.setDerivedHidden(id, true)
                leases.remove(id)?.close()
                scene.windows[id]?.takeUnless { it.minimized }?.let { child ->
                    if (scene.focused == id) scene.activate(null)
                    child.minimize(true)
                }
                continue
            }
            if (hiddenWithOwner.remove(id)) {
                scene.shell.setDerivedHidden(id, false)
                if (!userMinimized(id)) scene.shell.restoreFollower(id)
            }
            if (!userMinimized(id)) scene.windows[id]?.let { follow(it, main, relation) }
        }
    }

    override fun close() {
        clearActivationFeedback()
        clearPreview()
        dragStart = null
        landings.clear()
        leases.values.forEach(ShellPoseLease::close)
        attachments.clear()
        enabled.clear()
    }
}


/** Intersect the viewing ray with the folded panel. The same ray can pass through any window depth. */
internal fun shellWindowSnapScore(eye: Vector3, body: Vector3, landing: ShellPose,
    width: Float, height: Float): Float? {
    val hit = shellWindowSnapProjection(eye, body, landing) ?: return null
    val u = hit.x / width
    val v = hit.y / height
    if (u !in -0.5f..0.5f || v !in -0.5f..0.5f) return null
    return u * u + v * v
}

internal fun shellWindowSnapProjection(eye: Vector3, point: Vector3, landing: ShellPose): Vector3? {
    val origin = landing.relative(ShellPose(eye)).position
    val direction = landing.relative(ShellPose(point)).position - origin
    val t = -origin.z / direction.z
    if (!t.isFinite() || t <= 0f) return null
    return origin + direction * t
}

internal fun shellSnapSlotAvailable(window: WindowId, occupant: WindowId?): Boolean =
    occupant == null || occupant == window


internal const val SNAP_ENABLE_PREVIEW_DURATION_NS=1_800_000_000L
/** Quick appearance, enough time to see the three positions, then a soft long fade. */
internal fun snapEnablePreviewAlpha(elapsed:Long,reduced:Boolean):Float {
    if(elapsed>=SNAP_ENABLE_PREVIEW_DURATION_NS)return 0f
    if(reduced)return .9f
    fun smooth(t:Float)=t*t*(3f-2f*t)
    return when {
        elapsed<140_000_000L -> smooth((elapsed/140_000_000f).coerceIn(0f,1f))*.9f
        elapsed<900_000_000L -> .9f
        else -> .9f*(1f-smooth(((elapsed-900_000_000L)/900_000_000f).coerceIn(0f,1f)))
    }
}
