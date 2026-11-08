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
import kotlin.math.abs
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

/** Dragging the region translates the fixed work reference by the same world delta. */
internal fun shellRegionMovedReference(reference: ShellPose, regionStart: ShellPose, regionEnd: ShellPose): ShellPose =
    ShellPose(reference.position + (regionEnd.position - regionStart.position), reference.rotation, reference.scale)

/** The stage distance bound is applied once, so the region and every carried member stay together. */
internal fun clampShellRegionDistance(position: Vector3): Vector3 {
    val limit = ModelWindowLimits.MAX_DISTANCE_M
    val squared = position.x * position.x + position.y * position.y + position.z * position.z
    if (!squared.isFinite() || squared <= limit * limit) return position
    val scale = limit / sqrt(squared)
    return Vector3(position.x * scale, position.y * scale, position.z * scale)
}

/** A carried instance keeps its own rotation and scale; only the shared world translation changes. */
internal fun shellRegionCarriedPose(start: ShellPose, translation: Vector3): ShellPose =
    ShellPose(start.position + translation, start.rotation, start.scale)

/** A grab is refused while any visible managed member owns a transient operation or an unsettled frame. */
internal fun shellRegionDragBlocked(modal: Boolean, ime: Boolean, guestDrag: Boolean, resizing: Boolean, contentReady: Boolean): Boolean =
    modal || ime || guestDrag || resizing || !contentReady

/** The shared control plane follows the central visible member's reading direction, never live gaze. */
internal fun shellRegionReadingReference(reference: ShellPose, windows: Iterable<ShellPlannedWindow>): ShellPose {
    var distance=Float.POSITIVE_INFINITY
    var rotation=reference.rotation
    for(window in windows) {
        if(!window.interactive)continue
        val pose=window.pose?:continue
        val local=reference.relative(pose).position
        val next=local.x*local.x+local.y*local.y
        if(next<distance) {distance=next;rotation=pose.rotation}
    }
    return reference.copy(rotation=rotation)
}

/**
 * Region identity, placement and the single bounded control face. Members keep their own
 * WindowId and scheduler targets; the region never becomes a fake business window or driver.
 * The handle owns real hit, draw, occlusion and GPU leases so it is actually visible and grabbable.
 */
internal class ShellRegionPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    val id = ShellRegionId(1)
    val target: ShellTargetId = ShellTargetId.Region(id)
    val controlsKey = "region-controls-${id.raw}"
    val root = Entity()
    val controlsAnchor = Entity()

    /** Real collider leaf; the GPU pill lives on an input-free sibling leaf. */
    val handle = Entity()
    private val handleVisual = Entity()
    val controlWidthM = .46f
    val controlHeightM = .34f
    val handleWidthM = .30f
    val handleHeightM = .06f
    var handleCenter = Vector3(0f, -.8f, .004f); private set
    val handleGeometry = ModelGeometry(300, 60, 1, handleWidthM, handleHeightM)
    private val handleVisualGeometry=ModelGeometry(300,300,1,handleWidthM,handleWidthM)
    val occlusion = ModelOcclusionVisual()
    private val handleOcclusion = ModelOcclusionVisual()
    private val handleContours = ModelContours.pill(handleHeightM / (2f * handleWidthM))
    val pose get() = posedPose
    var active by mutableStateOf(false)
        private set
    var navigationExposure by mutableStateOf(ShellComponentExposure.NONE)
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

    private val controlSizeValue by lazy {
        val ppm = scene.defaultPixelsPerMeter()
        IntSize(max(1, (controlWidthM * ppm).roundToInt()), max(1, (controlHeightM * ppm).roundToInt()))
    }
    val controlSize: IntSize get() = controlSizeValue
    private val componentLeases = mutableListOf<ShellComponentLease>()
    private val bindLease: AutoCloseable
    private var handleHitLease: AutoCloseable? = null
    private var handleOcclusionLease: AutoCloseable? = null
    private var handleDrawLease: AutoCloseable? = null
    private var handleGpu: ModelControlVisual? = null
    private var handleAppliedOpacity = -1f
    private var posedPose = ShellPose(Vector3(0f, 0f, -1.75f))
    private var lastReference: ShellPose? = null
    private var lastMode: ShellDesktopMode? = null
    private var lastLayout: ShellDesktopPlan? = null
    private var dragLease: ShellPoseLease? = null
    private var dragStart: ShellPose? = null
    private var dragReference: ShellPose? = null
    private var pendingReference: ShellPose? = null
    private val dividers by lazy {ShellLayoutDividers(scene,this)}
    fun ownsControl(entity: Entity)=entity===handle || dividers.owns(entity)
    private var closed = false

    private class Carried(val lease: ShellPoseLease, val start: ShellPose)
    /** Bounded to the resident managed presentations taken at grab time; empty outside a drag. */
    private var memberDrags: List<Carried>? = null

    /** Stable attachment identity: one bounded face, never a new composable lambda per frame. */
    val content: @Composable () -> Unit = { ShellRegionControls(scene, this) }

    init {
        root.enabled = false
        root.components.set(TransformComponent())
        scene.owner.addChild(root)
        controlsAnchor.components.set(TransformComponent())
        root.addChild(controlsAnchor)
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
            scaleVector = Vector3(1f, handleHeightM / handleWidthM, 1f)
        }
        root.addChild(handleVisual)
        bindLease = scene.scheduler.bind(target, posedPose) { position, rotation, scale, _ ->
            applyPresentedPose(position, rotation, scale)
        }
        componentLeases += scene.components.register(ShellComponentSpec(
            "region-navigation-${id.raw}", target, ShellComponentKind.REGION_NAVIGATION,
            { context() },
        ) { exposure ->
            if (navigationExposure != exposure) navigationExposure = exposure
        })
        componentLeases += scene.components.register(ShellComponentSpec(
            "region-handle-${id.raw}", target, ShellComponentKind.REGION_HANDLE,
            { context() },
        ) { exposure -> applyHandleExposure(exposure) })
    }

    fun ownsKey(key: Any): Boolean = key == controlsKey

    /** The nav band is recorded in this raster's own pixels; no whole-region interception. */
    fun setNavigationBand(rect: androidx.compose.ui.geometry.Rect) { navigationBand = rect }

    /**
     * Wheel/touchpad is accepted only over the recorded nav band. A wheel detent steps immediately;
     * finger samples accumulate to a bounded threshold before one step, so noise cannot spam contexts.
     * Body and index scrolling stay with Compose/Guest.
     */
    fun routeScroll(key: Any, point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta): Boolean {
        if (key != controlsKey) return false
        if (!shellRegionScrollAccepted(active, navigationBand.contains(point), delta)) return false
        when (delta.source) {
            PointerAxisSource.WHEEL -> {
                scrollAccumulator.reset()
                scene.shell.enqueue(shellRegionScrollAction(delta))
            }
            PointerAxisSource.FINGER -> {
                val step = scrollAccumulator.add(delta, controlSize.width * FINGER_SCROLL_STEP_FRACTION)
                if (step != 0) scene.shell.enqueue(shellRegionScrollStepAction(
                    scrollAccumulator.axisHorizontal == true, step > 0))
            }
        }
        return true
    }

    /** The real scroll terminal, cancel/retire and input-source switch drop the finger remainder. */
    fun endScroll() = scrollAccumulator.reset()

    fun navigateScrollAt(point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta): Boolean =
        routeScroll(controlsKey, point, delta)

    private fun context() = scene.regionComponentContext(this)

    /** Reference changes are real placement commands; unchanged plans do not restart region motion. */
    fun sync(plan: ShellDesktopPlan?, preview: ShellDesktopPlan?) {
        if (closed) return
        val state = scene.shell.desktop.state.value
        dividers.sync(plan)
        val base = preview ?: plan
        val nextActive = state.mode != ShellDesktopMode.FREEFORM && base != null
        if (active != nextActive) {
            active = nextActive
            root.enabled = nextActive
        }
        if (!nextActive) {
            endDrag(true)
            endScroll()
            lastReference = null
            lastMode = null
            return
        }
        if (dragLease != null) return
        val planNow = base ?: return
        val reference = planNow.reference
        val mode = planNow.topology.mode
        val pending = pendingReference
        if (pending != null) {
            if (reference == pending) {
                pendingReference = null
                lastReference = pending
            } else if (scene.shell.transitions.preparing) return
            else pendingReference = null
        }
        if (lastReference == reference && lastMode == mode && lastLayout === planNow) return
        lastReference = reference
        lastMode = mode
        lastLayout = planNow
        val projected=(planNow.windows as? ShellProjectedWindows)?.projected?.values?:planNow.windows.values
        val readingReference=shellRegionReadingReference(reference,projected)
        var bottom=Float.POSITIVE_INFINITY;var left=Float.POSITIVE_INFINITY;var right=Float.NEGATIVE_INFINITY
        for(window in projected) {
            if(!window.interactive)continue
            val pose=window.pose?:continue
            val fact=scene.shell.facts(window.id)?:continue
            val local=readingReference.relative(pose)
            for(x in 0..1)for(y in 0..1) {
                val corner=local.compose(ShellPose(Vector3(
                    (fact.envelopeOffsetX+(x*2-1)*window.rect.width/2).toFloat(),
                    (fact.envelopeOffsetY+(y*2-1)*window.rect.height/2).toFloat(),0f))).position
                bottom=minOf(bottom,corner.y);left=minOf(left,corner.x);right=maxOf(right,corner.x)
            }
        }
        if(!bottom.isFinite()) {bottom=-.6f;left=-.5f;right=.5f}
        handleCenter=Vector3((left+right)/2,bottom-.16f,.004f)
        handle.components.get<TransformComponent>()!!.position=handleCenter
        handleVisual.components.get<TransformComponent>()!!.position=handleCenter
        controlsAnchor.components.get<TransformComponent>()!!.position=
            Vector3(right+controlWidthM/2+.12f,bottom+controlHeightM/2,.02f)
        val desired = readingReference
        scene.scheduler.submit(ShellTransitionBatch(
            listOf(ShellTransitionTarget(target, desired, 1f)), reducedMotion()))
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
     * Every visible managed member of this Stage is carried by the same world delta, so the whole
     * managed body follows the handle instead of jumping on release.
     */
    @Suppress("UNUSED_PARAMETER")
    fun beginDrag(entity: Entity, point: Vector3, mouse: Boolean): Boolean {
        if (closed || !active || scene.shell.transitions.preparing) return false
        val members = visibleManagedMembers() ?: return false
        if(entity!==handle)return dividers.begin(entity)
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
        lastReference = null
        return true
    }

    fun drag(delta: Vector3) {
        if(dividers.drag(delta))return
        val lease = dragLease ?: return
        val start = dragStart ?: return
        val next = clampShellRegionDistance(posedPose.position + delta)
        if (next == posedPose.position) return
        val translation = next - start.position
        val region = shellRegionCarriedPose(start, translation)
        scene.scheduler.presentDirect(lease, region.position, region.rotation, region.scale)
        memberDrags?.forEach { carried ->
            val carriedPose = shellRegionCarriedPose(carried.start, translation)
            scene.scheduler.presentDirect(carried.lease, carriedPose.position, carriedPose.rotation, carriedPose.scale)
        }
    }

    /**
     * A committed drag re-places the fixed desktop reference by the same world delta; the region's own
     * offset below the work area stays constant. A cancelled or rejected drag returns only the targets
     * whose direct epoch is still ours, before those leases are closed.
     */
    fun endDrag(cancelled: Boolean) {
        if(dividers.end(cancelled))return
        val lease = dragLease ?: return
        val start = dragStart ?: posedPose
        val carried = memberDrags
        val reference = dragReference
        dragLease = null
        dragStart = null
        memberDrags = null
        dragReference = null
        val moved = reference?.takeIf { !cancelled }?.let { shellRegionMovedReference(it, start, posedPose) }
        // The transaction validates modal/capture/busy facts synchronously while our epoch still owns
        // every carried target, so a rejection can restore the real start pose instead of faking one.
        val result = moved?.let { scene.shell.request(ShellDesktopCommand.Relocate(it)) }
        if (result !is ShellCommandResult.Accepted) restore(lease, start, carried)
        lease.close()
        carried?.forEach { it.lease.close() }
        lastReference = null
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
     * never visited per event, and any real modal/IME/drag/resize/unsettled frame refuses the grab.
     */
    private fun visibleManagedMembers(): List<ModelWindow>? {
        val membership = scene.shell.desktop.state.value.membership
        if (membership.isEmpty()) return emptyList()
        val members = ArrayList<ModelWindow>(minOf(membership.size, scene.windows.size))
        for (window in scene.windows.values) {
            if (window.id !in membership) continue
            if (!window.placed || window.minimized || !window.root.enabled) continue
            val size = ShellContentSize(window.geometry.widthPx, window.geometry.heightPx)
            if (shellRegionDragBlocked(scene.panels.modal(window.id), scene.imeActive(window.id),
                    scene.sink.hasActiveGuestDrag(window.id), window.resizeMotion.busy,
                    window.contentPrepared(size))) return null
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
        dividers.tick()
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
            scene.resources.controlSquareMesh(handleWidthM), scene.resources.takeControlTarget(ModelControlAppearance.HANDLE),
            handleContours, HANDLE_COLOR,ModelControlAppearance.HANDLE).also {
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
        dividers.close()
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
        occlusion.dispose()
        handleVisual.components.remove(OpacityControllerComponent::class.java)
        handle.components.remove(InteractableComponent::class.java)
        active = false
        navigationExposure = ShellComponentExposure.NONE
        handleExposure = ShellComponentExposure.NONE
        root.destroy()
    }


    private companion object {
        /** Bounded control width fraction that commits one finger scroll step; a tunable implementation default. */
        const val FINGER_SCROLL_STEP_FRACTION = .10f
        val HANDLE_COLOR = Color.rgb(216, 224, 236)
    }
}
