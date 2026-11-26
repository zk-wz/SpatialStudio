package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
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

internal data class NavigationMouseAim(val eye: Vector3, val point: Offset)

internal class ShellNavigationBar(val showDebugWindowButton: Boolean = false) {
    val visual = ModelOcclusionVisual()
    var hitPolygons = emptyList<List<Offset>>()
    private var mouseBounds = OrbBounds
    private var utilityOffsetX = 0f
    val utilityPosition get() = Vector3(utilityOffsetX * WidthMeters / Width.value, SurfaceOffsetY, 0f)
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
        utilityOffsetX = minOf(0f, deckLeft - UtilityLeft - UtilitySize - 12f)
        val utilities = if (showDebugWindowButton) DebugUtilityOutlines else UtilityOutlines
        val outlines = utilities.map {outline -> outline.map {it + Offset(utilityOffsetX, 0f)}} + cards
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
        const val TITLE_KEY = "workspace-navigation-title"
        const val OVERFLOW_CARD_KEY = "workspace-navigation-overflow-card"
        val Window = WindowId(KEY)
        val Height = 382.dp
        val Width = 504.dp
        val OrbCenter = Height - 40.dp
        val OrbCenterPoint = Offset(Width.value / 2f, OrbCenter.value)
        val OrbDiameter = 54.dp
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
    val settingsTitle = stringResource(R.string.full_navigation_settings)
    val modelPlacementTitle = stringResource(R.string.full_navigation_library)

    ModelRasterScope(raster) {
        ModelPresentationFrame(progress, pressed, alwaysVisible)
        // design-style: transparent-root The utility column and cards have individual surfaces.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { 1f }) {
            if (progress > 0f) {
                val opacity = ((progress - .17f) / .83f).coerceIn(0f, 1f)
                val utilityTop = if (bar.showDebugWindowButton) DebugUtilityTop else UtilityTop
                val addDebugWindow = if (bar.showDebugWindowButton) scene.shell::addMinimizedDebugWindow else null
                NavigationUtilities(Modifier.absoluteOffset(UtilityLeft.dp, utilityTop.dp)
                    .graphicsLayer { alpha = opacity }, enabled, alwaysVisible, bar::toggleAlwaysVisible,
                    onAddDebug = addDebugWindow,
                    onHome = { scene.revealNavigationHome() },
                    onControl = scene::toggleControlWindow,
                    onApps = { if (scene.acceptsInput) scene.host.openImmersiveAppCenter() },
                    onLibrary = { if (scene.acceptsInput) scene.host.openImmersiveModelPlacement(modelPlacementTitle) },
                    onSettings = { if (scene.acceptsInput) scene.host.openImmersiveSettings(settingsTitle) })
                ShellNavigationFan(visibleOrder, records, bar, progress, reducedMotion,
                    enabled, extracting, extraction.value, overflowInsertions)
            }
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

private const val UtilityLeft = 14f
private const val UtilityTop = 54f
private const val UtilitySize = 45f
private const val UtilitySpacing = 8f
private const val DebugUtilityTop = UtilityTop - (UtilitySize + UtilitySpacing)

private fun utilityOutline(top: Float, left: Float = UtilityLeft) =
    Rect(left, top, left + UtilitySize, top + UtilitySize).navigationOutline()

private val UtilityOutlines = List(6) { index -> utilityOutline(UtilityTop + index * (UtilitySize + UtilitySpacing)) }
private val DebugUtilityOutlines = listOf(utilityOutline(DebugUtilityTop)) + UtilityOutlines

@Composable
private fun NavigationUtilities(modifier: Modifier, enabled: Boolean, alwaysVisible: Boolean, onToggle: () -> Unit,
    onAddDebug: (() -> Unit)?,
    onHome: () -> Unit, onControl: () -> Unit, onApps: () -> Unit, onLibrary: () -> Unit, onSettings: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(UtilitySpacing.dp)) {
        if (onAddDebug != null) {
            NavigationButton(stringResource(R.string.full_navigation_add_minimized_debug), enabled, onAddDebug) {
                Icon(painterResource(R.drawable.ic_file_create), contentDescription = null)
            }
        }
        NavigationButton(stringResource(R.string.full_navigation_home), enabled, onHome) {
            Icon(painterResource(R.drawable.ic_navigation_home), contentDescription = null)
        }
        NavigationButton(stringResource(R.string.desktop_dock_title), enabled, onControl) {
            Icon(painterResource(R.drawable.ic_workspace_arrange), contentDescription = null)
        }
        NavigationButton(stringResource(R.string.full_navigation_apps), enabled, onApps) {
            Icon(painterResource(R.drawable.ic_navigation_apps), contentDescription = null)
        }
        NavigationButton(stringResource(R.string.full_navigation_library), enabled, onLibrary) {
            Icon(painterResource(R.drawable.ic_navigation_environment), contentDescription = null)
        }
        NavigationButton(stringResource(R.string.full_navigation_settings), enabled, onSettings) {
            Icon(painterResource(R.drawable.ic_navigation_settings), contentDescription = null)
        }
        NavigationButton(stringResource(R.string.full_navigation_keep_open), enabled, onToggle, selected = alwaysVisible) {
            Icon(painterResource(R.drawable.ic_workspace_pin), contentDescription = null)
        }
    }
}

@Composable
private fun NavigationButton(label: String, enabled: Boolean, onClick: () -> Unit, selected: Boolean? = null,
    icon: @Composable () -> Unit) {
    val semantics = if (selected == null) Modifier else Modifier.semantics {
        toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
    }
    val colors = if (selected == true) workspaceButtonColors() else
        IconButtonDefaults.iconButtonColors(containerColor = navigationButtonSurface, contentColor = navigationInk)
    WorkspaceIconButton(onClick, modifier = Modifier.size(UtilitySize.dp).then(semantics), enabled = enabled,
        shape = CircleShape, colors = colors) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

private val navigationButtonSurface = Color(0xF2EFF3F5) // design-style: fixed-figma-color light icon disc
private val navigationInk = Color(0xFF27313A) // design-style: fixed-figma-color navigation glyph
