package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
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

/** Keep the two native handle triangles in both layouts. ModelHitTriangle.Pool retains
 * their entities while the surrounding plate opens and closes on the same raster. */
internal object ShellRegionBarLayout {
    const val WIDTH_M = .34f
    const val HEIGHT_M = .095f
    // Two rectangular strips (4) and the two rounded ends (17 each). Only this plate
    // needs to keep its entire surround available for the next reveal.
    const val SURROUND_TRIANGLES = 38
    val handle = ShellFrameRect(-ShellFrameLayout.HANDLE_HIT_WIDTH / 2f, -ShellFrameLayout.HANDLE_HIT_HEIGHT / 2f,
        ShellFrameLayout.HANDLE_HIT_WIDTH / 2f, ShellFrameLayout.HANDLE_HIT_HEIGHT / 2f)
    val plate = ShellFrameRect(-WIDTH_M / 2f, -HEIGHT_M / 2f, WIDTH_M / 2f, HEIGHT_M / 2f)

    private val left = .5f + handle.left / WIDTH_M
    private val right = 1f - left
    private val bottom = .5f + handle.bottom / HEIGHT_M
    private val top = 1f - bottom
    private val center = listOf(
        listOf(Offset(left, bottom), Offset(left, top), Offset(right, top)),
        listOf(Offset(left, bottom), Offset(right, top), Offset(right, bottom)),
    )
    private val expanded = buildList {
        addAll(center)
        add(listOf(Offset(left, 0f), Offset(left, bottom), Offset(right, bottom), Offset(right, 0f)))
        add(listOf(Offset(left, top), Offset(left, 1f), Offset(right, 1f), Offset(right, top)))
        val end = buildList {
            add(Offset(left, 0f))
            for (p in navigationRoundedOutline(WIDTH_M, HEIGHT_M, HEIGHT_M / 2f)) {
                if (p.x < 0f) add(Offset(.5f + p.x / WIDTH_M, .5f - p.y / HEIGHT_M))
            }
            add(Offset(left, 1f))
        }
        add(end)
        add(end.asReversed().map { Offset(1f - it.x, it.y) })
    }
    fun hitPolygons(shown: Boolean) = if (shown) expanded else center

    /** The raster is fitted by width. Use the same rounded edge as hover and release. */
    fun containsPointer(local: Vector3, size: IntSize): Boolean {
        val scale = size.width / WIDTH_M
        return regionBarContains(Offset(size.width * .5f + local.x * scale, size.height * .5f - local.y * scale), size)
    }
}

/** The extra tap interval is only for spatial contacts without a hover stream. */
internal class ShellRegionBarMotion {
    private val motion = ModelChromeMotion()
    val progress get() = motion.progress
    private var tapUntil = 0L

    fun tap(now: Long, source: WorkspaceInputSource) {
        // A direct spatial tap with no hover stream needs time for a second contact.
        if (source == WorkspaceInputSource.SPATIAL && !motion.recentlyNear(now)) tapUntil = now + 2_000_000_000L
        else {
            tapUntil = 0L
            motion.approach(now)
        }
    }

    fun update(now: Long, source: WorkspaceInputSource, page: ShellRegionPage?, hovered: Boolean, held: Boolean, reducedMotion: Boolean) {
        val near = page != null || hovered
        if (source == WorkspaceInputSource.POINTER || near || held && progress > 0f) tapUntil = 0L
        motion.present(now, near, held, forced = now < tapUntil, reducedMotion = reducedMotion)
    }

    fun reset(expanded: Boolean) {
        tapUntil = 0L
        motion.reset(expanded)
    }
}

/** Raster-local capsule bounds, including the top and bottom of each button. */
internal fun regionBarContains(point: Offset, size: IntSize): Boolean {
    val radius = size.height / 2f
    val dx = point.x - point.x.coerceIn(radius, size.width - radius)
    val dy = point.y - radius
    return dx * dx + dy * dy < radius * radius
}

/** Deliver a real outside Up to its owner. A stale in-button coordinate would
 * instead click the old button, so terminate that press with Cancel. */
internal enum class RegionBarRelease {
    INSIDE, OUTSIDE, CANCEL;

    companion object {
        fun at(point: Offset, size: IntSize?, pointerOutside: Boolean, cancelled: Boolean) = when {
            cancelled -> CANCEL
            size != null && !regionBarContains(point, size) -> OUTSIDE
            pointerOutside -> CANCEL
            else -> INSIDE
        }
    }
}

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
    val height = when (plan.topology.mode) {
        ShellDesktopMode.FOCUS -> ShellDesktopDefaults.FOCUS_HEIGHT_M
        ShellDesktopMode.TILED -> ShellTrackLayout.HEIGHT_M * plan.preferences.trackSize.scale
        else -> ShellTrackLayout.HEIGHT_M
    }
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

/** One brief, input-free confirmation as soon as the destination workspace commits. */
internal data class ShellCanopyNoticeFrame(val workspace: ShellCanopyWorkspace,val alpha: Float)

internal class ShellCanopySwitchNotice {
    private var observed: ShellCanopyWorkspace? = null
    private var showing: ShellCanopyWorkspace? = null
    private var shownAt = 0L

    fun update(workspace: ShellCanopyWorkspace?, time: Long): ShellCanopyNoticeFrame? {
        if (workspace == null) {
            observed = null; showing = null
            return null
        }
        val previous = observed
        observed = workspace
        if (previous != null && previous != workspace) {
            showing = workspace
            shownAt = time
        }
        val page = showing ?: return null
        val elapsed = time-shownAt
        if (elapsed >= HOLD_NS + FADE_MS*1_000_000L) {
            showing = null
            return null
        }
        val alpha = if (elapsed <= HOLD_NS) 1f else ShellNotificationMotion.fade(1f,0f,elapsed-HOLD_NS,FADE_MS)
        return ShellCanopyNoticeFrame(page,alpha)
    }

    companion object {
        const val HOLD_NS = 1_000_000_000L
        const val FADE_MS = 250L
    }
}

/** Fixed central region with independently certified controls, including zero-member state. */
internal class ShellRegionPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    val id = ShellRegionId(1)
    val target = ShellTargetId.Region(id)
    val barKey = "region-bar-${id.raw}"
    private val regularMenuKey = "region-menu-${id.raw}"
    private val ordinaryIndependentMenuKey = "region-independent-menu-${id.raw}"
    private val canopyOverviewMenuKey = "region-canopy-overview-${id.raw}"
    private val trackOverviewMenuKey = "region-track-overview-${id.raw}"
    private val trackMode get() = scene.shell.desktop.state.value.mode == ShellDesktopMode.TILED
    private val overviewMenuKey get() = if(trackMode) trackOverviewMenuKey else canopyOverviewMenuKey
    private var trackAdding by mutableStateOf(false)
    val independentMenuKey get() = if (overviewOpen) overviewMenuKey else ordinaryIndependentMenuKey
    val overviewOpen get() = page == ShellRegionPage.ADD &&
        (scene.shell.desktop.state.value.mode == ShellDesktopMode.CANOPY || trackMode && !trackAdding)
    var menuKey by mutableStateOf(regularMenuKey); private set
    fun isMenuKey(key: Any) = key == regularMenuKey || key == ordinaryIndependentMenuKey || key == canopyOverviewMenuKey || key == trackOverviewMenuKey
    fun surfaceFamily(key: Any): Any = if (key == ordinaryIndependentMenuKey || key == canopyOverviewMenuKey || key == trackOverviewMenuKey) key else id
    private data class OperationsLayout(val key: String, val heightM: Float)
    private val compactOperations = OperationsLayout("region-operations-${id.raw}", .36f)
    private val gestureOperations = OperationsLayout("region-gesture-operations-${id.raw}", 1.06f)
    private var operationsLayout by mutableStateOf(compactOperations)
    val operationsKey get() = operationsLayout.key
    var operationsReveal by mutableFloatStateOf(0f); private set
    fun recordOperationsReveal(alpha:Float) {operationsReveal=alpha}
    val gestureControlsVisible get() = operationsLayout == gestureOperations
    val operationsKeys = listOf(compactOperations.key, gestureOperations.key)
    fun isOperationsKey(key: Any) = key in operationsKeys
    private val emptyKey = "region-empty-${id.raw}"
    private class CanopyEmptyPage(val workspace:ShellCanopyWorkspace,val anchor:Entity,val key:String) {
        val occlusion=ModelOcclusionVisual()
        var alpha=0f
    }
    private val canopyEmptyPages=ShellCanopyWorkspace.entries.associateWith {workspace ->
        CanopyEmptyPage(workspace,Entity(),"region-empty-${id.raw}-canopy-${workspace.ordinal}")
    }
    private val canopyEmptyByKey=canopyEmptyPages.values.associateBy {it.key}
    private var preparedCanopyEmpty by mutableStateOf<List<ShellCanopyWorkspace>>(emptyList())
    val allEmptyKeys:List<String> = listOf(emptyKey)+canopyEmptyPages.values.map {it.key}
    private val ordinaryEmptyKeys = listOf(emptyKey)
    private val canopyEmptyKeys by derivedStateOf { preparedCanopyEmpty.map { canopyEmptyPages.getValue(it).key } }
    val emptySurfaceKeys get() = if(empty) ordinaryEmptyKeys else canopyEmptyKeys
    fun isCanopyEmptyKey(key: Any) = key in canopyEmptyByKey
    fun isEmptyKey(key:Any)=key==emptyKey || key in canopyEmptyByKey
    fun emptyOcclusion(key:Any)=canopyEmptyByKey[key]?.occlusion ?: emptyOcclusion
    fun emptyAlpha(key:Any)=canopyEmptyByKey[key]?.alpha ?: 1f
    val tooltipKey = "region-tooltip-${id.raw}"
    val desktopBadgeKey = "region-desktop-badge-${id.raw}"
    val root = Entity()
    val barAnchor = Entity()
    val menuAnchor = Entity()
    val operationsAnchor = Entity()
    val emptyAnchor = Entity()
    val tooltipAnchor = Entity()
    val desktopBadgeAnchor = Entity()
    val barWidthM = ShellRegionBarLayout.WIDTH_M
    val barHeightM = ShellRegionBarLayout.HEIGHT_M
    private val handleBounds = ShellRegionBarLayout.handle
    private val barBounds = ShellRegionBarLayout.plate
    private val barMotion = ShellRegionBarMotion()
    var barReveal by mutableFloatStateOf(0f); private set
    val barShown by derivedStateOf { barReveal > 0f }
    val menuWidthM = .60f
    val menuHeightM = .72f
    private val overviewWidthM = .78f
    private val overviewHeightM = .40f
    private val shownMenuWidth get() = if (overviewOpen) overviewWidthM else menuWidthM
    private val shownMenuHeight get() = if (overviewOpen) (if(trackMode) .58f else overviewHeightM) else menuHeightM
    private val canopySwitchNotice = ShellCanopySwitchNotice()
    var canopyNotice by mutableStateOf<ShellCanopyNoticeFrame?>(null); private set
    fun pageLabel(page: ShellRegionPage) = when {
        page==ShellRegionPage.ADD && trackMode -> R.string.desktop_track_overview
        page==ShellRegionPage.ADD && scene.shell.desktop.state.value.mode==ShellDesktopMode.CANOPY -> R.string.desktop_canopy_overview
        page==ShellRegionPage.OPERATIONS && trackMode -> R.string.desktop_track_operations
        else -> page.label
    }
    fun pageIcon(page: ShellRegionPage) = if (page == ShellRegionPage.ADD &&
        (trackMode || scene.shell.desktop.state.value.mode == ShellDesktopMode.CANOPY)) R.drawable.ic_region_desktops else page.icon
    private val tooltipWidthM = .35f
    private val tooltipHeightM = .065f
    private val desktopBadgeWidthM = .20f
    private val desktopBadgeHeightM = .0625f
    private val desktopBadgeGapM = .018f
    val operationsHeightM get() = operationsLayout.heightM
    var page by mutableStateOf<ShellRegionPage?>(null); private set
    val menuOpen get() = page == ShellRegionPage.SETTINGS || page == ShellRegionPage.ADD
    var hoveredPage by mutableStateOf<ShellRegionPage?>(null); private set
    fun observeBarHover(value: ShellRegionPage?) { hoveredPage = value }
    private val cornerPixels = mutableMapOf<Any, Float>()
    private data class HitOutline(val width: Float, val height: Float, val radius: Float,
        val polygons: List<List<Offset>>)
    private val hitOutlines = mutableMapOf<Any, HitOutline>()
    fun recordCorner(key: Any, pixels: Float) { cornerPixels[key] = pixels }
    fun hitPolygons(key: Any): List<List<Offset>> {
        val geometry = scene.hostRasters[key]?.presentationGeometry ?: return emptyList()
        if (key == barKey) return ShellRegionBarLayout.hitPolygons(barShown)
        val w = geometry.widthPx.toFloat()
        val h = geometry.heightPx.toFloat()
        val radius = minOf(cornerPixels[key] ?: 0f, w / 2f, h / 2f)
        val cached = hitOutlines[key]
        if (cached != null && cached.width == w && cached.height == h && cached.radius == radius)
            return cached.polygons
        val polygons = listOf(navigationRoundedOutline(w, h, radius).map { Offset(.5f + it.x / w, .5f - it.y / h) })
        hitOutlines[key] = HitOutline(w, h, radius, polygons)
        return polygons
    }

    fun occlusionGeometry(key: Any, full: ModelGeometry): ModelGeometry =
        if (key == barKey && !barShown) full.copy(widthM = full.widthM * handleBounds.width / barWidthM,
            physicalHeightM = full.heightM * handleBounds.height / barHeightM)
        else full
    val operationsOpen get() = page == ShellRegionPage.OPERATIONS
    var active by mutableStateOf(false); private set
    var empty by mutableStateOf(false); private set
    val barOcclusion = ModelOcclusionVisual()
    val menuOcclusion = ModelOcclusionVisual()
    val operationsOcclusion = ModelOcclusionVisual()
    private val emptyOcclusion = ModelOcclusionVisual()
    val tooltipOcclusion = ModelOcclusionVisual()
    val desktopBadgeOcclusion = ModelOcclusionVisual()
    private var posedPose = DesktopPreferences().centralReference(0f)
    val pose get() = posedPose
    private var lastPlacement: ShellRegionPlacement? = null
    private var lastOperationsHeight = 0f
    private var lastBadgeVisible = false
    private var closed = false
    private var navigationBand = androidx.compose.ui.geometry.Rect.Zero
    private val scrollAccumulator = ShellRegionScrollAccumulator()
    private fun size(width: Float, height: Float): IntSize {
        val ppm = scene.defaultPixelsPerMeter()
        return IntSize(max(1, (width * ppm).roundToInt()), max(1, (height * ppm).roundToInt()))
    }
    val barSize by lazy { size(barWidthM, barHeightM) }
    private val regularMenuSize by lazy { size(menuWidthM, menuHeightM) }
    // Explicit logical raster budget: physical width is fixed, but cards must keep enough
    // Compose space for their icon and one text line regardless of Stage px/m conversion.
    private val canopyOverviewMenuSize by lazy {
        val density = scene.activity.resources.displayMetrics.density
        IntSize((480f*density).roundToInt(),(246f*density).roundToInt())
    }
    private val trackOverviewMenuSize by lazy {
        val density = scene.activity.resources.displayMetrics.density
        IntSize((480f*density).roundToInt(),(354f*density).roundToInt())
    }
    val menuSize get() = if (overviewOpen) (if(trackMode) trackOverviewMenuSize else canopyOverviewMenuSize) else regularMenuSize
    private val compactOperationsSize by lazy { size(menuWidthM, compactOperations.heightM) }
    private val gestureOperationsSize by lazy { size(menuWidthM, gestureOperations.heightM) }
    val operationsSize get() = if (gestureControlsVisible) gestureOperationsSize else compactOperationsSize
    val emptySize by lazy { size(EMPTY_REGION_WIDTH_M, EMPTY_REGION_HEIGHT_M) }
    val tooltipSize by lazy { size(tooltipWidthM, tooltipHeightM) }
    val desktopBadgeSize by lazy {
        val density = scene.activity.resources.displayMetrics.density
        IntSize((96f*density).roundToInt(),(30f*density).roundToInt())
    }
    internal data class Surface(val key: String, val anchor: Entity, val size: IntSize, val widthM: Float)
    private fun surfacesFor(layout: OperationsLayout, operationsSize: IntSize) = listOf(
        Surface(barKey, barAnchor, barSize, barWidthM),
        Surface(layout.key, operationsAnchor, operationsSize, menuWidthM), Surface(emptyKey, emptyAnchor, emptySize, EMPTY_REGION_WIDTH_M),
        Surface(tooltipKey, tooltipAnchor, tooltipSize, tooltipWidthM),
        Surface(desktopBadgeKey, desktopBadgeAnchor, desktopBadgeSize, desktopBadgeWidthM))
    private val compactSurfaces by lazy { surfacesFor(compactOperations, compactOperationsSize) }
    private val gestureSurfaces by lazy { surfacesFor(gestureOperations, gestureOperationsSize) }
    private val regularMenuSurface by lazy { Surface(regularMenuKey, menuAnchor, regularMenuSize, menuWidthM) }
    private val independentMenuSurface by lazy { Surface(ordinaryIndependentMenuKey, menuAnchor, regularMenuSize, menuWidthM) }
    private val canopyOverviewMenuSurface by lazy { Surface(canopyOverviewMenuKey, menuAnchor, canopyOverviewMenuSize, overviewWidthM) }
    private val trackOverviewMenuSurface by lazy { Surface(trackOverviewMenuKey, menuAnchor, trackOverviewMenuSize, overviewWidthM) }
    private val canopyEmptySurfaces by lazy {canopyEmptyPages.mapValues {(_,page) ->
        Surface(page.key,page.anchor,emptySize,EMPTY_REGION_WIDTH_M)
    }}
    private val attachedSurfaces by derivedStateOf {
        val fixed = if (gestureControlsVisible) gestureSurfaces else compactSurfaces
        val menu = when (menuKey) {
            canopyOverviewMenuKey -> canopyOverviewMenuSurface
            trackOverviewMenuKey -> trackOverviewMenuSurface
            ordinaryIndependentMenuKey -> independentMenuSurface
            else -> regularMenuSurface
        }
        buildList {
            addAll(fixed)
            add(menu)
            for (page in preparedCanopyEmpty) add(canopyEmptySurfaces.getValue(page))
        }
    }
    fun surfaces(): List<Surface> = attachedSurfaces
    fun ownsKey(key: Any) = key == barKey || isMenuKey(key) || isOperationsKey(key) || isEmptyKey(key) || key == tooltipKey || key == desktopBadgeKey
    /** Tooltip visibility must not change attachment membership or retire its producer. */
    fun surfaceAttached(key:Any):Boolean=active && when {
        key == tooltipKey -> true
        isEmptyKey(key) -> key in emptySurfaceKeys
        else -> surfaceVisible(key)
    }
    fun surfaceVisible(key: Any):Boolean = active && when {
        isMenuKey(key) -> key == menuKey && menuOpen
        isOperationsKey(key) -> key == operationsKey && operationsOpen
        key == emptyKey -> empty
        key in canopyEmptyByKey -> surfaceAttached(key) && emptyAlpha(key)>.001f
        key == tooltipKey -> barShown && hoveredPage != null
        key == desktopBadgeKey -> canopyNotice != null
        else -> true
    }
    private val bindLease: AutoCloseable
    private val pointerMarginLease: AutoCloseable
    init {
        root.enabled = false
        root.components.set(TransformComponent())
        scene.owner.addChild(root)
        listOf(barAnchor, menuAnchor, operationsAnchor, emptyAnchor, tooltipAnchor, desktopBadgeAnchor).forEach { anchor ->
            anchor.components.set(TransformComponent())
            root.addChild(anchor)
        }
        pointerMarginLease = scene.hitPlanes.PointerMargin(barAnchor, id) {
            barShown && isControlSurface(barKey) &&
                scene.hostRasters[barKey]?.let { it.visible && scene.rasterInputEnabled(it) } == true
        }.apply { place(Vector3.ZERO, barWidthM, barHeightM) }
        // Canopy page visuals follow the shared orbit in owner coordinates; the fixed toolbar
        // stays under the independently scheduled central root.
        canopyEmptyPages.values.forEach {page ->
            page.anchor.components.set(TransformComponent())
            scene.owner.addChild(page.anchor)
        }
        bindLease = scene.scheduler.bind(target, posedPose) { position, rotation, scale, _ ->
            applyPresentedPose(position, rotation, scale)
        }
        // Each ModelHostRaster owns the component lease for its surface key. The region owns only
        // anchors and placement; registering these keys here would collide when the UI is mounted.
    }
    fun setNavigationBand(rect: androidx.compose.ui.geometry.Rect) { navigationBand = rect }
    fun routeScroll(key: Any, point: androidx.compose.ui.geometry.Offset, delta: PointerAxisDelta): Boolean {
        if (scene.onboarding.active || key != operationsKey || !operationsOpen) return false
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
                if (!overviewOpen) scene.modeSelection.begin(scene.shell.desktop.state.value.mode, additive = true)
            }
            syncMenuKey(scene.shell.desktop.state.value.mode)
            if (menuOpen) scene.focusExpandedMenu(menuKey)
        }
    }
    fun openTrackAddSelection() {
        trackAdding = true
        scene.shell.cancelPreview()
        scene.modeSelection.begin(scene.shell.desktop.state.value.mode, additive = true)
        syncMenuKey(scene.shell.desktop.state.value.mode)
        scene.focusExpandedMenu(menuKey)
    }
    fun closePanels() {
        operationsReveal=0f
        page = null
        trackAdding = false
        if (scene.modeSelection.flow?.additive == true) scene.modeSelection.finish()
        navigationBand = androidx.compose.ui.geometry.Rect.Zero
        endScroll()
    }
    private fun syncMenuKey(mode: ShellDesktopMode) {
        menuKey = if (mode.usesLocalWindowLayers) independentMenuKey else regularMenuKey
    }
    fun isControlSurface(key: Any) = active && gestureControlsVisible && !scene.onboarding.active &&
        (key == barKey || key == menuKey && menuOpen || key == operationsKey && operationsOpen)

    fun revealBarFromTap() = barMotion.tap(scene.frameTimeNanos, scene.host.workspace.inputSource)


    /** Use the fixed workspace frame. The attachment and the button raster can change under the cursor. */
    fun controlSample(point: Vector3, source: Vector3, pointer: Boolean): ModelControlHover.Sample? {
        if (!isControlSurface(barKey) || !scene.acceptsInput) return null
        val center = lastPlacement?.bar ?: return null
        return ShellFrameLayout.projectControls(root.convertPositionFrom(source, null),
            root.convertPositionFrom(point, scene.owner), center.z) { _, distance, chromePoint ->
            val local = chromePoint - center
            if (barShown && pointer) {
                if (!ShellRegionBarLayout.containsPointer(local, barSize)) return@projectControls null
                ModelControlHover.Sample(target, 0f, true, listOf(ModelControlHover.Candidate(target, null, 0f)), nearClickedBody = true)
            } else if (barShown) ShellFrameLayout.openChrome(target, local, barBounds, null)
            else ShellFrameLayout.titleCandidate(target, local, distance, handleBounds, pointer, null)?.let {
                ModelControlHover.Sample(target, 0f, true, listOf(it))
            }
        }
    }

    private fun syncBar() {
        if (!active || !gestureControlsVisible || scene.onboarding.active) {
            barMotion.reset(expanded = active)
        } else {
            val raster = scene.hostRasters[barKey]
            val held = raster != null && scene.uiInput.captures(raster)
            barMotion.update(scene.frameTimeNanos, scene.host.workspace.inputSource, page, scene.regionChromeNear, held,
                (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion)
        }
        barReveal = barMotion.progress
        if (!barShown) hoveredPage = null
    }
    fun sync(plan: ShellDesktopPlan?, preview: ShellDesktopPlan?) {
        if (closed) return
        val state = scene.shell.desktop.state.value
        syncMenuKey(state.mode)
        val nextLayout = if (state.mode == ShellDesktopMode.TILED || state.mode == ShellDesktopMode.CANOPY) gestureOperations else compactOperations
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
        canopyNotice = canopySwitchNotice.update(state.activeCanopy.takeIf { nextActive && state.mode == ShellDesktopMode.CANOPY },
            scene.frameTimeNanos)
        empty = nextActive && state.mode!=ShellDesktopMode.CANOPY && state.membership.isEmpty()
        syncCanopyEmpty(state,nextActive)
        if (wasActive != nextActive) root.enabled = nextActive
        val wasShown = barShown
        syncBar()
        if (!nextActive) { closePanels(); hoveredPage = null; lastPlacement = null; return }
        if (!wasActive) scene.occlusion.promote(id)
        if (page == ShellRegionPage.ADD && !overviewOpen && scene.modeSelection.flow?.let { it.additive && it.mode == state.mode } != true)
            closePanels()
        // Anchor the actually presented glass at its fixed upper edge, not the attachment envelope.
        fun shownHeight(key: Any, width: Float, fallback: Float) =
            shellRegionFaceHeight(width, scene.hostRasters[key]?.presentationGeometry, fallback)
        val menuHeight = shownHeight(menuKey, shownMenuWidth, shownMenuHeight)
        val operationHeight = shownHeight(operationsKey, menuWidthM, operationsHeightM)
        val placement = shellRegionPlacement(checkNotNull(base), barHeightM, menuHeight)
        val previous = lastPlacement
        val badgeVisible = canopyNotice != null
        // The same plane and pixel coordinates survive both edges of the reveal.
        if (previous?.bar != placement.bar) scene.setPanelTransform(barAnchor, placement.bar, Vector3.ONE)
        if (previous?.bar != placement.bar || barShown != wasShown) scene.invalidateMasks()
        if (previous == placement && lastOperationsHeight == operationHeight && lastBadgeVisible == badgeVisible && !layoutChanged) return
        lastPlacement = placement
        lastOperationsHeight = operationHeight
        lastBadgeVisible = badgeVisible
        val operationPosition = Vector3(placement.bar.x,
            placement.bar.y - barHeightM / 2f - operationHeight / 2f - .05f, placement.menu.z)
        val badgePosition = Vector3(placement.bar.x,
            placement.bar.y + barHeightM / 2f + desktopBadgeHeightM / 2f + desktopBadgeGapM, placement.bar.z + .006f)
        val tooltipY = placement.bar.y + barHeightM / 2f + tooltipHeightM / 2f + .012f +
            if (badgeVisible) desktopBadgeHeightM + desktopBadgeGapM else 0f
        val tooltipPosition = Vector3(placement.bar.x,tooltipY,placement.bar.z)
        val unit = Vector3(1f)
        val changed = scene.setPanelTransform(menuAnchor, placement.menu, unit) or
            scene.setPanelTransform(operationsAnchor, operationPosition, unit) or
            scene.setPanelTransform(tooltipAnchor, tooltipPosition, unit) or
            scene.setPanelTransform(desktopBadgeAnchor, badgePosition, unit)
        if (changed) scene.invalidateMasks()
        if (previous?.pose != placement.pose || !wasActive)
            scene.scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, placement.pose, 1f)),
                (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion))
    }
    private fun syncCanopyEmpty(state:ShellDesktopSnapshot,enabled:Boolean) {
        val showing = enabled && state.mode == ShellDesktopMode.CANOPY
        if (!showing && preparedCanopyEmpty.isEmpty()) return
        // Retain only already requested empty-page rasters on a populated track.
        // They remain non-interactive, and never participate in the track's orbit.
        if (!showing && enabled && state.mode == ShellDesktopMode.TILED && !empty) {
            for (page in canopyEmptyPages.values) if (page.alpha != 0f) {
                page.alpha = 0f
                scene.invalidateMasks()
            }
            return
        }
        val workspaces = ShellCanopyWorkspace.entries
        val pages = when {
            !showing -> emptyList()
            workspaces.all { (it in preparedCanopyEmpty) == state.topology.canopyByWorkspace[it].isNullOrEmpty() } -> preparedCanopyEmpty
            else -> workspaces.filter { state.topology.canopyByWorkspace[it].isNullOrEmpty() }
        }
        if (preparedCanopyEmpty !== pages) preparedCanopyEmpty = pages
        for((workspace,page) in canopyEmptyPages) {
            val before=page.alpha
            val sample=if(workspace in pages)scene.scheduler.canopyPagePresentation(workspace,pose) else null
            val position=sample?.first ?: pose
            page.alpha=if(workspace !in pages)0f else sample?.second ?: if(workspace==state.activeCanopy)1f else 0f
            val changed=scene.setPanelTransform(page.anchor,position.position,Vector3(position.scale),position.rotation)
            if(changed && page.alpha>.001f || (before>.001f)!=(page.alpha>.001f))scene.invalidateMasks()
        }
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
        pointerMarginLease.close()
        bindLease.close()
        barOcclusion.dispose(); menuOcclusion.dispose(); operationsOcclusion.dispose(); emptyOcclusion.dispose(); tooltipOcclusion.dispose(); desktopBadgeOcclusion.dispose()
        active = false
        canopyEmptyPages.values.forEach {page ->page.occlusion.dispose();page.anchor.destroy()}
        root.destroy()
    }
}
