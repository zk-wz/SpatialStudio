package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The single bounded face maps horizontal wheel/touchpad to windows and vertical to workspaces/tasks. */
internal fun shellRegionScrollAction(delta: PointerAxisDelta): DesktopAction {
    val horizontal = abs(delta.horizontal) >= abs(delta.vertical)
    val forward = (if (horizontal) delta.horizontal else delta.vertical) >= 0f
    return shellRegionScrollStepAction(horizontal, forward)
}

internal fun shellRegionScrollStepAction(horizontal: Boolean, forward: Boolean): DesktopAction = when {
    horizontal && forward -> DesktopAction.NEXT_WINDOW
    horizontal -> DesktopAction.PREVIOUS_WINDOW
    forward -> DesktopAction.NEXT_CONTEXT
    else -> DesktopAction.PREVIOUS_CONTEXT
}

/** Only the recorded navigation band of an active region routes a non-zero axis to a desktop step. */
internal fun shellRegionScrollAccepted(active: Boolean, inBand: Boolean, delta: PointerAxisDelta): Boolean =
    active && inBand && (delta.horizontal != 0f || delta.vertical != 0f)

/**
 * Finger scrolling needs real distance semantics: the first non-zero sample of a gesture locks one
 * axis, samples accumulate, and only a committed threshold emits one step, keeping the remainder.
 * Noise below the threshold therefore never steps a context, and no timer or cooldown is involved.
 */
internal class ShellRegionScrollAccumulator {
    private var horizontal: Boolean? = null
    private var accumulated = 0f

    internal val axisHorizontal get() = horizontal
    internal val remaining get() = accumulated

    fun reset() {
        horizontal = null
        accumulated = 0f
    }

    /** Returns +1/-1 for exactly one committed step, or 0 while the gesture is still below the threshold. */
    fun add(delta: PointerAxisDelta, threshold: Float): Int {
        if (!threshold.isFinite() || threshold <= 0f) return 0
        val axis = horizontal ?: (abs(delta.horizontal) >= abs(delta.vertical)).also { horizontal = it }
        accumulated += if (axis) delta.horizontal else delta.vertical
        if (abs(accumulated) < threshold) return 0
        val step = if (accumulated > 0f) 1 else -1
        accumulated -= step * threshold
        return step
    }
}

/** One rigid world transform carries both the work reference and every member's relative pose. */
internal fun shellRegionCarriedPose(start: ShellPose, regionStart: ShellPose, regionEnd: ShellPose): ShellPose =
    regionEnd.compose(regionStart.relative(start))

/** The stage distance bound is applied once, so the region and every carried member stay together. */
internal fun clampShellRegionDistance(position: Vector3,viewer: Vector3): Vector3 {
    val limit = ModelWindowLimits.MAX_DISTANCE_M
    val delta=position-viewer
    val squared = delta.x * delta.x + delta.y * delta.y + delta.z * delta.z
    if (!squared.isFinite() || squared <= limit * limit) return position
    return viewer+delta*(limit/sqrt(squared))
}


/**
 * A pose grab is refused only while a visible managed member owns a transient operation that would
 * be broken by moving it: a modal, a real Guest drag or an in-flight size transaction. A live text
 * input connection is not such an operation: moving the group keeps the same focus, endpoint and
 * composition, so it must not silently disable the shared handle.
 */
internal fun shellRegionDragBlocked(modal: Boolean, guestDrag: Boolean, resizing: Boolean): Boolean =
    modal || guestDrag || resizing

/**
 * Stable placement of the shared container root. It is derived from the active row/task envelope
 * in the fixed work reference, never from the currently projected or selected members: navigating
 * or centering a window must not move the bar, and only a layout change or an explicit drag may.
 */
internal data class ShellRegionPlacement(
    val pose: ShellPose,
    val handle: Vector3,
    val bar: Vector3,
    val menu: Vector3,
)

internal data class ShellRegionPlacementInput(
    val members: List<ShellPlannedWindow>,
    val fold: ShellRowFold?,
)

/** The bar follows the lowest visible row, so a faded row below never covers it. */
internal fun shellRegionPlacementInput(plan: ShellDesktopPlan): ShellRegionPlacementInput {
    val snapshot = plan.topology
    fun rowMembers(row: ShellDesktopRow): List<ShellPlannedWindow> =
        row.columns.flatMap { column -> column.members.mapNotNull { plan.windows[it.id] } }
    return when (snapshot.mode) {
        ShellDesktopMode.FOCUS -> {
            val members = snapshot.activeTask?.let { task ->
                snapshot.tasks.firstOrNull { it.id == task }
            }?.members?.mapNotNull { plan.windows[it.id] }.orEmpty()
            ShellRegionPlacementInput(members, null)
        }
        ShellDesktopMode.TILED -> {
            val activeIndex = snapshot.activeRow?.let { snapshot.topology.rowPositions[it] }
                ?: return ShellRegionPlacementInput(emptyList(), null)
            val folds = plan.tiledGeometry?.folds ?: ShellFoldLayout.layout(snapshot.rows.size,
                activeIndex, plan.preferences.distanceM.toDouble()).let { rows ->
                snapshot.rows.mapIndexed { index, row -> row.id to rows[index] }.toMap()
            }
            val belowIndex = activeIndex + 1
            val below = snapshot.rows.getOrNull(belowIndex)
            val belowMembers = below?.let(::rowMembers).orEmpty()
            val belowFold = below?.let { folds[it.id] }
            if (belowFold?.comfortable == true && belowMembers.any { it.interactive })
                ShellRegionPlacementInput(belowMembers, belowFold)
            else {
                val active = snapshot.rows.getOrNull(activeIndex)?.let(::rowMembers).orEmpty()
                ShellRegionPlacementInput(active, snapshot.rows.getOrNull(activeIndex)?.let { folds[it.id] })
            }
        }
        ShellDesktopMode.FREEFORM -> ShellRegionPlacementInput(emptyList(), null)
    }
}

internal fun shellRegionPlacement(
    reference: ShellPose,
    members: Iterable<ShellPlannedWindow>,
    barHeightM: Float,
    menuHeightM: Float,
    fold: ShellRowFold? = null,
): ShellRegionPlacement {
    var bottom = Float.POSITIVE_INFINITY
    for (window in members) {
        if (!window.interactive) continue
        // [ShellPlannedWindow.rect] is the complete slot envelope in the row's local space. Fold
        // its bottom into the reference plane; the row maximum height, not the window height,
        // anchors the segment.
        val localBottom = window.rect.bottom + (fold?.height ?: 0.0) / 2
        val y = if (fold == null) window.rect.bottom
            else fold.lowerY + localBottom * cos(fold.pitch)
        bottom = minOf(bottom, y.toFloat())
    }
    if (!bottom.isFinite()) bottom = -.6f
    // Horizontal centre is the reading reference itself, not the row's absolute envelope centre:
    // row coordinates start at zero and grow right, so an envelope centre would sit to the right of
    // the window the user actually faces. The root then always stays under the centred member.
    val handle = Vector3(0f, -.16f, .004f)
    val bar = Vector3(handle.x, handle.y - barHeightM / 2f - .045f, .02f)
    val menu = Vector3(bar.x, bar.y - barHeightM / 2f - menuHeightM / 2f - .05f, .02f)
    return ShellRegionPlacement(reference.compose(ShellPose(Vector3(0f, bottom, 0f))), handle, bar, menu)
}

/**
 * Region identity, placement and the single bounded control face. Members keep their own
 * WindowId and scheduler targets; the region never becomes a fake business window or driver.
 * The handle owns real hit, draw, occlusion and GPU leases so it is actually visible and grabbable.
 */
internal class ShellRegionPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    val id = ShellRegionId(1)
    val target: ShellTargetId = ShellTargetId.Region(id)
    val barKey = "region-bar-${id.raw}"
    val menuKey = "region-menu-${id.raw}"
    val root = Entity()
    val barAnchor = Entity()
    val menuAnchor = Entity()

    /** Real collider leaf; the GPU pill lives on an input-free sibling leaf. */
    val handle = Entity()
    private val handleVisual = Entity()
    val barWidthM = .30f
    val barHeightM = .075f
    val menuWidthM = .46f
    val menuHeightM = .72f
    var menuOpen by mutableStateOf(false)
        private set
    val handleWidthM = .30f
    val handleHeightM = .06f
    var handleCenter = Vector3(0f, -.8f, .004f); private set
    val handleGeometry = ModelGeometry(300, 60, 1, handleWidthM, handleHeightM)
    private val handleVisualWidthM=.18f
    private val handleVisualHeightM=ShellFrameLayout.HANDLE_VISUAL_HEIGHT
    private val handleVisualGeometry = ModelGeometry(512, 64, 1, handleVisualWidthM, handleVisualWidthM)
    val barOcclusion = ModelOcclusionVisual()
    val menuOcclusion = ModelOcclusionVisual()
    private val handleOcclusion = ModelOcclusionVisual()
    private val handleContours = ModelContours.pill(handleVisualHeightM / (2f * handleVisualWidthM))
    val pose get() = posedPose
    var active by mutableStateOf(false)
        private set
    var barExposure by mutableStateOf(ShellComponentExposure.NONE)
        private set
    var menuExposure by mutableStateOf(ShellComponentExposure.NONE)
        private set
    var handleExposure by mutableStateOf(ShellComponentExposure.NONE)
        private set
    private var navigationBand=androidx.compose.ui.geometry.Rect.Zero
    private val scrollAccumulator = ShellRegionScrollAccumulator()
    val componentLeaseCount get() = componentLeases.size
    val schedulerBound get() = !closed

    /** Real leases behind the handle: Debug reads these counts instead of a logical guess. */
    val activeHitLeases get() = if (handleHitLease != null) 1 else 0
    val activeOcclusionLeases get() = if (handleOcclusionLease != null) 1 else 0
    val activeDrawLeases get() = if (handleDrawLease != null) 1 else 0
    val activeGpuLeaves get() = if (handleGpu != null) 1 else 0

    private val barSizeValue by lazy {
        val ppm = scene.defaultPixelsPerMeter()
        IntSize(max(1, (barWidthM * ppm).roundToInt()), max(1, (barHeightM * ppm).roundToInt()))
    }
    val barSize: IntSize get() = barSizeValue
    private val menuSizeValue by lazy {
        val ppm = scene.defaultPixelsPerMeter()
        IntSize(max(1, (menuWidthM * ppm).roundToInt()), max(1, (menuHeightM * ppm).roundToInt()))
    }
    val menuSize: IntSize get() = menuSizeValue
    /** Every Host face owns its own raster, anchor and geometry; none gates another. */
    internal data class Surface(val key: String, val anchor: Entity, val size: IntSize, val widthM: Float)
    private val surfaceList by lazy {
        listOf(
            Surface(barKey, barAnchor, barSize, barWidthM),
            Surface(menuKey, menuAnchor, menuSize, menuWidthM),
        )
    }
    fun surfaces(): List<Surface> = surfaceList
    val handlePrepared get() = handleGpu?.prepared == true
    private val componentLeases = mutableListOf<ShellComponentLease>()
    private val bindLease: AutoCloseable
    private var handleHitLease: AutoCloseable? = null
    private var handleOcclusionLease: AutoCloseable? = null
    private var handleDrawLease: AutoCloseable? = null
    private var handleGpu: ModelControlVisual? = null
    private var handleAppliedOpacity = -1f
    private var posedPose = ShellPose(Vector3(0f, 0f, -1.75f))
    private var lastPlacement: ShellRegionPlacement? = null
    private var dragLease: ShellPoseLease? = null
    private var dragStart: ShellPose? = null
    private var dragReference: ShellPose? = null
    private var pendingReference: ShellPose? = null
    fun ownsControl(entity: Entity)=entity===handle
    private var closed = false

    private class Carried(val lease: ShellPoseLease, val start: ShellPose)
    /** Bounded to the resident managed presentations taken at grab time; empty outside a drag. */
    private var memberDrags: List<Carried>? = null

    /** Stable attachment identity: one bounded face per role, never a new composable lambda per frame. */
    val barContent: @Composable () -> Unit = { ShellRegionBar(scene, this) }
    val menuContent: @Composable () -> Unit = { ShellRegionMenu(scene, this) }

    init {
        root.enabled = false
        root.components.set(TransformComponent())
        scene.owner.addChild(root)
        barAnchor.components.set(TransformComponent())
        root.addChild(barAnchor)
        menuAnchor.components.set(TransformComponent())
        root.addChild(menuAnchor)
        // The collider is inert until the central REGION_HANDLE policy allows real input.
        handle.enabled = false
        handle.components.set(TransformComponent())
        handle.components.get<TransformComponent>()!!.position = handleCenter
        handle.components.set(InteractableComponent())
        root.addChild(handle)
        handleVisual.enabled = false
        handleVisual.components.set(OpacityControllerComponent(1f))
        handleVisual.components.set(TransformComponent())
        handleVisual.components.get<TransformComponent>()!!.apply {
            position = handleCenter
            scaleVector = Vector3(1f, handleVisualHeightM / handleVisualWidthM, 1f)
        }
        root.addChild(handleVisual)
        bindLease = scene.scheduler.bind(target, posedPose) { position, rotation, scale, _ ->
            applyPresentedPose(position, rotation, scale)
        }
        componentLeases += scene.components.register(ShellComponentSpec(
            "region-bar-component-${id.raw}", target, ShellComponentKind.REGION_NAVIGATION,
            { context(barKey) },
        ) { exposure ->
            if (barExposure != exposure) barExposure = exposure
        })
        componentLeases += scene.components.register(ShellComponentSpec(
            "region-menu-component-${id.raw}", target, ShellComponentKind.REGION_MENU,
            { context(menuKey) },
        ) { exposure ->
            if (menuExposure != exposure) menuExposure = exposure
        })
        componentLeases += scene.components.register(ShellComponentSpec(
            "region-handle-${id.raw}", target, ShellComponentKind.REGION_HANDLE,
            { context(barKey) },
        ) { exposure -> applyHandleExposure(exposure) })
    }

    fun ownsKey(key: Any): Boolean = key == barKey || key == menuKey

    /** The nav band is recorded in this raster's own pixels; no whole-region interception. */
    fun setNavigationBand(rect: androidx.compose.ui.geometry.Rect) { navigationBand = rect }

    /**
     * Wheel/touchpad is accepted only over the recorded nav band. A wheel detent steps immediately;
     * finger samples accumulate to a bounded threshold before one step, so noise cannot spam contexts.
     * Body and index scrolling stay with Compose/Guest.
     */
    fun routeScroll(key: Any, point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta): Boolean {
        if (key != menuKey || !menuOpen) return false
        if (!shellRegionScrollAccepted(active, navigationBand.contains(point), delta)) return false
        when (delta.source) {
            PointerAxisSource.WHEEL -> {
                scrollAccumulator.reset()
                scene.shell.enqueue(shellRegionScrollAction(delta))
            }
            PointerAxisSource.FINGER -> {
                val step = scrollAccumulator.add(delta, menuSize.width * FINGER_SCROLL_STEP_FRACTION)
                if (step != 0) scene.shell.enqueue(shellRegionScrollStepAction(
                    scrollAccumulator.axisHorizontal == true, step > 0))
            }
        }
        return true
    }

    /** The real scroll terminal, cancel/retire and input-source switch drop the finger remainder. */
    fun endScroll() = scrollAccumulator.reset()

    /** The bar owns the menu switch; the menu never becomes a second management state. */
    fun toggleMenu() { if(menuOpen)closeMenu() else menuOpen=true }
    fun closeMenu() {
        menuOpen = false
        navigationBand = androidx.compose.ui.geometry.Rect.Zero
        endScroll()
    }

    private fun context(key: Any) = scene.regionComponentContext(this, key)

    /** Reference changes are real placement commands; unchanged plans do not restart region motion. */
    fun sync(plan: ShellDesktopPlan?, preview: ShellDesktopPlan?) {
        if (closed) return
        val state = scene.shell.desktop.state.value
        val base = preview ?: plan
        val nextActive = state.mode != ShellDesktopMode.FREEFORM && base != null
        if (active != nextActive) {
            active = nextActive
            root.enabled = nextActive
        }
        // The bar/menu family owns the foreground control face; keep its occlusion rank ahead of
        // every business window so a window behind it cannot dim or cover the controls.
        if (nextActive) scene.occlusion.promote(id)
        if (!nextActive) {
            endDrag(true)
            endScroll()
            lastPlacement = null
            return
        }
        if (dragLease != null) return
        val planNow = base ?: return
        val reference = planNow.reference
        val pending = pendingReference
        if (pending != null) {
            if (reference == pending) pendingReference = null
            else if (scene.shell.transitions.preparing) return
            else pendingReference = null
        }
        // The root follows the lowest visible row's envelope. Comparing the complete placement
        // catches a restored/parked member that becomes interactive without a new topology object.
        val input = shellRegionPlacementInput(planNow)
        val placement = shellRegionPlacement(reference, input.members, barHeightM, menuHeightM, input.fold)
        if (lastPlacement == placement) return
        lastPlacement = placement
        handleCenter = placement.handle
        handle.components.get<TransformComponent>()!!.position = placement.handle
        handleVisual.components.get<TransformComponent>()!!.position = placement.handle
        // The shared bar sits under the capsule; the menu opens below that bar, never beside the body.
        barAnchor.components.get<TransformComponent>()!!.position = placement.bar
        menuAnchor.components.get<TransformComponent>()!!.position = placement.menu
        scene.scheduler.submit(ShellTransitionBatch(
            listOf(ShellTransitionTarget(target, placement.pose, 1f)), reducedMotion()))
    }

    fun applyPresentedPose(position: Vector3, rotation: Quat, scale: Float) {
        if (closed) return
        val transform = root.components.get<TransformComponent>()!!
        transform.position = position
        transform.quaternion = rotation
        transform.scaleVector = Vector3(scale)
        posedPose = ShellPose(position, rotation, scale)
    }

    /**
     * Region drag changes only its stable placement; topology, metadata and slot sizes stay untouched.
     * Every active managed member is carried by the same rigid transform, including its orientation,
     * so the body and shared work reference follow together instead of jumping on release.
     */
    fun beginDrag(point: Vector3, mouse: Boolean): Boolean {
        if (closed || !active || scene.shell.transitions.preparing) return false
        val members = visibleManagedMembers() ?: return false
        val lease = scene.scheduler.acquire(target, ShellPoseDriver.DIRECT) ?: return false
        val carried = ArrayList<Carried>(members.size)
        for (window in members) {
            val memberLease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.DIRECT)
            if (memberLease == null) {
                carried.forEach { it.lease.close() }
                lease.close()
                return false
            }
            carried += Carried(memberLease, window.shellPose())
        }
        dragLease = lease
        dragStart = posedPose
        memberDrags = carried
        dragReference = pendingReference ?: scene.shell.currentPlan?.reference ?: scene.shell.reference
        pendingReference = null
        lastPlacement = null
        drag(Vector3.ZERO)
        return true
    }

    fun drag(delta: Vector3) {
        val lease = dragLease ?: return
        val start = dragStart ?: return
        val viewer=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}?:return
        val next = clampShellRegionDistance(posedPose.position + delta,viewer)
        val rotation=scene.spatialUprightFacing(next,viewer)?:return
        val region=ShellPose(next,rotation,start.scale)
        scene.scheduler.presentDirect(lease, region.position, region.rotation, region.scale)
        memberDrags?.forEach { carried ->
            val carriedPose = shellRegionCarriedPose(carried.start,start,region)
            scene.scheduler.presentDirect(carried.lease, carriedPose.position, carriedPose.rotation, carriedPose.scale)
        }
    }

    /**
     * A committed drag carries the fixed work reference by the same rigid transform; the region's
     * offset in the work area stays constant. A cancelled or rejected drag returns only the targets
     * whose direct epoch is still ours, before those leases are closed.
     */
    fun endDrag(cancelled: Boolean) {
        val lease = dragLease ?: return
        val start = dragStart ?: posedPose
        val carried = memberDrags
        val reference = dragReference
        dragLease = null
        dragStart = null
        memberDrags = null
        dragReference = null
        val moved = reference?.takeIf { !cancelled }?.let { shellRegionCarriedPose(it, start, posedPose) }
        // The transaction validates modal/capture/busy facts synchronously while our epoch still owns
        // every carried target, so a rejection can restore the real start pose instead of faking one.
        val result = moved?.let { scene.shell.request(ShellDesktopCommand.Relocate(it)) }
        if (result !is ShellCommandResult.Accepted) restore(lease, start, carried)
        lease.close()
        carried?.forEach { it.lease.close() }
        lastPlacement = null
        if (result is ShellCommandResult.Accepted) pendingReference = moved
    }

    private fun restore(lease: ShellPoseLease, start: ShellPose, carried: List<Carried>?) {
        if (lease.valid) scene.scheduler.presentDirect(lease, start.position, start.rotation, start.scale)
        carried?.forEach { item ->
            if (item.lease.valid)
                scene.scheduler.presentDirect(item.lease, item.start.position, item.start.rotation, item.start.scale)
        }
    }

    /**
     * Only resident, actually visible managed presentations join a grab. Cold registry entries are
     * never visited per event, and any real modal/IME/drag/resize refuses the grab. Content pixels
     * may still be settling; the region and its members move by pose, so that never blocks the grab.
     */
    private fun visibleManagedMembers(): List<ModelWindow>? {
        val membership = scene.shell.desktop.state.value.membership
        if (membership.isEmpty()) return emptyList()
        val members = ArrayList<ModelWindow>(minOf(membership.size, scene.windows.size))
        for (window in scene.windows.values) {
            if (window.id !in membership) continue
            if (!window.placed || window.minimized || !window.root.enabled) continue
            if (shellRegionDragBlocked(scene.panels.modal(window.id),
                    scene.sink.hasActiveGuestDrag(window.id), window.resizeMotion.busy)) return null
            members += window
        }
        return members
    }

    /**
     * Real GPU presentation of the handle's occlusion mask and opacity on the shared Stage frame.
     * Placement and drag stay command/gesture driven, so no second clock is started here.
     */
    @Suppress("UNUSED_PARAMETER")
    fun tick(time: Long) {
        if (closed || handleExposure == ShellComponentExposure.NONE || !handleVisual.enabled) return
        presentHandle()
    }

    /** INTERACTIVE owns a real collider, VISUAL_ONLY keeps real pixels, NONE releases every leaf. */
    private fun applyHandleExposure(exposure: ShellComponentExposure) {
        if (closed) return
        if (handleExposure != exposure) handleExposure = exposure
        val input = exposure == ShellComponentExposure.INTERACTIVE
        val drawn = exposure != ShellComponentExposure.NONE
        if (!input) {
            handleHitLease?.close()
            handleHitLease = null
            handle.enabled = false
        }
        if (!drawn) {
            handleOcclusionLease?.close()
            handleOcclusionLease = null
            handleDrawLease?.close()
            handleDrawLease = null
            // Stop drawing before the GPU target is closed; the next VISUAL_ONLY creates a new leaf.
            handleVisual.enabled = false
            handleVisual.components.remove(VideoComponent::class.java)
            handleGpu?.close()
            handleGpu = null
            handleAppliedOpacity = -1f
            return
        }
        if (handleOcclusionLease == null) handleOcclusionLease = scene.occlusion.register(
            "region-handle-occlusion-${id.raw}", id, target, handleVisual, { handleVisualGeometry },
            { !closed && active && handleVisual.enabled }, handleOcclusion,
            caster = true, receiver = true, contours = handleContours)
        if (handleDrawLease == null) handleDrawLease = scene.drawLayers.register(handleVisual, id,
            { if (handleVisual.enabled) handleVisualGeometry else null }) { 1L }
        handleVisual.enabled = true
        if (input && handleHitLease == null) {
            handle.enabled = true
            handleHitLease = scene.hitPlanes.register("region-handle-hit-${id.raw}", id, handle,
                { handleGeometry }, { !closed && handle.enabled && active },order={1L},depthM=ShellFrameLayout.GRAB_DEPTH_M)
        }
        presentHandle()
    }

    private fun presentHandle() {
        val gpu = handleGpu ?: ModelControlVisual(scene.occlusion.controlExecutor, handleVisual,
            scene.resources.controlSquareMesh(handleVisualWidthM), scene.resources.takeControlTarget(ModelControlAppearance.CAPSULE),
            handleContours, HANDLE_COLOR,ModelControlAppearance.CAPSULE).also {
            handleGpu = it
            scene.drawLayers.refresh(handleVisual)
        }
        gpu.draw(handleOcclusion.mask, handleOcclusion.previousMask, handleOcclusion.maskBlend,
            scene.interactions.owns(ShellInputOwner.REGION_FRAME))
        val opacity = handleOcclusion.alpha
        if (abs(opacity - handleAppliedOpacity) > .0005f) {
            handleAppliedOpacity = opacity
            handleVisual.components.get<OpacityControllerComponent>()?.opacity = opacity
        }
    }

    private fun reducedMotion() =
        (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion

    override fun close() {
        if (closed) return
        closed = true
        dragLease?.close()
        dragLease = null
        memberDrags?.forEach { it.lease.close() }
        memberDrags = null
        bindLease.close()
        componentLeases.forEach(ShellComponentLease::close)
        componentLeases.clear()
        handleHitLease?.close()
        handleOcclusionLease?.close()
        handleDrawLease?.close()
        handleHitLease = null
        handleOcclusionLease = null
        handleDrawLease = null
        handleGpu?.close()
        handleGpu = null
        handleOcclusion.dispose()
        barOcclusion.dispose()
        menuOcclusion.dispose()
        handleVisual.components.remove(OpacityControllerComponent::class.java)
        handle.components.remove(InteractableComponent::class.java)
        active = false
        menuOpen = false
        navigationBand = androidx.compose.ui.geometry.Rect.Zero
        barExposure = ShellComponentExposure.NONE
        menuExposure = ShellComponentExposure.NONE
        handleExposure = ShellComponentExposure.NONE
        root.destroy()
    }


    private companion object {
        /** Bounded control width fraction that commits one finger scroll step; a tunable implementation default. */
        const val FINGER_SCROLL_STEP_FRACTION = .10f
        val HANDLE_COLOR = Color.rgb(216, 224, 236)
    }
}
