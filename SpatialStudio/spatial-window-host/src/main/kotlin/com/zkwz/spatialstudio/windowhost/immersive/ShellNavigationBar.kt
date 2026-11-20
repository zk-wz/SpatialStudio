package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.delay

internal class ShellNavigationBar {
    val apps = LazyListState()
    val visual = ModelOcclusionVisual()
    var hitMask = ModelHitMask.EMPTY
    var gripReady = false
    var expanded by mutableStateOf(false)
        private set
    var pointerCloseArmed by mutableStateOf(false)
        private set
    var framePressed by mutableStateOf(false)
    var mouseInside by mutableStateOf(false)
        private set
    private var mouseOnOrb = false
    val hasMouseHover get() = mouseOnOrb || mouseInside
    var alwaysVisible by mutableStateOf(false)
        private set
    var presentation: ModelWindow? = null
        private set
    var orb: Entity? = null
        private set
    private var orbVisual: ShellNavigationOrb? = null
    private var orbHitLease: AutoCloseable? = null

    fun mount(scene: ImmersiveScene, width: Int, height: Int): ModelWindow {
        presentation?.let { return it }
        val metresPerDp = WidthMeters / Width.value
        val gripCenterY = (Height / 2 - GripCenter).value * metresPerDp
        val gripHalfWidth = GripHitWidth.value * metresPerDp / 2
        val gripHalfHeight = GripHitHeight.value * metresPerDp / 2
        val gripBounds = ShellFrameRect(-gripHalfWidth, gripCenterY - gripHalfHeight,
            gripHalfWidth, gripCenterY + gripHalfHeight)
        val window = ModelWindow(Window, scene, LinuxWindowSizing(width, height), -3, {}, persistent = true,
            initialWidthM = WidthMeters, frameHandleBounds = gripBounds)
        presentation = window
        window.placeInitially()
        window.frame.start()

        val sphere = Entity()
        window.root.addChild(sphere)
        sphere.components.get<TransformComponent>()!!.position =
            Vector3(0f, (Height / 2 - OrbCenter).value * metresPerDp, 0f)
        scene.targets[sphere] = ModelHit(window, ModelControl.DRAG)
        val diameter = OrbDiameter.value * metresPerDp
        val geometry = ModelGeometry((width * (OrbDiameter / Width)).toInt(),
            (height * (OrbDiameter / Height)).toInt(), 1, diameter, diameter)
        orbHitLease = scene.hitPlanes.register("navigation-orb", Window, sphere, { geometry },
            { window.placed && window.root.enabled && !expanded }, { 1L },
            fullShape = { listOf(ShapeResource.createSphere(it.widthM / 2)) }, depthM = diameter)
        orb = sphere
        orbVisual = ShellNavigationOrb(scene, sphere, diameter)
        return window
    }

    fun ownsGrip(entity: Entity?) = entity != null && entity == presentation?.dragHandleEntity
    fun ownsOrb(entity: Entity?) = entity != null && entity == orb

    fun open(pointer: Boolean) {
        clearOrbHover()
        pointerCloseArmed = pointer
        mouseInside = pointer
        expanded = true
    }

    fun showOrb(alpha: Float) { orbVisual?.show(alpha) }

    fun tickOrb(time: Long, pointer: Boolean, gazeTarget: Entity?, reducedMotion: Boolean, viewer: Vector3?) {
        val targeted = !expanded && (if (pointer) mouseOnOrb else ownsOrb(gazeTarget))
        orbVisual?.tick(time, targeted, !expanded && framePressed, reducedMotion, viewer)
    }

    fun clearOrbHover() { mouseOnOrb = false }

    fun toggleAlwaysVisible() { alwaysVisible = !alwaysVisible }

    fun observeMouse(overGrip: Boolean, overButtons: Boolean, overOrb: Boolean = false) {
        mouseOnOrb = !expanded && overOrb
        mouseInside = overGrip || overButtons
        if (mouseInside) pointerCloseArmed = true
    }

    fun collapse() {
        expanded = false
        pointerCloseArmed = false
        observeMouse(overGrip = false, overButtons = false)
    }

    fun scroll(delta: PointerAxisDelta): Boolean {
        if (framePressed) return true
        val amount = delta.horizontal.takeIf { it != 0f } ?: delta.vertical
        val pixels = if (delta.source == PointerAxisSource.WHEEL) amount * 5f else amount
        return apps.dispatchRawDelta(pixels) != 0f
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
        val Window = WindowId(KEY)
        const val VisibleApps = 6
        const val FixedButtons = 3
        val Slot = 56.dp
        val Height = 220.dp
        val Width = Slot * (FixedButtons + VisibleApps)
        val OrbCenter = Height / 2 - 6.dp
        val OrbDiameter = 54.dp
        val GripCenter = OrbCenter + 92.dp
        val GripHitWidth = 152.dp
        val GripHitHeight = 36.dp
        val ArcDepth = 17.dp
        const val WidthMeters = .93f * (FixedButtons + VisibleApps) / (2 + VisibleApps)
    }
}

@Composable
internal fun ShellNavigationSurface(scene: ImmersiveScene, onOpenSettings: () -> Unit,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.KEY, null)
    val requestFrame = remember(raster) { raster::requestFrame }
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
    SideEffect { previous = order }

    val pressed = bar.framePressed
    val expanded = bar.expanded
    val alwaysVisible = bar.alwaysVisible
    val shouldClose = expanded && bar.pointerCloseArmed && !bar.mouseInside && !alwaysVisible &&
        !pressed && !scene.uiInput.captures(raster)
    LaunchedEffect(shouldClose) {
        if (shouldClose) {
            delay(1_000)
            bar.collapse()
        }
    }
    val progress by animateFloatAsState(if (expanded) 1f else 0f, tween(230), label = "navigation")
    val visibleApps = minOf(order.size, ShellNavigationBar.VisibleApps)
    val slot = ShellNavigationBar.Slot
    val width = ShellNavigationBar.Width
    val height = ShellNavigationBar.Height
    val center = ShellNavigationBar.OrbCenter
    val rowWidth = slot * (ShellNavigationBar.FixedButtons + visibleApps)
    val reveal = slot + (rowWidth - slot) * progress
    val revealLeft = (width - reveal) / 2
    val revealRight = revealLeft + reveal
    val hitTop = center - slot / 2
    val gripVisible = progress >= .52f
    val hitBottom = center + slot / 2 + ShellNavigationBar.ArcDepth
    val density = LocalDensity.current
    val leftPx = with(density) { revealLeft.toPx() }
    val rightPx = with(density) { revealRight.toPx() }
    SideEffect {
        bar.showOrb(1f - progress)
        bar.gripReady = gripVisible
        bar.hitMask = if (expanded && gripVisible)
            ModelHitMask(revealLeft / width, 1f - hitBottom / height, revealRight / width, 1f - hitTop / height)
        else ModelHitMask.EMPTY
    }

    val first = bar.apps.firstVisibleItemIndex
    val scrollSlots = with(density) { bar.apps.firstVisibleItemScrollOffset / slot.toPx() }
    ModelRasterScope(raster) {
        ModelPresentationFrame(progress, order, first, scrollSlots, pressed, alwaysVisible)
        // design-style: transparent-root Individual round buttons occupy a shallow arc without a backplate.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) { 1f }
            .drawWithContent { clipRect(left = leftPx, right = rightPx) { this@drawWithContent.drawContent() } }) {
            if (progress > 0f) {
                val rowTop = center - slot / 2
                val opacity = ((progress - .17f) / .83f).coerceIn(0f, 1f)
                Row(Modifier.align(Alignment.TopCenter).offset(y = rowTop).width(rowWidth)
                    .graphicsLayer { alpha = opacity }) {
                    NavigationSlot(arcDrop(0f, visibleApps)) {
                        val label = stringResource(R.string.full_navigation_library)
                        Box(Modifier.size(47.dp).background(navigationLibrarySurface, CircleShape)
                            .clearAndSetSemantics {
                                contentDescription = label
                                disabled()
                            },
                            contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_navigation_library), contentDescription = null,
                                tint = navigationGrip)
                        }
                    }
                    NavigationSlot(arcDrop(1f, visibleApps)) {
                        NavigationButton(stringResource(R.string.full_navigation_settings), enabled = gripVisible && expanded, onClick = {
                            if (scene.revealNavigationHome()) onOpenSettings()
                        }) {
                            Icon(painterResource(R.drawable.ic_navigation_settings), contentDescription = null)
                        }
                    }
                    NavigationSlot(arcDrop(2f, visibleApps)) {
                        NavigationButton(stringResource(R.string.full_navigation_keep_open),
                            enabled = gripVisible && expanded, onClick = bar::toggleAlwaysVisible, selected = alwaysVisible) {
                            Icon(painterResource(R.drawable.ic_workspace_pin), contentDescription = null)
                        }
                    }
                    if (order.isNotEmpty()) {
                        LazyRow(Modifier.width(slot * visibleApps).height(slot + ShellNavigationBar.ArcDepth), state = bar.apps) {
                            itemsIndexed(order, key = { _, id -> id.raw }) { itemIndex, id ->
                                val record = records[id]
                                val title = if (id == ImmersiveScene.MANAGEMENT_ID) "SpatialStudio"
                                else record?.title?.takeIf { it.isNotBlank() }
                                    ?: modelWindowTitle(records, id, stringResource(R.string.model_application_window))
                                // Use the slot's current screen-space index so scrolling keeps the same arc.
                                val index = itemIndex - first - scrollSlots + ShellNavigationBar.FixedButtons
                                NavigationSlot(arcDrop(index, visibleApps)) {
                                    NavigationButton(stringResource(R.string.full_navigation_restore, title),
                                        enabled = gripVisible && expanded, onClick = {
                                            if (id == ImmersiveScene.MANAGEMENT_ID) scene.revealNavigationHome()
                                            else scene.restore(id)
                                        }) {
                                        appIcon(record, requestFrame)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun arcDrop(index: Float, visibleApps: Int): Dp {
    val count = ShellNavigationBar.FixedButtons + visibleApps
    val offset = index - (count - 1) / 2f
    val fraction = (2f * offset / (ShellNavigationBar.FixedButtons + ShellNavigationBar.VisibleApps - 1)).coerceIn(-1f, 1f)
    return ShellNavigationBar.ArcDepth * (fraction * fraction)
}

@Composable
private fun NavigationSlot(drop: Dp, content: @Composable () -> Unit) {
    Box(Modifier.offset(y = drop).size(ShellNavigationBar.Slot), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun NavigationButton(label: String, enabled: Boolean, onClick: () -> Unit, selected: Boolean? = null,
    icon: @Composable () -> Unit) {
    val semantics = if (selected == null) Modifier else Modifier.semantics {
        toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
    }
    val colors = if (selected == true) workspaceButtonColors() else
        IconButtonDefaults.iconButtonColors(containerColor = navigationButtonSurface, contentColor = navigationButtonInk)
    WorkspaceIconButton(onClick, modifier = Modifier.size(47.dp).then(semantics), enabled = enabled,
        shape = CircleShape, colors = colors) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

private val navigationButtonSurface = Color(0xF2EFF3F5) // design-style: fixed-figma-color light icon disc
private val navigationButtonInk = Color(0xFF27313A) // design-style: fixed-figma-color utility glyph
private val navigationLibrarySurface = Color(0xC4343C42) // design-style: fixed-figma-color library placeholder
private val navigationGrip = Color(0xFFE8EEF0) // design-style: fixed-figma-color drag grip and library ink
