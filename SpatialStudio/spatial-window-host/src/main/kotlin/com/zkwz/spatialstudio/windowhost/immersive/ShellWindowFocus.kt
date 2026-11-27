package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId

internal const val WINDOW_FOCUS_SHELF_KEY = "window-focus-shelf"
internal const val WINDOW_FOCUS_SHELF_WIDTH_DP = 56
internal const val WINDOW_FOCUS_SHELF_HEIGHT_DP = 224
internal const val WINDOW_FOCUS_SHELF_WIDTH_M = .108f
internal const val WINDOW_FOCUS_SHELF_HEIGHT_M =
    WINDOW_FOCUS_SHELF_WIDTH_M * WINDOW_FOCUS_SHELF_HEIGHT_DP / WINDOW_FOCUS_SHELF_WIDTH_DP
private const val WINDOW_FOCUS_SHELF_GAP_M = .025f
private const val WINDOW_FOCUS_HANDLE_MARGIN_M = .022f
private const val FOCUS_SWITCH_DURATION_NS = 360_000_000L

internal fun windowFocusShelfOffset(windowWidth: Float): Vector3 =
    Vector3(-windowWidth / 2f - WINDOW_FOCUS_SHELF_GAP_M - WINDOW_FOCUS_SHELF_WIDTH_M / 2f, 0f, .015f)

internal data class WindowFocusSize(val width: Float, val height: Float)

internal data class FocusSwitchFrame(val pose: ShellPose, val alpha: Float)

internal fun focusSwitchFrame(
    anchor: ShellPose, progress: Float, panelHeight: Float, windowHeight: Float, entering: Boolean,
): FocusSwitchFrame {
    val travel = (panelHeight + windowHeight) / 2f
    val remaining = 1f - progress
    val offsetY = if (entering) -travel * remaining else travel * progress
    val depth = -panelHeight * if (entering) .52f * remaining else .40f * progress
    val pitch = if (entering) -52f * remaining else -42f * progress
    val alpha = if (entering) 1f - remaining * remaining else 1f - progress * progress
    val local = ShellPose(Vector3(0f, offsetY, depth), EulerAngles(pitch, 0f, 0f).toQuat())
    return FocusSwitchFrame(anchor.compose(local), alpha)
}

internal fun focusShelfSnapScore(
    eye: Vector3, body: Vector3, handle: Pair<Vector3, Vector3>?, target: ShellLandingTarget,
): Float? {
    val bodyScore = shellWindowSnapScore(eye, body, target.pose, target.widthM, target.heightM)
    if (handle == null) return bodyScore
    val left = shellWindowSnapProjection(eye, handle.first, target.pose) ?: return bodyScore
    val right = shellWindowSnapProjection(eye, handle.second, target.pose) ?: return bodyScore
    val u = left.x / target.widthM
    val v = left.y / target.heightM
    val du = (right.x - left.x) / target.widthM
    val dv = (right.y - left.y) / target.heightM
    var start = 0f
    var end = 1f
    fun clip(value: Float, delta: Float, span: Float): Boolean {
        val edge = .5f + WINDOW_FOCUS_HANDLE_MARGIN_M / span
        if (delta == 0f) return value in -edge..edge
        val a = (-edge - value) / delta
        val b = (edge - value) / delta
        start = maxOf(start, minOf(a, b))
        end = minOf(end, maxOf(a, b))
        return start <= end
    }
    if (!clip(u, du, target.widthM) || !clip(v, dv, target.heightM)) return bodyScore
    val lengthSquared = du * du + dv * dv
    val nearest = if (lengthSquared == 0f) start else (-(u * du + v * dv) / lengthSquared).coerceIn(start, end)
    val x = u + du * nearest
    val y = v + dv * nearest
    val handleScore = x * x + y * y
    return bodyScore?.let { minOf(it, handleScore) } ?: handleScore
}

/** Group-local extents change only when a member's size or membership changes. */
internal class WindowFocusLayout {
    private data class Member(val size: WindowFocusSize, val scale: Float)

    private val members = mutableMapOf<WindowId, Member>()
    var bounds by mutableStateOf(WindowFocusSize(0f, 0f))
        private set

    fun put(id: WindowId, width: Float, height: Float, scale: Float) {
        val w = width * scale
        val h = height * scale
        val previous = members[id]
        if (previous?.scale == scale && previous.size.width == w && previous.size.height == h) return
        members[id] = Member(WindowFocusSize(w, h), scale)
        updateBounds()
    }

    fun remove(id: WindowId) {
        if (members.remove(id) != null) updateBounds()
    }

    fun scale(id: WindowId): Float = members.getValue(id).scale
    fun size(id: WindowId): WindowFocusSize = members.getValue(id).size

    fun groupPose(id: WindowId, pose: ShellPose): ShellPose = pose.copy(scale = pose.scale / scale(id))

    fun memberPose(id: WindowId, pose: ShellPose): ShellPose = pose.copy(scale = pose.scale * scale(id))

    fun shelf(pose: ShellPose): ShellLandingTarget =
        ShellLandingTarget(pose.compose(ShellPose(windowFocusShelfOffset(bounds.width))),
            WINDOW_FOCUS_SHELF_WIDTH_M, WINDOW_FOCUS_SHELF_HEIGHT_M)

    private fun updateBounds() {
        bounds = WindowFocusSize(members.values.maxOfOrNull { it.size.width } ?: 0f,
            members.values.maxOfOrNull { it.size.height } ?: 0f)
    }
}

/** The selected window and the user's icon order change independently. */
internal class WindowFocusOrder(initial: WindowId) {
    private val members = mutableStateListOf(initial)
    private val minimized = mutableStateMapOf<WindowId, Unit>()
    val windows: List<WindowId> by derivedStateOf { members.filterNot { it in minimized } }
    val size get() = members.size
    var main by mutableStateOf(initial)
        private set

    fun add(id: WindowId) { members.add(0, id) }
    fun remove(id: WindowId) {
        members.remove(id)
        minimized.remove(id)
    }
    operator fun contains(id: WindowId): Boolean = id in members
    fun isMinimized(id: WindowId): Boolean = id in minimized
    fun minimize(id: WindowId) { minimized[id] = Unit }
    fun restore(id: WindowId) { minimized.remove(id) }
    fun select(id: WindowId) { main = id }

    fun successor(id: WindowId): WindowId? {
        val visible = windows
        val index = visible.indexOf(id)
        if (index < 0) return null
        return visible.getOrNull(index + 1) ?: visible.getOrNull(index - 1)
    }

    fun reorder(id: WindowId, destination: Int) {
        val visible = windows
        val index = visible.indexOf(id)
        if (index < 0 || index == destination) return
        val reordered = visible.toMutableList()
        reordered.removeAt(index)
        reordered.add(destination.coerceIn(0, reordered.size), id)
        val visibleSlots = members.indices.filter { members[it] !in minimized }
        visibleSlots.forEachIndexed { row, slot -> members[slot] = reordered[row] }
    }
}

/** Stage-owned relation. Windows retain their logical IDs as they rotate through the main position. */
internal class ShellWindowFocus(private val scene: ImmersiveScene) : AutoCloseable {
    internal class Group(initial: ModelWindow, val shelfAnchor: Entity) : ModelPanelOwnerKey {
        val order = WindowFocusOrder(initial.id)
        val main get() = order.main
        override val windowOwner get() = main
        var pinned = initial.pinned
        var placedFrame: ShellPose? = null
        var placedWidth = 0f
        val originals = mutableMapOf(initial.id to Original(initial.shellPose(), initial.pinned))
        val layout = WindowFocusLayout().also {
            it.put(initial.id, initial.geometry.widthM, initial.geometry.heightM, 1f)
        }
    }

    internal data class Original(val pose: ShellPose, val pinned: Boolean)
    internal data class Drop(val group: Group, val source: WindowId, val original: ShellPose)
    private data class Transfer(val drop: Drop, val transition: Long)
    private data class DebugInsertion(val group: Group, val deadline: Long)

    private val groups = mutableStateListOf<Group>()
    val shelfGroups: List<Group> get() = groups
    private val pendingDebugWindows = LinkedHashMap<WindowId, DebugInsertion>()
    private var dragStart by mutableStateOf<Pair<WindowId, ShellPose>?>(null)
    private var preview: Drop? = null
    private var transfer: Transfer? = null
    private val switches = mutableStateMapOf<WindowId, MainSwitch>()
    var landing: ShellLandingTarget? = null
        private set

    fun mainGroup(id: WindowId): Group? = groups.firstOrNull { it.main == id }
    private fun memberGroup(id: WindowId): Group? = groups.firstOrNull { id in it.order }
    private fun storedGroup(id: WindowId): Group? = groups.firstOrNull { it.main != id && id in it.order.windows }
    fun stored(id: WindowId): Boolean = storedGroup(id) != null
    fun contains(id: WindowId): Boolean = memberGroup(id) != null
    fun prepareExit(id: WindowId) = cancelSwitch(id)

    fun debugTarget(): Group? {
        val visible = groups.filter { group -> scene.windows[group.main]?.let(::shown) == true }
        return visible.firstOrNull { it.main == scene.focused }
            ?: scene.inputOrderSnapshot().asReversed().firstNotNullOfOrNull { id -> visible.firstOrNull { it.main == id } }
            ?: visible.lastOrNull()
    }

    fun expectDebugWindow(id: WindowId, group: Group) {
        pendingDebugWindows[id] = DebugInsertion(group, scene.frameTimeNanos + CONTENT_TIMEOUT_NANOS)
    }

    fun preparingDebugWindow(id: WindowId): Boolean = id in pendingDebugWindows

    fun canJoinEnvironment(id: WindowId): Boolean =
        memberGroup(id)?.let { it.main == id && it.order.size == 1 && !it.order.isMinimized(id) } ?: true

    fun toggle(window: ModelWindow) {
        val group = mainGroup(window.id)
        if (group != null) disable(group)
        else if (!window.managed && scene.windowSnap.canJoinEnvironment(window.id)) {
            scene.windowSnap.environmentJoined(setOf(window.id))
            val anchor = Entity().also {
                scene.owner.addChild(it)
                it.components.set(TransformComponent())
            }
            val focusGroup = Group(window, anchor)
            placeShelf(focusGroup, window)
            groups += focusGroup
        }
    }

    fun environmentJoined(members: Set<WindowId>) {
        groups.filter { it.main in members }.forEach(::disable)
    }

    fun setPinned(window: ModelWindow, pinned: Boolean): Boolean {
        val group = mainGroup(window.id) ?: return false
        group.pinned = pinned
        window.updatePinned(pinned)
        return true
    }

    fun beginMove(window: ModelWindow) { dragStart = window.id to window.shellPose() }
    fun moving(group: Group): Boolean = dragStart?.first == group.main
    fun switching(id: WindowId): Boolean = switches[id]?.animating == true || switches.values.any { it.incoming.window.id == id }
    fun restoring(id: WindowId): Boolean = switches.values.any { it.restoring && it.incoming.window.id == id }
    fun switchingGroups(): Collection<ModelWindowGroup> = switches.values.map { it.layers }

    fun geometryChanged(id: WindowId) {
        val group = memberGroup(id) ?: return
        scene.windows[id]?.let { updateDimensions(group, it) }
    }

    private fun updateDimensions(group: Group, window: ModelWindow) =
        group.layout.put(window.id, window.geometry.widthM, window.geometry.heightM, group.layout.scale(window.id))

    fun rightAnchor(window: ModelWindow): ShellPose? = mainGroup(window.id)?.layout?.let {
        ShellPose(Vector3(it.bounds.width / it.scale(window.id) / 2f, 0f, 0f))
    }

    fun updatePreview(window: ModelWindow, pose: ShellPose): Boolean {
        val destination = destination(window, pose)
        if (destination == null) {
            clearLanding()
            return false
        }
        preview = destination.first
        landing = destination.second
        return true
    }

    fun finish(window: ModelWindow, pose: ShellPose, cancelled: Boolean): Drop? {
        val recorded = preview?.takeIf { it.source == window.id }
        val drop = if (cancelled || recorded == null) null
            else recorded.takeIf { destination(window, pose)?.first?.group === it.group }
        clearLanding()
        dragStart = null
        return drop
    }

    fun transfer(drop: Drop, transition: Long) { transfer = Transfer(drop, transition) }

    private fun clearLanding() {
        preview = null
        landing = null
    }

    private fun shown(window: ModelWindow): Boolean = window.placed && !window.minimized &&
        window.root.enabled && window.desktopAlpha > .001f

    private fun contentPrepared(window: ModelWindow): Boolean = window.currentContentPrepared &&
        (window.hostContent == null || scene.bodyRaster(window.id)?.framePrepared == true)

    private fun destination(window: ModelWindow, pose: ShellPose): Pair<Drop, ShellLandingTarget>? {
        if (groups.isEmpty() || !shown(window) || window.adjustingTitleDepth || window.finishingTitleDepth ||
            !scene.canJoinEnvironment(window.id) || !scene.smallContainerDragSource(window)) return null
        val eye = scene.smallContainerViewer() ?: return null
        val body = pose.compose(ShellPose(window.contentOffset)).position
        val handle = window.frame.dragHandleSpan(pose)
        val original = dragStart?.takeIf { it.first == window.id }?.second ?: window.shellPose()
        return groups.asSequence().filter { it.main != window.id && it.main !in switches }.mapNotNull { group ->
            val main = scene.windows[group.main]?.takeIf(::shown) ?: return@mapNotNull null
            if (!scene.shell.isInteractive(main.id)) return@mapNotNull null
            val target = group.layout.shelf(group.layout.groupPose(main.id, main.shellPose()))
            val score = focusShelfSnapScore(eye, body, handle, target)
                ?: return@mapNotNull null
            Triple(score, Drop(group, window.id, original), target)
        }.minByOrNull { it.first }?.let { it.second to it.third }
    }

    private fun placeShelf(group: Group, main: ModelWindow) {
        updateDimensions(group, main)
        val frame = switches[main.id]?.anchor ?: group.layout.groupPose(main.id, main.shellPose())
        val width = group.layout.bounds.width
        if (group.placedFrame == frame && group.placedWidth == width) return
        group.placedFrame = frame
        group.placedWidth = width
        val pose = group.layout.shelf(frame).pose
        scene.setPanelTransform(group.shelfAnchor, pose.position, Vector3(pose.scale), pose.rotation)
    }

    fun store(drop: Drop) {
        val group = drop.group
        val window = scene.windows[drop.source] ?: return
        if (group !in groups || group.main in switches || window.managed || !shown(window) || window.dragging ||
            !scene.canJoinEnvironment(window.id)) return
        val main = scene.windows[group.main]?.takeIf(::shown) ?: return
        val original = Original(drop.original, window.pinned)
        mainGroup(window.id)?.let(::disable)
        scene.windowSnap.environmentJoined(setOf(window.id))
        addMember(group, main, window, original)
    }

    private fun addMember(group: Group, main: ModelWindow, window: ModelWindow, original: Original) {
        val groupScale = group.layout.groupPose(main.id, main.shellPose()).scale
        group.layout.put(window.id, window.geometry.widthM, window.geometry.heightM, original.pose.scale / groupScale)
        group.originals[window.id] = original
        group.order.add(window.id)
        hide(window)
        if (scene.focused == window.id) scene.activate(group.main)
    }

    fun select(id: WindowId): Boolean {
        val previousGroup = memberGroup(id) ?: return false
        if (scene.windowExit.running(previousGroup.main)) {
            scene.windowExit.finish(previousGroup.main)
            if (previousGroup.main == id && previousGroup in groups) return true
        }
        val group = storedGroup(id) ?: return false
        val main = scene.windows[group.main] ?: return false
        val next = scene.windows[id] ?: return false
        return startSwitch(group, main, next, restoring = false)
    }

    private fun startSwitch(group: Group, main: ModelWindow, next: ModelWindow, restoring: Boolean): Boolean {
        if (!shown(main)) return false
        val previous = switches[main.id]
        if (previous?.incoming?.window?.id == next.id) return true
        if (previous?.animating == true) return false
        switches.remove(main.id)?.cancel()
        val incomingLease = scene.scheduler.acquire(next.poseTarget, ShellPoseDriver.DESKTOP) ?: return false
        scene.releaseInput(main)
        main.interruptMotion()
        val outgoingLease = scene.scheduler.acquire(main.poseTarget, ShellPoseDriver.DESKTOP)
        if (outgoingLease == null) {
            incomingLease.close()
            return false
        }
        geometryChanged(main.id)
        geometryChanged(next.id)
        val swap = MainSwitch(group, SwitchWindow(main, outgoingLease), SwitchWindow(next, incomingLease), restoring)
        switches[main.id] = swap
        swap.prepare()
        scene.invalidateMasks()
        return true
    }

    private fun hide(window: ModelWindow) {
        window.interruptMotion()
        scene.shell.setDerivedHidden(window.id, true)
        window.minimize(true)
    }

    private fun setMinimizedOption(id: WindowId, minimized: Boolean): Boolean {
        val metadata = scene.host.workspace.metadata
        val options = metadata.get(id, ShellMetadata.windowOptions) ?: ShellWindowOptions()
        return metadata.commit(metadata.revision, listOf(
            WindowMetadataMutation.Put(id, ShellMetadata.windowOptions, options.copy(minimized = minimized))))
    }

    fun minimize(id: WindowId): Boolean? {
        val group = memberGroup(id) ?: return null
        if (scene.windowExit.running(id)) return true
        if (group.order.isMinimized(id)) {
            cancelSwitch(id)
            return true
        }
        val window = scene.windows[id] ?: return false
        if (!setMinimizedOption(id, true)) return false
        cancelSwitch(id)
        val main = group.main == id
        if (main) placeShelf(group, window)
        scene.windowExit.start(window, minimizing = true) { restoreFocus ->
            finishMinimize(group, window, restoreFocus)
        }
        return true
    }

    private fun finishMinimize(group: Group, window: ModelWindow, restoreFocus: Boolean) {
        val id = window.id
        val successor = if (group.main == id) group.order.successor(id) else null
        group.order.minimize(id)
        hide(window)
        scene.scheduler.setAlpha(window.poseTarget, 1f)
        scene.shell.setDerivedHidden(id, false)
        // A later free-window restore uses this member's own pose if its group has since ended.
        val original = group.originals.getValue(id)
        window.updatePinned(original.pinned)
        if (window.presentImmediate(original.pose)) scene.shell.adoptPose(id)
        val next = promoteSuccessor(group, successor)
        if (scene.focused == id || restoreFocus) scene.activate(next)
        scene.invalidateMasks()
    }

    fun restoreMember(id: WindowId): Boolean? {
        scene.windowExit.finish(id)
        val group = memberGroup(id) ?: return null
        if (!group.order.isMinimized(id)) return if (group.main == id) null else select(id)
        val window = scene.windows[id] ?: run {
            if (!scene.host.recreateImmersiveEndpoint(id)) return false
            scene.windows[id] ?: return false
        }
        val main = scene.windows[group.main]
        if (group.order.windows.isNotEmpty()) return main?.let { startSwitch(group, it, window, restoring = true) } ?: false

        val frame = group.placedFrame ?: return false
        geometryChanged(id)
        if (!window.presentImmediate(group.layout.memberPose(id, frame)) || !setMinimizedOption(id, false)) return false
        group.order.restore(id)
        showMain(group, window)
        scene.activate(id)
        return true
    }

    private fun promoteSuccessor(group: Group, successor: WindowId?): WindowId? {
        val window = successor?.let(scene.windows::get) ?: return null
        val frame = group.placedFrame ?: return null
        if (!window.presentImmediate(group.layout.memberPose(window.id, frame))) return null
        showMain(group, window)
        return window.id
    }

    private fun showMain(group: Group, window: ModelWindow) {
        group.order.select(window.id)
        window.updatePinned(group.pinned)
        scene.shell.setDerivedHidden(window.id, false)
        window.minimize(false)
        window.adoptDistanceBaseline()
        placeShelf(group, window)
    }

    private fun insertPreparedDebugWindows() {
        if (pendingDebugWindows.isEmpty()) return
        val records = scene.host.registry.windows.value
        val pending = pendingDebugWindows.iterator()
        while (pending.hasNext()) {
            val (id, insertion) = pending.next()
            val state = records[id]?.state
            if (state == null || state == WindowState.CLOSING || state == WindowState.CLOSED) {
                pending.remove()
                continue
            }
            val group = insertion.group
            val main = scene.windows[group.main]
            val switching = group.main in switches
            val expired = scene.frameTimeNanos > insertion.deadline
            val window = scene.windows[id]
            if (group !in groups || main == null || main.minimized || expired) {
                pending.remove()
                if (window != null) {
                    scene.scheduler.setAlpha(window.poseTarget, 1f)
                    if (expired) logPreparationFailure(window, "focus_debug_insertion", "frame_timeout")
                }
            } else if (!switching && window != null && contentPrepared(window)) {
                pending.remove()
                addMember(group, main, window, Original(window.shellPose(), window.pinned))
                scene.scheduler.setAlpha(window.poseTarget, 1f)
            }
        }
    }

    fun tick() {
        insertPreparedDebugWindows()
        transfer?.let { pending ->
            val transitions = scene.shell.transitions
            val drop = pending.drop
            val child = scene.windows[drop.source]
            if (child == null || transitions.transitionId != pending.transition ||
                transitions.phase == ShellTransitionPhase.FAILED || drop.group !in groups) transfer = null
            else if (scene.windows[drop.group.main]?.let(::shown) != true) cancelTransfer(drop.group)
            else if (!child.managed && !transitions.preparing(child.id)) {
                transfer = null
                store(drop)
            }
        }
        val active = switches.iterator()
        while (active.hasNext()) {
            val (_, switch) = active.next()
            if (!switch.valid) {
                active.remove()
                switch.cancel()
            } else when (switch.tick()) {
                SwitchUpdate.RUNNING -> Unit
                SwitchUpdate.COMPLETED -> {
                    active.remove()
                    switch.commit()
                }
                SwitchUpdate.FAILED -> {
                    active.remove()
                    switch.cancel()
                }
            }
        }
        for (group in groups) {
            val main = scene.windows[group.main]?.takeIf { it.id in switches || shown(it) }
            group.shelfAnchor.enabled = main != null
            if (main != null && !scene.windowExit.running(main.id)) placeShelf(group, main)
        }
    }

    private fun cancelSwitch(id: WindowId) {
        val previousMain = switches.entries.firstOrNull { it.key == id || it.value.incoming.window.id == id }?.key
        previousMain?.let { switches.remove(it)?.cancel() }
    }

    fun removed(id: WindowId): WindowId? {
        pendingDebugWindows.remove(id)
        cancelSwitch(id)
        if (preview?.source == id) clearLanding()
        val group = memberGroup(id) ?: return null
        val main = group.main == id
        val successor = if (main) group.order.successor(id) else null
        if (main) scene.windows[id]?.takeUnless { it.minimized }?.let { placeShelf(group, it) }
        group.order.remove(id)
        group.layout.remove(id)
        group.originals.remove(id)
        if (!main) return null
        if (successor == null) disable(group, closingMain = true)
        return promoteSuccessor(group, successor)
    }

    private fun disable(group: Group, closingMain: Boolean = false) {
        if (preview?.group === group) clearLanding()
        cancelTransfer(group)
        switches.remove(group.main)?.cancel()
        groups.remove(group)
        group.shelfAnchor.enabled = false
        for (id in group.order.windows) {
            if (id == group.main) continue
            val window = scene.windows[id] ?: continue
            val original = group.originals.getValue(id)
            window.presentImmediate(original.pose)
            window.updatePinned(original.pinned)
            scene.shell.setDerivedHidden(id, false)
            window.minimize(false)
            scene.shell.adoptPose(id)
        }
        if (!closingMain) scene.windows[group.main]?.let { window ->
            window.updatePinned(group.pinned)
            scene.shell.adoptPose(window.id)
        }
        scene.retireFocusShelf(group)
    }

    private fun cancelTransfer(group: Group) {
        val pending = transfer?.takeIf { it.drop.group === group } ?: return
        transfer = null
        val transitions = scene.shell.transitions
        if (transitions.transitionId == pending.transition)
            transitions.interrupt(pending.drop.source, ShellPlanRejection.PRESENTATION_UNAVAILABLE)
    }

    fun pause() {
        clearLanding()
        dragStart = null
        switches.values.forEach(MainSwitch::cancel)
        switches.clear()
    }

    override fun close() {
        pause()
        pendingDebugWindows.clear()
        groups.forEach(scene::retireFocusShelf)
        groups.clear()
    }

    private inner class SwitchWindow(val window: ModelWindow, private val lease: ShellPoseLease) : AutoCloseable {
        val initialPose = window.shellPose()
        private val initialAlpha = window.desktopAlpha
        val valid get() = lease.valid && scene.windows[window.id] === window && !window.minimized

        fun present(pose: ShellPose, alpha: Float) {
            scene.scheduler.presentDirect(lease, pose.position, pose.rotation, pose.scale, initialAlpha * alpha)
        }

        fun restore() = present(initialPose, 1f)
        override fun close() = lease.close()
    }

    private enum class SwitchUpdate { RUNNING, COMPLETED, FAILED }

    private fun logPreparationFailure(window: ModelWindow, event: String, reason: String) {
        val raster = scene.bodyRaster(window.id)
        StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, event,
            windowId = window.id.raw, result = "cancelled", fields = window.preparationDiagnostics() + mapOf(
                "reason" to reason, "host_draw_width" to window.hostDrawWidth.toString(),
                "host_draw_height" to window.hostDrawHeight.toString(),
                "host_raster_committed" to (raster?.contentFrameCommitted == true).toString(),
                "host_raster_prepared" to (raster?.framePrepared == true).toString()))
    }

    private inner class MainSwitch(
        private val group: Group, private val outgoing: SwitchWindow, val incoming: SwitchWindow,
        val restoring: Boolean,
    ) {
        private val old = outgoing.window
        private val next = incoming.window
        val anchor = group.layout.groupPose(old.id, outgoing.initialPose)
        val layers = ModelWindowGroup(old.id, setOf(old.id, next.id), group.pinned)
        val valid get() = outgoing.valid && incoming.valid
        var animating = false
            private set
        private val prepareDeadline = scene.frameTimeNanos + CONTENT_TIMEOUT_NANOS
        private val panelHeight = group.layout.bounds.height
        private val motion = ShellPreviewFade(FOCUS_SWITCH_DURATION_NS)
        private val preferences get() = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences

        fun prepare() {
            incoming.present(group.layout.memberPose(next.id, anchor), 0f)
            next.updatePinned(group.pinned)
            next.minimize(false)
            scene.bodyRaster(next.id)?.requestFrame()
        }

        fun tick(): SwitchUpdate {
            if (!contentPrepared(next)) {
                val reason = when {
                    next.resizePhase == ModelResizeMotion.Phase.FAILED -> "producer_failed"
                    animating -> "frame_replaced"
                    scene.frameTimeNanos > prepareDeadline -> "frame_timeout"
                    else -> return SwitchUpdate.RUNNING
                }
                logPreparationFailure(next, "focus_window_switch", reason)
                return SwitchUpdate.FAILED
            }
            if (!animating) {
                animating = true
                scene.releaseInput(old)
            }
            val reduced = preferences.reducedMotion
            motion.target(true, scene.frameTimeNanos, reduced)
            val progress = motion.value
            if (!reduced) present(outgoing, progress, entering = false)
            present(incoming, progress, entering = true)
            return if (progress == 1f) SwitchUpdate.COMPLETED else SwitchUpdate.RUNNING
        }

        private fun present(endpoint: SwitchWindow, progress: Float, entering: Boolean) {
            val id = endpoint.window.id
            val (frame, alpha) = focusSwitchFrame(anchor, progress, panelHeight, group.layout.size(id).height, entering)
            endpoint.present(group.layout.memberPose(id, frame), alpha)
        }

        fun commit() {
            if (restoring && !setMinimizedOption(next.id, false)) {
                cancel()
                return
            }
            if (restoring) group.order.restore(next.id)
            hide(old)
            outgoing.restore()
            old.updatePinned(group.originals.getValue(old.id).pinned)
            showMain(group, next)
            outgoing.close()
            incoming.close()
            scene.invalidateMasks()
            if (restoring || scene.focused == old.id) scene.activate(next.id)
        }

        fun cancel() {
            next.minimize(true)
            incoming.restore()
            next.updatePinned(group.originals.getValue(next.id).pinned)
            outgoing.restore()
            outgoing.close()
            incoming.close()
            scene.invalidateMasks()
        }
    }
}
