package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.round

internal data class NavigationMouseAim(val eye: Vector3, val point: Offset)

internal enum class NavigationOperationPage {
    SPACE_MANAGEMENT, INPUT_SETTINGS, CUSTOMIZE, EXIT_WORKSPACE;

    val rootHeight get() = when (this) {
        SPACE_MANAGEMENT -> ShellNavigationBar.OperationHomeHeight
        EXIT_WORKSPACE -> ShellNavigationBar.OperationHeight
        else -> ShellNavigationBar.OperationSettingsHeight
    }
}

internal enum class NavigationShortcutPage(val label: Int) {
    APPS(R.string.full_navigation_quick_launch), WIDGETS(R.string.full_navigation_widgets),
}

internal class ShellNavigationBar {
    val visual = ModelOcclusionVisual()
    private var mouseBounds = OrbBounds
    var utilityOffsetX by mutableFloatStateOf(0f)
        private set
    val utilityPosition get() = Vector3(utilityOffsetX * WidthMeters / Width.value, SurfaceOffsetY, 0f) + backgroundOffset
    val utilityRailPosition get() = NavigationCardGeometry.local(NavigationUtilityLayout.attachmentCenter + Offset(utilityOffsetX, 0f)) + backgroundOffset
    val utilityGlassPosition get() = NavigationCardGeometry.local(NavigationUtilityLayout.attachmentCenter + Offset(utilityOffsetX, 0f), -.025f) + backgroundOffset
    var quickActions by mutableStateOf(NavigationQuickAction.defaultPinned)
        private set
    var shortcutPage by mutableStateOf(NavigationShortcutPage.APPS)
    val utilityRailHitPolygons by derivedStateOf {
        NavigationUtilityLayout.slots(quickActions.size).map { slot ->
            slot.navigationOutline().map { Offset(it.x / NavigationUtilityLayout.Width, 1f - it.y / NavigationUtilityLayout.Height) }
        }
    }
    fun updateQuickActions(actions: List<NavigationQuickAction>) {
        val ordered=NavigationQuickAction.ordered(actions)
        if (quickActions != ordered) { quickActions = ordered; observeUtilityHover(null) }
    }
    var hoveredUtility by mutableStateOf<Int?>(null)
        private set
    var tooltipLabel by mutableStateOf<Int?>(null)
        private set
    private var tooltipY by mutableFloatStateOf(NavigationUtilityLayout.attachmentCenter.y)
    var utilityTooltipAlpha by mutableFloatStateOf(0f)
    val utilityTooltipPosition get() = NavigationCardGeometry.local(Offset(
        NavigationUtilityLayout.Left + utilityOffsetX - 8f - UtilityTooltipWidth.value / 2f, tooltipY), .008f)

    fun observeUtilityHover(index: Int?) {
        if (hoveredUtility == index) return
        hoveredUtility = index
        if (index != null) {
            tooltipLabel = NavigationUtilityLayout.items(quickActions)[index].labelRes
            tooltipY = NavigationUtilityLayout.globalY(NavigationUtilityLayout.slots(quickActions.size)[index].center.y)
        }
    }

    private var mousePoint: Offset? = null
    var hoveredCard by mutableStateOf<NavigationCardKey?>(null)
        private set
    var previewAim by mutableStateOf<NavigationMouseAim?>(null)
        private set
    var extracting by mutableStateOf<NavigationCardKey.Window?>(null)
        private set
    val cardInputEnabled get() = backgroundInputEnabled && extracting == null
    fun cardInputEnabled(id: NavigationCardKey) = cardInputEnabled && id in readyCards &&
        presentedCardFaces.any { it.id == id && !it.entering }
    var previewTitle by mutableStateOf<String?>(null)
        private set
    var titleAlpha = 0f
        private set
    var titlePosition = NavigationCardGeometry.local(Offset(Width.value / 2f, 82f), .008f)
        private set
    private val revealMotion = ShellScalarMotion(0f)
    var revealProgress by mutableFloatStateOf(0f)
        private set
    val controlsReady get() = revealProgress >= .52f
    var expanded by mutableStateOf(false)
        private set
    var pointerCloseArmed by mutableStateOf(false)
        private set
    // One scalar owns both the background descent and upper operation face.
    private val operationMotion = ShellScalarMotion(0f)
    var operationProgress by mutableFloatStateOf(0f)
        private set
    var operationOpen by mutableStateOf(false)
        private set
    var operationPage by mutableStateOf(NavigationOperationPage.SPACE_MANAGEMENT)
        private set
    var operationHeight by mutableStateOf(OperationHomeHeight)
        private set
    val operationFading by derivedStateOf(structuralEqualityPolicy()) { !operationOpen && operationProgress > 0f }
    val backgroundInputEnabled by derivedStateOf(structuralEqualityPolicy()) {
        expanded && controlsReady && !operationOpen && operationProgress < .08f
    }
    val operationInputEnabled get() = expanded && controlsReady && operationOpen && operationProgress >= .5f
    val backgroundAlpha get() = 1f - .44f * operationProgress
    val backgroundOffset get() = Vector3(0f, -.052f * operationProgress, -.115f * operationProgress)
    fun backgroundPose(pose: NavigationCardPose) = pose.copy(center = pose.center + NavigationCardGeometry.pixels(backgroundOffset),
        depth = pose.depth + backgroundOffset.z)
    val operationPosition get() = NavigationCardGeometry.local(OperationCenter + Offset(0f, (1f-operationProgress)*15f),
        .105f * operationProgress)
    /** Update from the measured Compose face, including descendant-only animation layouts. */
    fun presentOperationHeight(height: Dp) { operationHeight = height }
    val operationHitPolygons by derivedStateOf {
        val height = operationHeight.value
        listOf(navigationRoundedOutline(OperationWidth.value, height, OperationCorner.value)
            .map { Offset(.5f+it.x/OperationWidth.value, .5f-it.y/OperationHeight.value) })
    }
    fun invokeQuickAction(action: NavigationQuickAction, onToggleDragScroll: () -> Unit = {}, onToggleGazeCursor: () -> Unit) {
        when (action) {
            NavigationQuickAction.KEEP_OPEN -> toggleAlwaysVisible()
            NavigationQuickAction.SPACE_MANAGEMENT -> openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
            NavigationQuickAction.INPUT_SETTINGS -> openOperation(NavigationOperationPage.INPUT_SETTINGS)
            NavigationQuickAction.GAZE_CURSOR -> onToggleGazeCursor()
            NavigationQuickAction.DRAG_SCROLL -> onToggleDragScroll()
            NavigationQuickAction.EXIT_WORKSPACE -> openOperation(NavigationOperationPage.EXIT_WORKSPACE)
        }
    }
    fun openOperation(page: NavigationOperationPage) = ModelRenderTrace.section("ss.nav.operation.open") {
        operationPage = page
        if (!operationOpen) operationHeight = page.rootHeight
        operationOpen = true
        clearCardPointer()
        clearPreviewTitle()
        observeUtilityHover(null)
    }
    fun closeOperation() { operationOpen = false }
    fun navigationInputEnabled(key: Any?): Boolean = when (key) {
        KEY, SHORTCUTS_KEY, UTILITY_RAIL_KEY -> backgroundInputEnabled
        OPERATION_KEY -> operationInputEnabled
        is NavigationCardKey -> cardInputEnabled(key)
        else -> true
    }
    private var pressed by mutableStateOf(false)
    var framePressed: Boolean
        get() = pressed
        set(value) {
            if (pressed == value) return
            pressed = value
            orbVisual?.pressed(value)
        }
    var mouseInside by mutableStateOf(false)
        private set
    private var mouseOnOrb = false
    var alwaysVisible by mutableStateOf(false)
        private set
    var presentation: ModelWindow? = null
        private set
    var orb: Entity? = null
        private set
    private var orbVisual: ShellNavigationOrb? = null
    private var orbHitLease: AutoCloseable? = null
    private var pointerMargin: ModelHitPlanes.PointerMargin? = null
    var cardRecords by mutableStateOf(emptyMap<NavigationCardKey, WindowRecord?>())
    var readyCards by mutableStateOf(emptySet<NavigationCardKey>())
    var cardFaces = emptyList<NavigationCardFace>()
    var presentedCardFaces = emptyList<NavigationCardFace>()
    var cardOcclusion = emptyMap<Any, List<List<Offset>>>()
        private set
    private var occlusionFaces = emptyList<NavigationOcclusionFace>()
    private var occlusionEyes = emptyList<Vector3>()
    fun updateCardOcclusion(faces: List<NavigationOcclusionFace>, eyes: List<Vector3>) {
        val sampledEyes = eyes.map { eye ->
            Vector3(round(eye.x * 500f) / 500f, round(eye.y * 500f) / 500f,
                round(eye.z * 500f) / 500f)
        }
        if (occlusionFaces == faces && occlusionEyes == sampledEyes) return
        occlusionFaces = faces
        occlusionEyes = sampledEyes
        cardOcclusion = navigationCardOcclusions(faces, sampledEyes)
    }

    fun nearMouse(point: Offset): Boolean = (if (expanded) mouseBounds else OrbBounds.inflate(10f)).contains(point)

    fun cardAt(aim: NavigationMouseAim): NavigationCardFace? =
        presentedCardFaces.lastOrNull { !it.entering && it.pose.contains(aim) }

    val mousePreviewInFlight get() =
        previewAim != null && presentedCardFaces.any { it.id == hoveredCard && !it.previewSettled }
    val hasOverflowCardSurface get() = cardRecords.size == NavigationFanLayout.VisibleCards
    var overflowCardReady by mutableStateOf(false)
    var overflowCard: NavigationOverflowCard? = null
    var fanEye by mutableStateOf(Vector3(0f, .35f, 1.6f))
        private set

    private var entranceFade: EnvironmentFade? = null
    private var entranceShown = false

    fun beginEntryFade(scene: ImmersiveScene) {
        entranceFade = null
        entranceShown = false
        presentation?.let { scene.scheduler.setAlpha(it.poseTarget, 0f) }
    }

    fun finishEntryFade(scene: ImmersiveScene) {
        entranceFade = null
        entranceShown = true
        presentation?.let { scene.scheduler.setAlpha(it.poseTarget, 1f) }
    }

    fun tickEntryFade(scene: ImmersiveScene, time: Long, frameReady: Boolean, reduced: Boolean) {
        val window = presentation ?: return
        if (entranceShown || !frameReady || !window.placed || !window.root.enabledInHierarchy) return
        val alpha = if (reduced) 1f else (entranceFade ?: EnvironmentFade(durationMillis = 360L)
            .also { entranceFade = it }).advance(time)
        if (alpha == 1f) finishEntryFade(scene)
        else scene.scheduler.setAlpha(window.poseTarget, alpha)
    }

    fun mount(scene: ImmersiveScene, width: Int, height: Int): ModelWindow {
        presentation?.let { return it }
        val metresPerDp = WidthMeters / Width.value
        val window = ModelWindow(Window, scene, LinuxWindowSizing(width, height), -3, {}, persistent = true,
            initialWidthM = WidthMeters, initialDesktopAlpha = 0f)
        presentation = window
        window.placeInitially()

        val sphere = Entity()
        window.root.addChild(sphere)
        val orbCenter = NavigationCardGeometry.local(OrbCenterPoint)
        if(scene.onboarding.active)scene.onboarding.initialNavigationPose(orbCenter)?.let {
            scene.presentOnboardingNavigation(window,it)
        }
        sphere.components.get<TransformComponent>()!!.position = orbCenter
        scene.targets[sphere] = ModelHit(window, ModelControl.DRAG)
        val diameter = OrbDiameter.value * metresPerDp
        val geometry = ModelGeometry((width * (OrbDiameter / Width)).toInt(),
            (height * (OrbDiameter / Height)).toInt(), 1, diameter, diameter)
        orbHitLease = scene.hitPlanes.register("navigation-orb", Window, sphere, { geometry },
            { window.placed && window.root.enabledInHierarchy &&
                (if (scene.onboarding.active) scene.onboarding.navigationMoveEnabled else window.desktopAlpha > .15f) }, { 1L },
            fullShape = { listOf(ShapeResource.createSphere(it.widthM / 2)) }, depthM = diameter)
        pointerMargin = scene.hitPlanes.PointerMargin(window.root, Window) {
            expanded && window.placed && window.root.enabledInHierarchy && scene.panelVisible(KEY)
        }
        placePointerMargin()
        orb = sphere
        orbVisual = ShellNavigationOrb(scene, window.root, orbCenter, diameter)
        return window
    }

    fun ownsOrb(entity: Entity?) = entity != null && entity == orb

    fun toggle(pointer: Boolean) {
        if (expanded) collapse() else open(pointer)
    }

    fun open(pointer: Boolean) {
        mousePoint = if (pointer) OrbBounds.center else null
        pointerCloseArmed = pointer
        mouseInside = pointer
        expanded = true
    }

    fun tickOrb(time: Long, pointer: Boolean, gazeTarget: Entity?, reducedMotion: Boolean, viewer: Vector3?, lessonLayout: Boolean=false) {
        revealMotion.target(if (expanded) 1f else 0f, time,response=if(lessonLayout && !reducedMotion)10.0 else ShellMotion.OMEGA)
        revealMotion.tick(time)
        revealProgress = revealMotion.value.coerceIn(0f, 1f)
        operationMotion.target(if (operationOpen && expanded) 1f else 0f, time, reducedMotion)
        operationMotion.tick(time)
        operationProgress = operationMotion.value.coerceIn(0f, 1f)
        val targeted = if (pointer) mouseOnOrb else ownsOrb(gazeTarget)
        orbVisual?.tick(time, targeted, framePressed, reducedMotion, viewer)
        if (revealProgress > 0f && viewer != null) {
            val eye = presentation?.root?.convertPositionFrom(viewer, null) ?: return
            val delta = eye - fanEye
            if (maxOf(abs(delta.x), abs(delta.y), abs(delta.z)) >= .025f) fanEye = eye
        }
    }

    fun clearOrbHover() { mouseOnOrb = false }

    fun clearCardPointer() {
        hoveredCard = null
        previewAim = null
    }

    fun selectCard(id: NavigationCardKey.Window) { extracting = id }

    fun finishExtraction() { extracting = null }

    fun observeGazeCard(id: NavigationCardKey?) {
        hoveredCard = id.takeIf {cardInputEnabled}
        previewAim = null
    }

    fun toggleAlwaysVisible() { alwaysVisible = !alwaysVisible }

    fun observeMouse(overOrb: Boolean, point: Offset, card: NavigationCardKey? = null, aim: NavigationMouseAim? = null) {
        mouseOnOrb = overOrb
        if (!expanded) return
        val hovering = card.takeIf {cardInputEnabled && !overOrb}
        if (hovering == null) clearCardPointer()
        else {
            if (hovering != hoveredCard || previewAim == null) previewAim = aim
            hoveredCard = hovering
        }
        mousePoint = if (overOrb) OrbBounds.center else point
        updateMousePresence()
    }

    fun leaveMouseWindow() {
        clearOrbHover()
        clearCardPointer()
        mousePoint = null
        mouseInside = false
    }

    private fun updateMousePresence() {
        val point = mousePoint ?: return
        mouseInside = mouseBounds.contains(point)
        if (mouseInside) pointerCloseArmed = true
    }

    fun clearMousePresence() {
        leaveMouseWindow()
        pointerCloseArmed = false
    }

    fun collapse() {
        expanded = false
        closeOperation()
        clearCardPointer()
        clearPreviewTitle()
        observeUtilityHover(null)
        mousePoint = null
        pointerCloseArmed = false
        mouseInside = false
    }

    fun resetOnboardingPanel() {
        collapse()
        revealMotion.target(0f,0L,reduced=true)
        revealProgress=0f
        operationMotion.target(0f,0L,reduced=true)
        operationProgress=0f
    }

    fun setPreviewTitle(title: String?, fanCrown: Float, alpha: Float) {
        previewTitle = title
        titleAlpha = if (title == null) 0f else alpha
        titlePosition = NavigationCardGeometry.local(Offset(Width.value / 2f, fanCrown - 110f), .008f)
    }

    fun clearPreviewTitle() {
        previewTitle = null
        titleAlpha = 0f
    }

    fun setFootprints(cards: List<List<Offset>>, deckLeft: Float = Float.POSITIVE_INFINITY) {
        val rail = NavigationUtilityLayout.bounds(quickActions.size)
        utilityOffsetX = minOf(0f, deckLeft - rail.right - 12f)
        val outlines = listOf(rail.navigationOutline().map { it+Offset(utilityOffsetX, 0f) }) +
            cards + listOf(ShortcutBounds.navigationOutline())
        val points = outlines.flatten() + if (operationOpen || operationProgress > 0f) {
            val center = OperationCenter
            val home = Rect(center.x-OperationWidth.value/2f,center.y-OperationHeight.value/2f,
                center.x+OperationWidth.value/2f,center.y+OperationHeight.value/2f).navigationOutline()
            home.map { NavigationCardGeometry.project(NavigationCardGeometry.local(it, .105f), fanEye) }
        } else emptyList()
        // The surrounding margin observes departures without extending the group boundary.
        mouseBounds = Rect(minOf(OrbBounds.left, points.minOf { it.x }),
            minOf(OrbBounds.top, points.minOf { it.y }), maxOf(OrbBounds.right, points.maxOf { it.x }),
            maxOf(OrbBounds.bottom, points.maxOf { it.y })).inflate(10f)
        placePointerMargin()
        // Card motion may bring the area to a stationary pointer, but only a sampled move leaves it.
        if (mousePoint?.let(mouseBounds::contains) == true) updateMousePresence()
    }

    private fun placePointerMargin() {
        val scale = WidthMeters / Width.value
        pointerMargin?.place(NavigationCardGeometry.local(mouseBounds.center),
            mouseBounds.width * scale, mouseBounds.height * scale)
    }

    fun close() {
        pointerMargin?.close()
        pointerMargin = null
        orbHitLease?.close()
        orbHitLease = null
        orbVisual?.close()
        orbVisual = null
        presentation?.close()
        presentation = null
        entranceFade = null
        entranceShown = false
        orb = null
    }

    companion object {
        const val KEY = "workspace-global-navigation"
        const val UTILITY_GLASS_KEY = "workspace-navigation-utility-glass"
        const val UTILITY_TOOLTIP_KEY = "workspace-navigation-utility-tooltip"
        const val SHORTCUTS_KEY = "workspace-navigation-shortcuts"
        const val SHORTCUTS_GLASS_KEY = "workspace-navigation-shortcuts-glass"
        const val TITLE_KEY = "workspace-navigation-title"
        const val OPERATION_KEY = "workspace-navigation-operation"
        const val UTILITY_RAIL_KEY = "workspace-navigation-utility-rail"
        const val OVERFLOW_CARD_KEY = "workspace-navigation-overflow-card"
        val Window = WindowId(KEY)
        val Height = 382.dp
        val Width = 504.dp
        val OrbCenter = Height - 40.dp
        val OrbCenterPoint = Offset(Width.value / 2f, OrbCenter.value)
        val EmptyDeckBounds = Rect(Width.value / 2f - 110f, 172f, Width.value / 2f + 110f, 242f)
        val OrbDiameter = 54.dp
        val UtilityGlassWidth = NavigationUtilityLayout.Width.dp
        val UtilityGlassHeight = NavigationUtilityLayout.Height.dp
        val UtilityTooltipWidth = 160.dp
        val UtilityTooltipHeight = 44.dp
        val ShortcutWidth = 240.dp
        val ShortcutHeight = 310.dp
        val ShortcutBounds = Rect(470f, 54f, 470f + ShortcutWidth.value, 54f + ShortcutHeight.value)
        val ShortcutPosition get() = NavigationCardGeometry.local(ShortcutBounds.center)
        // Icons are on their original input plane; the frosted plate is a separate visual plane behind them.
        val ShortcutGlassPosition get() = NavigationCardGeometry.local(ShortcutBounds.center, -.025f)
        val ShortcutCorner = 16.dp
        val ShortcutHitPolygons = listOf(navigationRoundedOutline(
            ShortcutWidth.value, ShortcutHeight.value, ShortcutCorner.value,
        ).map { Offset(.5f + it.x / ShortcutWidth.value, .5f - it.y / ShortcutHeight.value) })
        val OperationWidth = 460.dp
        val OperationHeight = 354.dp
        val OperationHomeHeight = 188.dp
        val OperationSettingsHeight = 216.dp
        val OperationCorner = 20.dp
        val OperationCenter = Offset(352f, 190f)
        val TitleWidth = 336.dp
        val TitleHeight = 52.dp
        const val WidthMeters = 1.04625f
        val SurfaceOffsetY = (OrbCenter - Height / 2 + 6.dp).value * WidthMeters / Width.value
        private val OrbBounds = Rect(OrbCenterPoint, OrbDiameter.value / 2)
    }
}

@Composable
internal fun ShellNavigationSurface(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.KEY, null, inputEnabled = false)
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val quickPreferences = remember(provider) { provider.navigationQuickState }
    val quickState = quickPreferences.collectAsStateWithLifecycle(initialValue = NavigationQuickState())
    val tutorial = scene.onboarding.active
    val pinned = if (tutorial) NavigationQuickAction.defaultPinned else remember(quickState) {
        derivedStateOf(structuralEqualityPolicy()) { quickState.value.pinned }
    }.value
    SideEffect { bar.updateQuickActions(pinned) }
    val records = scene.host.registry.windows.collectAsStateWithLifecycle()
    val metadata = scene.host.workspace.metadata
    val revision = metadata.revisions.collectAsStateWithLifecycle()
    val minimized by remember(scene, metadata, tutorial, records, revision) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (tutorial) scene.onboarding.demoIds.filter { scene.windows[it]?.minimized == true }
            else {
                // A layout commit also advances the metadata revision. Only a changed deck affects the fan.
                revision.value
                buildList {
                    records.value.values.forEach { record ->
                        if (record.parentId == PARENT_ID_MAIN && record.state != WindowState.CLOSING &&
                            record.state != WindowState.CLOSED && metadata.get(record.windowId, ShellMetadata.windowOptions)?.minimized == true) {
                            add(record.windowId)
                        }
                    }
                }
            }
        }
    }
    val background by provider.backgroundApps.items.collectAsStateWithLifecycle(initialValue = emptyList())
    var previous by remember { mutableStateOf(emptyList<NavigationCardKey>()) }
    val order = remember(minimized, background, tutorial, previous) {
        val live = linkedSetOf<NavigationCardKey>()
        minimized.mapTo(live) { NavigationCardKey.Window(it) }
        if (!tutorial) background.mapTo(live) { NavigationCardKey.Background(it) }
        previous.filter { live.remove(it) } + live
    }
    val visibleOrder = remember(order) { visibleNavigationCards(order) }
    val expanded = bar.expanded
    val full = visibleOrder.size == NavigationFanLayout.VisibleCards
    val overflowInsertions = remember(expanded, full) {
        if (expanded && full) Channel<Unit>(Channel.CONFLATED) else null
    }
    SideEffect {
        if (overflowInsertions != null && hasNewNavigationOverflow(previous, order)) overflowInsertions.trySend(Unit)
        previous = order
    }

    val pressed = bar.framePressed
    val alwaysVisible = bar.alwaysVisible
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val extracting = bar.extracting
    val extraction = remember(extracting) { Animatable(0f) }
    val latestOrder by rememberUpdatedState(order)
    LaunchedEffect(extracting) {
        val key = extracting ?: return@LaunchedEffect
        val id = key.id
        extraction.animateTo(1f, tween(if (reducedMotion) 90 else 260))
        if (key in latestOrder) {
            val transitions = scene.shell.transitions
            val previous = transitions.transitionId
            val accepted = scene.restore(id)
            val requested = transitions.transitionId
            if (accepted && requested != previous && transitions.preparing) {
                transitions.phases.first { transitions.transitionId != requested || !transitions.preparing }
            }
            if (accepted && scene.windowFocus.restoring(id)) {
                snapshotFlow { scene.windowFocus.restoring(id) }.first { !it }
            }
            val stillMinimized = if(tutorial)scene.windows[id]?.minimized==true else metadata.get(id, ShellMetadata.windowOptions)?.minimized == true
            if (stillMinimized && key in latestOrder) extraction.animateTo(0f, tween(if (reducedMotion) 90 else 155))
            else snapshotFlow { latestOrder }.first { key !in it }
        }
        bar.finishExtraction()
    }
    val shouldClose = !tutorial && expanded && bar.controlsReady && bar.pointerCloseArmed && !bar.mouseInside && !alwaysVisible &&
        !pressed && extracting == null && !scene.uiInput.capturesNavigation()
    LaunchedEffect(shouldClose) {
        if (shouldClose) {
            delay(5_000)
            bar.collapse()
        }
    }
    val progress = scene.onboarding.navigationPanelRevealProgress(bar.revealProgress)
    val enabled = bar.backgroundInputEnabled

    ModelRasterScope(raster) {
        ModelPresentationFrame(progress, order.isEmpty(), bar.utilityOffsetX)
        // design-style: transparent-root The utility column and cards have individual surfaces.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { bar.backgroundAlpha }) {
            if (progress > 0f) {
                val opacity = ((progress - .17f) / .83f).coerceIn(0f, 1f)
                if (order.isEmpty()) {
                    val bounds=ShellNavigationBar.EmptyDeckBounds
                    Box(Modifier.absoluteOffset((bounds.left-bar.utilityOffsetX).dp,bounds.top.dp)
                        .size(bounds.width.dp,bounds.height.dp).graphicsLayer { alpha = opacity }, contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.full_navigation_no_minimized), color = Color.White,
                            style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
                            textAlign = TextAlign.Center)
                    }
                }
                // Resize/readiness updates of live windows must not rebuild the minimized fan.
                val visibleRecords by remember(visibleOrder, records) {
                    derivedStateOf(structuralEqualityPolicy()) {
                        visibleOrder.associateWith { key -> (key as? NavigationCardKey.Window)?.let { records.value[it.id] } }
                    }
                }
                ShellNavigationFan(visibleOrder, visibleRecords, bar, progress, reducedMotion,
                    enabled, extracting, extraction.value, overflowInsertions)
            }
        }
    }
}

/** Non-interactive label sits outside the rail, never on top of the fan. */
@Composable
internal fun ShellNavigationUtilityTooltip(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.UTILITY_TOOLTIP_KEY, null, inputEnabled = false)
    val label = bar.tooltipLabel
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val alpha by animateFloatAsState(if (bar.hoveredUtility != null && bar.backgroundInputEnabled) 1f else 0f,
        tween(if (reducedMotion) 90 else 150), label = "navigation-utility-tooltip")
    SideEffect { bar.utilityTooltipAlpha = alpha }
    ModelRasterScope(raster) {
        ModelPresentationFrame(label, alpha)
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { alpha },
            contentAlignment = Alignment.CenterEnd) {
            if (label != null) Text(stringResource(label),
                modifier = Modifier.padding(end = 12.dp).graphicsLayer {
                    translationX = if (reducedMotion) 0f else (1f - alpha) * 8.dp.toPx()
                }, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        }
    }
}

/** The Stage consumes continuous opacity; only mounting or removing the face changes its pixels. */
@Composable
internal fun ImmersiveScene.navigationPanelShown(): Boolean = remember(this) {
    derivedStateOf(structuralEqualityPolicy()) { onboarding.navigationPanelRevealProgress(navigationBar.revealProgress) > 0f }
}.value

internal fun ImmersiveScene.navigationBackgroundOpacity(): Float {
    val progress = onboarding.navigationPanelRevealProgress(navigationBar.revealProgress)
    return ((progress - .17f) / .83f).coerceIn(0f, 1f) * navigationBar.backgroundAlpha
}

@Composable
internal fun ShellNavigationShortcuts(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.SHORTCUTS_KEY, null)
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val shown = scene.navigationPanelShown()
    val tutorial=scene.onboarding.active
    val enabled = bar.backgroundInputEnabled && (scene.acceptsInput || scene.onboarding.launchEnabled)
    val page = bar.shortcutPage
    val reducedMotion = provider.desktopPreferences.reducedMotion
    ModelRasterScope(raster) {
        ModelPresentationFrame(shown, enabled, page, reducedMotion, tutorial, scene.onboarding.shortcutAlpha)
        if (shown) {
            val pages = rememberSaveableStateHolder()
            Column(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster, alpha = scene::navigationBackgroundOpacity)
                .clip(RoundedCornerShape(ShellNavigationBar.ShortcutCorner))) {
                if(tutorial) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp).padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        for(target in NavigationShortcutPage.entries) {
                            NavigationShortcutTab(stringResource(target.label),target==NavigationShortcutPage.APPS,false,reducedMotion,Modifier.weight(1f)) {}
                        }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer {alpha=scene.onboarding.shortcutAlpha}) {
                        provider.NavigationOnboardingShortcut(enabled,reducedMotion,scene.onboarding::recordShortcutIcon,scene.onboarding::openDemo)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (target in NavigationShortcutPage.entries) {
                            NavigationShortcutTab(stringResource(target.label), page == target, enabled, reducedMotion,
                                Modifier.weight(1f)) { bar.shortcutPage = target }
                        }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        pages.SaveableStateProvider(page.name) {
                            when (page) {
                                NavigationShortcutPage.APPS -> provider.NavigationAppShortcuts(enabled) {
                                    if (scene.acceptsInput) scene.host.openImmersiveAppCenter()
                                }
                                NavigationShortcutPage.WIDGETS -> provider.NavigationWidgetShortcuts(enabled, reducedMotion)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Text tabs share navigation ink and motion; no separate opaque segment or rectangular indication. */
@Composable
private fun NavigationShortcutTab(label: String, selected: Boolean, enabled: Boolean, reducedMotion: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val motion = rememberWorkspaceCardMotion(interactions, enabled)
    Box(modifier.height(38.dp).then(motion.hitRegion).semantics { this.selected = selected }
        .clickable(enabled = enabled, role = Role.Tab, interactionSource = interactions, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Column(motion.transform(hoverScale = if (reducedMotion) .02f else .08f,
            hoverLift = if (reducedMotion) 0.dp else 2.dp, pressScale = .07f),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = if (selected) navigationRailBlue else Color.White.copy(alpha = .8f),
                style = PicoTheme.typography.bodySmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.size(22.dp, 2.dp).clip(RoundedCornerShape(1.dp))
                .drawBehind { drawRect(if (selected) navigationRailBlue else Color.Transparent) })
        }
    }
}

/** The glass is only a visual leaf; scrolling, clicks and sorting belong to the foreground. */
@Composable
internal fun ShellNavigationShortcutsGlass(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.SHORTCUTS_GLASS_KEY, null, inputEnabled = false)
    val shown = scene.navigationPanelShown()
    ModelRasterScope(raster) {
        ModelPresentationFrame(shown)
        if (shown) {
            val shape = RoundedCornerShape(ShellNavigationBar.ShortcutCorner)
            Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster, alpha = scene::navigationBackgroundOpacity)
                .clip(shape).workspaceClearGlassBackground(ShellNavigationBar.ShortcutCorner))
        }
    }
}

@Composable
internal fun ShellNavigationTitle(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.TITLE_KEY, null, inputEnabled = false)
    val title = bar.previewTitle
    ModelRasterScope(raster) {
        ModelPresentationFrame(title)
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { bar.titleAlpha },
            contentAlignment = Alignment.Center) {
            if (title != null) Text(title, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = PicoTheme.typography.titleSmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        }
    }
}

@Composable
internal fun NavigationRailButton(label: String, icon: Int, modifier: Modifier, enabled: Boolean,
    selected: Boolean?, opacity: Float, reducedMotion: Boolean, onClick: () -> Unit) =
    NavigationRailButton(label, icon, modifier, enabled, selected, opacity, reducedMotion, 26.dp, onClick)

@Composable
internal fun NavigationRailButton(label: String, icon: Int, modifier: Modifier, enabled: Boolean,
    selected: Boolean?, opacity: Float, reducedMotion: Boolean, iconSize: Dp, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val motion = rememberWorkspaceCardMotion(interactions, enabled)
    val glow = remember(selected) {
        Brush.radialGradient(listOf(if (selected == true) navigationRailBlue.copy(alpha = .55f) else Color.White.copy(alpha = .5f),
            Color.Transparent))
    }
    val semantics = Modifier.semantics {
        contentDescription = label
        if (selected != null) toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
    }
    Box(modifier.then(motion.hitRegion).then(semantics).clickable(enabled = enabled,
        role = if (selected == null) androidx.compose.ui.semantics.Role.Button else androidx.compose.ui.semantics.Role.Switch,
        interactionSource = interactions, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = opacity
            translationY = if (reducedMotion) 0f else (1f - opacity) * 5.dp.toPx()
        }.drawBehind {
            val glowAlpha = maxOf(motion.hoverProgress, if (selected == true) .8f else 0f)
            drawCircle(brush = glow, radius = size.minDimension / 2f, alpha = glowAlpha)
        }, contentAlignment = Alignment.Center) {
            Box(motion.transform(hoverScale = if (reducedMotion) .04f else .18f,
                hoverLift = if (reducedMotion) 0.dp else 3.dp, pressScale = .10f), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = Color.Black.copy(alpha = .55f),
                    modifier = Modifier.size(iconSize).offset(y = 1.dp))
                Icon(painterResource(icon), contentDescription = null,
                    tint = if (selected == true) navigationRailBlue else Color.White, modifier = Modifier.size(iconSize))
            }
        }
    }
}

private val navigationRailBlue = WorkspacePanelMaterial.clearGlassSelected
