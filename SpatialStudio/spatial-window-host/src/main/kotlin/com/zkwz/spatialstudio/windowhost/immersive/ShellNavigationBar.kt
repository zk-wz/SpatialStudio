package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.round

internal data class NavigationMouseAim(val eye: Vector3, val point: Offset)

internal class ShellNavigationBar(val showDebugWindowButton: Boolean = false) {
    val visual = ModelOcclusionVisual()
    var hitPolygons = emptyList<List<Offset>>()
    private var mouseBounds = OrbBounds
    var utilityOffsetX by mutableFloatStateOf(0f)
        private set
    val utilityPosition get() = Vector3(utilityOffsetX * WidthMeters / Width.value, SurfaceOffsetY, 0f)
    val utilityGlassPosition get() = NavigationCardGeometry.local(NavigationUtilityLayout.bounds.center + Offset(utilityOffsetX, 0f), -.025f)
    var hoveredUtility by mutableStateOf<Int?>(null)
        private set
    var tooltipUtility by mutableStateOf<Int?>(null)
        private set
    var utilityTooltipAlpha by mutableFloatStateOf(0f)
    val utilityTooltipPosition get() = NavigationCardGeometry.local(Offset(
        NavigationUtilityLayout.bounds.left + utilityOffsetX - 8f - UtilityTooltipWidth.value / 2f,
        tooltipUtility?.let { NavigationUtilityLayout.slots[it].center.y } ?: NavigationUtilityLayout.bounds.center.y), .008f)

    fun observeUtilityHover(index: Int?) {
        hoveredUtility = index
        if (index != null) tooltipUtility = index
    }

    private var mousePoint: Offset? = null
    var hoveredCard by mutableStateOf<WindowId?>(null)
        private set
    var previewAim by mutableStateOf<NavigationMouseAim?>(null)
        private set
    var extracting by mutableStateOf<WindowId?>(null)
        private set
    val cardInputEnabled get() = expanded && controlsReady && extracting == null
    fun cardInputEnabled(id: WindowId) = cardInputEnabled && id in readyCards &&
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
    var framePressed by mutableStateOf(false)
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
    var cardRecords by mutableStateOf(emptyMap<WindowId, WindowRecord?>())
    var readyCards by mutableStateOf(emptySet<WindowId>())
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

    fun mount(scene: ImmersiveScene, width: Int, height: Int): ModelWindow {
        presentation?.let { return it }
        val metresPerDp = WidthMeters / Width.value
        val window = ModelWindow(Window, scene, LinuxWindowSizing(width, height), -3, {}, persistent = true,
            initialWidthM = WidthMeters)
        presentation = window
        window.placeInitially()

        val sphere = Entity()
        window.root.addChild(sphere)
        val orbCenter = NavigationCardGeometry.local(OrbCenterPoint)
        sphere.components.get<TransformComponent>()!!.position = orbCenter
        scene.targets[sphere] = ModelHit(window, ModelControl.DRAG)
        val diameter = OrbDiameter.value * metresPerDp
        val geometry = ModelGeometry((width * (OrbDiameter / Width)).toInt(),
            (height * (OrbDiameter / Height)).toInt(), 1, diameter, diameter)
        orbHitLease = scene.hitPlanes.register("navigation-orb", Window, sphere, { geometry },
            { window.placed && window.root.enabled }, { 1L },
            fullShape = { listOf(ShapeResource.createSphere(it.widthM / 2)) }, depthM = diameter)
        orb = sphere
        orbVisual = ShellNavigationOrb(scene, window.root, orbCenter, diameter)
        return window
    }

    fun ownsOrb(entity: Entity?) = entity != null && entity == orb

    fun open(pointer: Boolean) {
        mousePoint = if (pointer) OrbBounds.center else null
        pointerCloseArmed = pointer
        mouseInside = pointer
        expanded = true
    }

    fun tickOrb(time: Long, pointer: Boolean, gazeTarget: Entity?, reducedMotion: Boolean, viewer: Vector3?) {
        revealMotion.target(if (expanded) 1f else 0f, time)
        revealMotion.tick(time)
        revealProgress = revealMotion.value.coerceIn(0f, 1f)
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

    fun selectCard(id: WindowId) {
        if (cardInputEnabled(id)) extracting = id
    }

    fun finishExtraction() { extracting = null }

    fun observeGazeCard(id: WindowId?) {
        hoveredCard = id.takeIf {cardInputEnabled}
        previewAim = null
    }

    fun toggleAlwaysVisible() { alwaysVisible = !alwaysVisible }

    fun observeMouse(overOrb: Boolean, point: Offset, card: WindowId? = null, aim: NavigationMouseAim? = null) {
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
        clearCardPointer()
        clearPreviewTitle()
        observeUtilityHover(null)
        hitPolygons = emptyList()
        mousePoint = null
        pointerCloseArmed = false
        mouseInside = false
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

    fun setFootprints(cards: List<List<Offset>>, interactive: Boolean, deckLeft: Float = Float.POSITIVE_INFINITY) {
        val utilityRight = if (showDebugWindowButton) NavigationUtilityLayout.debugSlots.last().right else NavigationUtilityLayout.bounds.right
        utilityOffsetX = minOf(0f, deckLeft - utilityRight - 12f)
        val utilities = (NavigationUtilityLayout.slots + if (showDebugWindowButton) NavigationUtilityLayout.debugSlots else emptyList())
            .map(Rect::navigationOutline)
        val outlines = (utilities + listOf(NavigationUtilityLayout.bounds.navigationOutline()))
            .map {outline -> outline.map {it + Offset(utilityOffsetX, 0f)}} + cards + listOf(ShortcutBounds.navigationOutline())
        val points = outlines.flatten()
        // This passive envelope joins the controls without inserting any collision shapes in the gaps.
        mouseBounds = Rect(minOf(OrbBounds.left, points.minOf { it.x }),
            minOf(OrbBounds.top, points.minOf { it.y }), maxOf(OrbBounds.right, points.maxOf { it.x }),
            maxOf(OrbBounds.bottom, points.maxOf { it.y })).inflate(10f)
        // Card motion may bring the area to a stationary pointer, but only a sampled move leaves it.
        if (mousePoint?.let(mouseBounds::contains) == true) updateMousePresence()
        hitPolygons = if (interactive) utilities.map { outline ->
            outline.map { Offset(it.x / Width.value, 1f - it.y / Height.value) }
        } else emptyList()
    }

    fun close() {
        orbHitLease?.close()
        orbHitLease = null
        orbVisual?.close()
        orbVisual = null
        presentation?.close()
        presentation = null
        orb = null
    }

    companion object {
        const val KEY = "workspace-global-navigation"
        const val UTILITY_GLASS_KEY = "workspace-navigation-utility-glass"
        const val UTILITY_TOOLTIP_KEY = "workspace-navigation-utility-tooltip"
        const val SHORTCUTS_KEY = "workspace-navigation-shortcuts"
        const val SHORTCUTS_GLASS_KEY = "workspace-navigation-shortcuts-glass"
        const val TITLE_KEY = "workspace-navigation-title"
        const val OVERFLOW_CARD_KEY = "workspace-navigation-overflow-card"
        val Window = WindowId(KEY)
        val Height = 382.dp
        val Width = 504.dp
        val OrbCenter = Height - 40.dp
        val OrbCenterPoint = Offset(Width.value / 2f, OrbCenter.value)
        val OrbDiameter = 54.dp
        val UtilityGlassWidth = NavigationUtilityLayout.bounds.width.dp
        val UtilityGlassHeight = NavigationUtilityLayout.bounds.height.dp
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
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.KEY, null)
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val metadata = scene.host.workspace.metadata
    val revision by metadata.revisions.collectAsStateWithLifecycle()
    val homeMinimized = scene.windows[ImmersiveScene.MANAGEMENT_ID]?.minimized == true
    val minimized = remember(records, revision, homeMinimized) {
        buildList {
            records.values.forEach { record ->
                if (record.parentId == PARENT_ID_MAIN && record.state != WindowState.CLOSING &&
                    record.state != WindowState.CLOSED && metadata.get(record.windowId, ShellMetadata.windowOptions)?.minimized == true) {
                    add(record.windowId)
                }
            }
            if (homeMinimized) add(ImmersiveScene.MANAGEMENT_ID)
        }
    }
    var previous by remember { mutableStateOf(emptyList<WindowId>()) }
    val order = remember(minimized, previous) {
        val live = minimized.toSet()
        previous.filter { it in live } + minimized.filterNot { it in previous }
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
        val id = extracting ?: return@LaunchedEffect
        extraction.animateTo(1f, tween(if (reducedMotion) 90 else 260))
        if (id in latestOrder) {
            val transitions = scene.shell.transitions
            val previous = transitions.transitionId
            val accepted = if (id == ImmersiveScene.MANAGEMENT_ID) scene.revealNavigationHome() else scene.restore(id)
            val requested = transitions.transitionId
            if (accepted && requested != previous && transitions.preparing) {
                transitions.phases.first { transitions.transitionId != requested || !transitions.preparing }
            }
            if (accepted && scene.windowFocus.restoring(id)) {
                snapshotFlow { scene.windowFocus.restoring(id) }.first { !it }
            }
            val stillMinimized = if (id == ImmersiveScene.MANAGEMENT_ID) {
                scene.windows[id]?.minimized == true
            } else {
                metadata.get(id, ShellMetadata.windowOptions)?.minimized == true
            }
            if (stillMinimized && id in latestOrder) extraction.animateTo(0f, tween(if (reducedMotion) 90 else 155))
            else snapshotFlow { latestOrder }.first { id !in it }
        }
        bar.finishExtraction()
    }
    val shouldClose = expanded && bar.controlsReady && bar.pointerCloseArmed && !bar.mouseInside && !alwaysVisible &&
        !pressed && extracting == null && !scene.uiInput.capturesNavigation()
    LaunchedEffect(shouldClose) {
        if (shouldClose) {
            delay(5_000)
            bar.collapse()
        }
    }
    val progress = bar.revealProgress
    val enabled = expanded && bar.controlsReady
    val density = LocalDensity.current
    val pointer = if (scene.host.workspace.inputSource == WorkspaceInputSource.POINTER) raster.hoverPosition else raster.gazePosition
    val utilityHover = if (enabled) pointer?.let {
        val local = it - raster.inputOrigin
        NavigationUtilityLayout.slotAt(with(density) { Offset(local.x.toDp().value, local.y.toDp().value) })
    } else null
    SideEffect { bar.observeUtilityHover(utilityHover) }
    val focusDebugAvailable = bar.showDebugWindowButton && scene.windowFocus.debugTarget() != null
    val settingsTitle = stringResource(R.string.full_navigation_settings)
    val modelPlacementTitle = stringResource(R.string.full_navigation_library)

    ModelRasterScope(raster) {
        ModelPresentationFrame(progress, pressed, alwaysVisible, focusDebugAvailable, order.isEmpty(), bar.utilityOffsetX)
        // design-style: transparent-root The utility column and cards have individual surfaces.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { 1f }) {
            if (progress > 0f) {
                val opacity = ((progress - .17f) / .83f).coerceIn(0f, 1f)
                val addDebugWindow = if (bar.showDebugWindowButton) scene.shell::addMinimizedDebugWindow else null
                val addFocusDebugWindow = if (bar.showDebugWindowButton) scene.shell::addFocusDebugWindow else null
                NavigationUtilities(progress, reducedMotion, enabled, alwaysVisible, bar::toggleAlwaysVisible,
                    onAddDebug = addDebugWindow, onAddFocusDebug = addFocusDebugWindow,
                    focusDebugAvailable = focusDebugAvailable,
                    onHome = { scene.revealNavigationHome() },
                    onControl = scene::toggleControlWindow,
                    onApps = { if (scene.acceptsInput) scene.host.openImmersiveAppCenter() },
                    onLibrary = { if (scene.acceptsInput) scene.host.openImmersiveModelPlacement(modelPlacementTitle) },
                    onSettings = { if (scene.acceptsInput) scene.host.openImmersiveSettings(settingsTitle) })
                if (order.isEmpty()) {
                    Box(Modifier.absoluteOffset((ShellNavigationBar.Width.value / 2f - 110f - bar.utilityOffsetX).dp, 172.dp)
                        .size(220.dp, 70.dp).graphicsLayer { alpha = opacity }, contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.full_navigation_no_minimized), color = Color.White,
                            style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
                            textAlign = TextAlign.Center)
                    }
                }
                ShellNavigationFan(visibleOrder, records, bar, progress, reducedMotion,
                    enabled, extracting, extraction.value, overflowInsertions)
            }
        }
    }
}

/** Same glass material as the shortcut grid, set back from the utility icons. */
@Composable
internal fun ShellNavigationUtilityGlass(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.UTILITY_GLASS_KEY, null, inputEnabled = false)
    val progress = bar.revealProgress
    ModelRasterScope(raster) {
        ModelPresentationFrame(progress)
        if (progress > 0f) {
            val corner = (NavigationUtilityLayout.bounds.width / 2f).dp
            Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) {
                ((progress - .17f) / .83f).coerceIn(0f, 1f)
            }.clip(RoundedCornerShape(corner)).workspaceClearGlassBackground(corner).drawBehind {
                NavigationUtilityLayout.dividers.forEach { divider ->
                    val y = (divider - NavigationUtilityLayout.bounds.top).dp.toPx()
                    drawLine(Color.White.copy(alpha = .45f), Offset(size.width * .27f, y),
                        Offset(size.width * .73f, y), strokeWidth = 1.dp.toPx())
                }
            })
        }
    }
}

/** Non-interactive label sits outside the rail, never on top of the fan. */
@Composable
internal fun ShellNavigationUtilityTooltip(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.UTILITY_TOOLTIP_KEY, null, inputEnabled = false)
    val index = bar.tooltipUtility
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val alpha by animateFloatAsState(if (bar.hoveredUtility != null && bar.expanded) 1f else 0f,
        tween(if (reducedMotion) 90 else 150), label = "navigation-utility-tooltip")
    SideEffect { bar.utilityTooltipAlpha = alpha }
    ModelRasterScope(raster) {
        ModelPresentationFrame(index, alpha)
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { alpha },
            contentAlignment = Alignment.CenterEnd) {
            if (index != null) Text(stringResource(NavigationUtilityLayout.labels[index]),
                modifier = Modifier.padding(end = 12.dp).graphicsLayer {
                    translationX = if (reducedMotion) 0f else (1f - alpha) * 8.dp.toPx()
                }, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        }
    }
}

@Composable
internal fun ShellNavigationShortcuts(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.SHORTCUTS_KEY, null)
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val progress = bar.revealProgress
    val enabled = bar.expanded && bar.controlsReady && scene.acceptsInput
    ModelRasterScope(raster) {
        ModelPresentationFrame(progress, enabled)
        if (progress > 0f) {
            Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) {
                ((progress - .17f) / .83f).coerceIn(0f, 1f)
            }.clip(RoundedCornerShape(ShellNavigationBar.ShortcutCorner))) {
                provider.NavigationAppShortcuts(enabled) { if (scene.acceptsInput) scene.host.openImmersiveAppCenter() }
            }
        }
    }
}

/** The glass is only a visual leaf; scrolling, clicks and sorting belong to the foreground. */
@Composable
internal fun ShellNavigationShortcutsGlass(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.SHORTCUTS_GLASS_KEY, null, inputEnabled = false)
    val progress = bar.revealProgress
    ModelRasterScope(raster) {
        ModelPresentationFrame(progress)
        if (progress > 0f) {
            val shape = RoundedCornerShape(ShellNavigationBar.ShortcutCorner)
            Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) {
                ((progress - .17f) / .83f).coerceIn(0f, 1f)
            }.clip(shape).workspaceClearGlassBackground(ShellNavigationBar.ShortcutCorner))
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

/** Rail positions are shared by presentation, hit outlines, tooltip and glass. */
internal object NavigationUtilityLayout {
    val bounds = Rect(4f, 54f, 68f, 364f)
    private const val SlotSize = 42f
    val slots = buildList {
        var top = bounds.top + 8f
        for (gap in listOf(4f, 4f, 14f, 4f, 16f, 0f)) {
            val left = bounds.center.x - SlotSize / 2f
            add(Rect(left, top, left + SlotSize, top + SlotSize))
            top += SlotSize + gap
        }
    }
    val dividers = listOf((slots[2].bottom + slots[3].top) / 2f, (slots[4].bottom + slots[5].top) / 2f)
    val debugSlots = List(2) { index -> Rect(14f + 53f * index, 1f, 59f + 53f * index, 46f) }
    val labels = listOf(R.string.full_navigation_home, R.string.desktop_dock_title, R.string.full_navigation_apps,
        R.string.full_navigation_library, R.string.full_navigation_settings, R.string.full_navigation_keep_open)
    fun slotAt(point: Offset): Int? = slots.indexOfFirst { it.contains(point) }.takeIf { it >= 0 }
}

@Composable
private fun NavigationUtilities(progress: Float, reducedMotion: Boolean, enabled: Boolean, alwaysVisible: Boolean, onToggle: () -> Unit,
    onAddDebug: (() -> Unit)?, onAddFocusDebug: (() -> Unit)?, focusDebugAvailable: Boolean,
    onHome: () -> Unit, onControl: () -> Unit, onApps: () -> Unit, onLibrary: () -> Unit, onSettings: () -> Unit) {
    if (onAddFocusDebug != null && onAddDebug != null) {
        val opacity = ((progress - .17f) / .83f).coerceIn(0f, 1f)
        Row(Modifier.absoluteOffset(14.dp, 1.dp).graphicsLayer { alpha = opacity },
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NavigationButton(stringResource(R.string.full_navigation_add_focus_debug), enabled && focusDebugAvailable, onAddFocusDebug) {
                Icon(painterResource(R.drawable.ic_window_focus), contentDescription = null)
            }
            NavigationButton(stringResource(R.string.full_navigation_add_minimized_debug), enabled, onAddDebug) {
                Icon(painterResource(R.drawable.ic_file_create), contentDescription = null)
            }
        }
    }
    val icons = listOf(R.drawable.ic_navigation_home, R.drawable.ic_workspace_arrange, R.drawable.ic_navigation_apps,
        R.drawable.ic_navigation_environment, R.drawable.ic_navigation_settings, R.drawable.ic_workspace_pin)
    val actions = listOf(onHome, onControl, onApps, onLibrary, onSettings, onToggle)
    NavigationUtilityLayout.slots.forEachIndexed { index, slot ->
        val start = if (reducedMotion) .17f else .12f + .045f * index
        val opacity = ((progress - start) / (if (reducedMotion) .83f else .48f)).coerceIn(0f, 1f)
        NavigationRailButton(stringResource(NavigationUtilityLayout.labels[index]), icons[index],
            Modifier.absoluteOffset(slot.left.dp, slot.top.dp).size(slot.width.dp),
            enabled, if (index == 5) alwaysVisible else null, opacity, reducedMotion, actions[index])
    }
}

@Composable
private fun NavigationRailButton(label: String, icon: Int, modifier: Modifier, enabled: Boolean,
    selected: Boolean?, opacity: Float, reducedMotion: Boolean, onClick: () -> Unit) {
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
                    modifier = Modifier.size(26.dp).offset(y = 1.dp))
                Icon(painterResource(icon), contentDescription = null,
                    tint = if (selected == true) navigationRailBlue else Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}

private val navigationRailBlue = Color(0xFF79D4FF) // design-style: fixed-figma-color navigation rail selected state

@Composable
private fun NavigationButton(label: String, enabled: Boolean, onClick: () -> Unit, selected: Boolean? = null,
    icon: @Composable () -> Unit) {
    val semantics = if (selected == null) Modifier else Modifier.semantics {
        toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
    }
    val colors = if (selected == true) workspaceButtonColors() else
        IconButtonDefaults.iconButtonColors(containerColor = navigationButtonSurface, contentColor = navigationInk)
    WorkspaceIconButton(onClick, modifier = Modifier.size(45.dp).then(semantics), enabled = enabled,
        shape = CircleShape, colors = colors) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

private val navigationButtonSurface = Color(0xF2EFF3F5) // design-style: fixed-figma-color light icon disc
private val navigationInk = Color(0xFF27313A) // design-style: fixed-figma-color navigation glyph
