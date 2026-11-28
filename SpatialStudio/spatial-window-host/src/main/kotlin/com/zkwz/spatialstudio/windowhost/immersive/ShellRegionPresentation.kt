package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal const val EMPTY_REGION_WIDTH_M = .8f
internal const val EMPTY_REGION_HEIGHT_M = .45f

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

/** Controls belong to the fixed work reference, independently of members and navigation. */
internal data class ShellRegionPlacement(
    val pose: ShellPose,
    val bar: Vector3,
    val menu: Vector3,
)

internal fun shellRegionPlacement(
    plan: ShellDesktopPlan,
    barHeightM: Float,
    menuHeightM: Float,
): ShellRegionPlacement {
    val height = if (plan.topology.mode == ShellDesktopMode.FOCUS) ShellDesktopDefaults.FOCUS_HEIGHT_M
        else ShellTrackLayout.HEIGHT_M
    val depth = .02f
    val bar = Vector3(0f, -height.toFloat() / 2f - barHeightM / 2f - .045f, depth)
    val menu = Vector3(bar.x, bar.y - barHeightM / 2f - menuHeightM / 2f - .05f, depth)
    return ShellRegionPlacement(plan.reference, bar, menu)
}

/** Physical height after fitting the raster to the common control width. */
internal fun shellRegionFaceHeight(widthM: Float, geometry: ModelGeometry?, fallback: Float): Float =
    geometry?.let { widthM * it.heightPx / it.widthPx } ?: fallback

internal enum class ShellRegionPage(val label: Int, val icon: Int) {
    ADD(R.string.desktop_add_windows_label, R.drawable.ic_environment_plus),
    SETTINGS(R.string.desktop_region_settings, R.drawable.ic_navigation_settings),
    OPERATIONS(R.string.desktop_operations, R.drawable.ic_region_layout),
}

/** Fixed central region with independently certified controls, including zero-member state. */
internal class ShellRegionPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    val id = ShellRegionId(1)
    val target: ShellTargetId = ShellTargetId.Region(id)
    val barKey = "region-bar-${id.raw}"
    private val regularMenuKey = "region-menu-${id.raw}"
    val independentMenuKey = "region-independent-menu-${id.raw}"
    var menuKey by mutableStateOf(regularMenuKey); private set
    fun isMenuKey(key: Any) = key == regularMenuKey || key == independentMenuKey
    fun surfaceFamily(key: Any): Any = if (key == independentMenuKey) independentMenuKey else id
    private data class OperationsLayout(val key: String, val heightM: Float)
    private val compactOperations = OperationsLayout("region-operations-${id.raw}", .36f)
    private val gestureOperations = OperationsLayout("region-gesture-operations-${id.raw}", .64f)
    private var operationsLayout by mutableStateOf(compactOperations)
    val operationsKey get() = operationsLayout.key
    val gestureControlsVisible get() = operationsLayout == gestureOperations
    val operationsKeys = listOf(compactOperations.key, gestureOperations.key)
    fun isOperationsKey(key: Any) = key in operationsKeys
    val emptyKey = "region-empty-${id.raw}"
    val tooltipKey = "region-tooltip-${id.raw}"
    val root = Entity()
    val barAnchor = Entity()
    val menuAnchor = Entity()
    val operationsAnchor = Entity()
    val emptyAnchor = Entity()
    val tooltipAnchor = Entity()
    val barWidthM = .34f
    val barHeightM = .095f
    val menuWidthM = .60f
    val menuHeightM = .72f
    private val tooltipWidthM = .35f
    private val tooltipHeightM = .065f
    val operationsHeightM get() = operationsLayout.heightM
    var page by mutableStateOf<ShellRegionPage?>(null); private set
    val menuOpen get() = page == ShellRegionPage.SETTINGS || page == ShellRegionPage.ADD
    var hoveredPage by mutableStateOf<ShellRegionPage?>(null); private set
    fun observeBarHover(value: ShellRegionPage?) { hoveredPage = value }
    private val cornerPixels = mutableMapOf<Any, Float>()
    fun recordCorner(key: Any, pixels: Float) { cornerPixels[key] = pixels }
    fun hitPolygons(key: Any): List<List<Offset>> {
        val geometry = scene.hostRasters[key]?.presentationGeometry ?: return emptyList()
        val w = geometry.widthPx.toFloat()
        val h = geometry.heightPx.toFloat()
        val radius = if (key == barKey) h / 2f else minOf(cornerPixels[key] ?: 0f, w / 2f, h / 2f)
        return listOf(navigationRoundedOutline(w, h, radius).map { Offset(.5f + it.x / w, .5f - it.y / h) })
    }
    val operationsOpen get() = page == ShellRegionPage.OPERATIONS
    var active by mutableStateOf(false); private set
    var empty by mutableStateOf(false); private set
    val barOcclusion = ModelOcclusionVisual()
    val menuOcclusion = ModelOcclusionVisual()
    val operationsOcclusion = ModelOcclusionVisual()
    val emptyOcclusion = ModelOcclusionVisual()
    val tooltipOcclusion = ModelOcclusionVisual()
    private var posedPose = DesktopPreferences().centralReference(0f)
    val pose get() = posedPose
    private var lastPlacement: ShellRegionPlacement? = null
    private var lastOperationsHeight = 0f
    private var closed = false
    val schedulerBound get() = !closed
    private var navigationBand = androidx.compose.ui.geometry.Rect.Zero
    private val scrollAccumulator = ShellRegionScrollAccumulator()
    private fun size(width: Float, height: Float): IntSize {
        val ppm = scene.defaultPixelsPerMeter()
        return IntSize(max(1, (width * ppm).roundToInt()), max(1, (height * ppm).roundToInt()))
    }
    val barSize by lazy { size(barWidthM, barHeightM) }
    val menuSize by lazy { size(menuWidthM, menuHeightM) }
    private val compactOperationsSize by lazy { size(menuWidthM, compactOperations.heightM) }
    private val gestureOperationsSize by lazy { size(menuWidthM, gestureOperations.heightM) }
    val operationsSize get() = if (gestureControlsVisible) gestureOperationsSize else compactOperationsSize
    val emptySize by lazy { size(EMPTY_REGION_WIDTH_M, EMPTY_REGION_HEIGHT_M) }
    val tooltipSize by lazy { size(tooltipWidthM, tooltipHeightM) }
    internal data class Surface(val key: String, val anchor: Entity, val size: IntSize, val widthM: Float)
    private fun surfacesFor(layout: OperationsLayout, operationsSize: IntSize) = listOf(
        Surface(barKey, barAnchor, barSize, barWidthM),
        Surface(layout.key, operationsAnchor, operationsSize, menuWidthM), Surface(emptyKey, emptyAnchor, emptySize, EMPTY_REGION_WIDTH_M),
        Surface(tooltipKey, tooltipAnchor, tooltipSize, tooltipWidthM))
    private val compactSurfaces by lazy { surfacesFor(compactOperations, compactOperationsSize) }
    private val gestureSurfaces by lazy { surfacesFor(gestureOperations, gestureOperationsSize) }
    private val regularMenuSurface by lazy { Surface(regularMenuKey, menuAnchor, menuSize, menuWidthM) }
    private val independentMenuSurface by lazy { Surface(independentMenuKey, menuAnchor, menuSize, menuWidthM) }
    fun surfaces(): List<Surface> = (if (gestureControlsVisible) gestureSurfaces else compactSurfaces) +
        (if (menuKey == independentMenuKey) independentMenuSurface else regularMenuSurface)
    fun ownsKey(key: Any) = key == barKey || isMenuKey(key) || isOperationsKey(key) || key == emptyKey || key == tooltipKey
    fun surfaceVisible(key: Any) = active && when {
        isMenuKey(key) -> key == menuKey && menuOpen
        isOperationsKey(key) -> key == operationsKey && operationsOpen
        key == emptyKey -> empty
        key == tooltipKey -> hoveredPage != null
        else -> true
    }
    private val bindLease: AutoCloseable
    init {
        root.enabled = false
        root.components.set(TransformComponent())
        scene.owner.addChild(root)
        listOf(barAnchor, menuAnchor, operationsAnchor, emptyAnchor, tooltipAnchor).forEach { anchor ->
            anchor.components.set(TransformComponent())
            root.addChild(anchor)
        }
        bindLease = scene.scheduler.bind(target, posedPose) { position, rotation, scale, _ ->
            applyPresentedPose(position, rotation, scale)
        }
        // Each ModelHostRaster owns the component lease for its surface key. The region owns only
        // anchors and placement; registering these keys here would collide when the UI is mounted.
    }
    fun setNavigationBand(rect: androidx.compose.ui.geometry.Rect) { navigationBand = rect }
    fun routeScroll(key: Any, point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta): Boolean {
        if (key != operationsKey || !operationsOpen) return false
        if (!shellRegionScrollAccepted(active, navigationBand.contains(point), delta)) return false
        when (delta.source) {
            PointerAxisSource.WHEEL -> { scrollAccumulator.reset(); scene.shell.enqueue(shellRegionScrollAction(delta)) }
            PointerAxisSource.FINGER -> {
                val step = scrollAccumulator.add(delta, menuSize.width * .10f)
                if (step != 0) scene.shell.enqueue(shellRegionScrollStepAction(scrollAccumulator.axisHorizontal == true, step > 0))
            }
        }
        return true
    }
    fun endScroll() = scrollAccumulator.reset()
    fun togglePage(next: ShellRegionPage) {
        val previous = page
        closePanels()
        if (previous != next) {
            page = next
            if (next == ShellRegionPage.ADD) {
                scene.shell.cancelPreview()
                scene.modeSelection.begin(scene.shell.desktop.state.value.mode, additive = true)
            }
            if (menuOpen) scene.focusExpandedMenu(menuKey)
        }
    }
    fun closePanels() {
        page = null
        if (scene.modeSelection.flow?.additive == true) scene.modeSelection.finish()
        navigationBand = androidx.compose.ui.geometry.Rect.Zero
        endScroll()
    }
    fun sync(plan: ShellDesktopPlan?, preview: ShellDesktopPlan?) {
        if (closed) return
        val state = scene.shell.desktop.state.value
        menuKey = if (state.mode.usesLocalWindowLayers) independentMenuKey else regularMenuKey
        val nextLayout = if (state.mode == ShellDesktopMode.TILED) gestureOperations else compactOperations
        val layoutChanged = operationsLayout != nextLayout
        operationsLayout = nextLayout
        if (layoutChanged) {
            navigationBand = androidx.compose.ui.geometry.Rect.Zero
            endScroll()
        }
        // The committed mode owns the container. An uncommitted preview cannot create or remove it.
        val base = if (preview?.topology?.mode == state.mode) preview else plan
        val nextActive = state.mode != ShellDesktopMode.FREEFORM && base != null
        val wasActive = active
        active = nextActive
        empty = state.membership.isEmpty()
        root.enabled = nextActive
        if (!nextActive) { closePanels(); hoveredPage = null; lastPlacement = null; return }
        if (!wasActive) scene.occlusion.promote(id)
        if (page == ShellRegionPage.ADD && scene.modeSelection.flow?.let { it.additive && it.mode == state.mode } != true)
            closePanels()
        // Anchor the actually presented glass at its fixed upper edge, not the attachment envelope.
        fun shownHeight(key: Any, fallback: Float) =
            shellRegionFaceHeight(menuWidthM, scene.hostRasters[key]?.presentationGeometry, fallback)
        val menuHeight = shownHeight(menuKey, menuHeightM)
        val operationHeight = shownHeight(operationsKey, operationsHeightM)
        val placement = shellRegionPlacement(checkNotNull(base), barHeightM, menuHeight)
        val previous = lastPlacement
        if (previous == placement && lastOperationsHeight == operationHeight && !layoutChanged) return
        lastPlacement = placement
        lastOperationsHeight = operationHeight
        val operationPosition = Vector3(placement.bar.x,
            placement.bar.y - barHeightM / 2f - operationHeight / 2f - .05f, placement.menu.z)
        val tooltipPosition = Vector3(placement.bar.x,
            placement.bar.y + barHeightM / 2f + tooltipHeightM / 2f + .012f, placement.bar.z)
        val unit = Vector3(1f)
        val changed = scene.setPanelTransform(barAnchor, placement.bar, unit) or
            scene.setPanelTransform(menuAnchor, placement.menu, unit) or
            scene.setPanelTransform(operationsAnchor, operationPosition, unit) or
            scene.setPanelTransform(tooltipAnchor, tooltipPosition, unit)
        if (changed) scene.invalidateMasks()
        if (previous?.pose != placement.pose || !wasActive)
            scene.scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, placement.pose, 1f)),
                (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion))
    }
    fun applyPresentedPose(position: Vector3, rotation: Quat, scale: Float) {
        if (closed) return
        root.components.get<TransformComponent>()!!.apply {
            this.position = position; quaternion = rotation; scaleVector = Vector3(scale)
        }
        posedPose = ShellPose(position, rotation, scale)
    }
    override fun close() {
        if (closed) return
        closePanels()
        closed = true
        bindLease.close()
        barOcclusion.dispose(); menuOcclusion.dispose(); operationsOcclusion.dispose(); emptyOcclusion.dispose(); tooltipOcclusion.dispose()
        active = false
        root.destroy()
    }
}
