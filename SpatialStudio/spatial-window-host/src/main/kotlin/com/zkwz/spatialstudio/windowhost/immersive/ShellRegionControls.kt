package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged

private const val COLLAPSED_REGION_SCALE = .28f

/** Container controls use exactly the navigation rail's glyphs and interaction feedback. */
@Composable
internal fun ShellRegionBar(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.barKey, null)
    val mode = scene.desktopModeForControls()
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val slots = remember { mutableStateMapOf<ShellRegionPage, androidx.compose.ui.geometry.Rect>() }
    val hovered = remember(scene, raster, region) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (!region.barShown) return@derivedStateOf null
            val pointer = if (scene.host.workspace.inputSource == WorkspaceInputSource.POINTER) raster.hoverPosition else raster.gazePosition
            val size = raster.inputSize ?: return@derivedStateOf null
            pointer?.takeIf { regionBarContains(it - raster.inputOrigin, size) }?.let { p ->
                ShellRegionPage.entries.firstOrNull { slots[it]?.contains(p) == true }
            }
        }
    }.value
    SideEffect { region.observeBarHover(hovered) }
    DisposableEffect(region) { onDispose { region.observeBarHover(null) } }
    ModelRasterScope(raster) {
        val reveal = region.barReveal
        val shown = region.barShown
        val pressed = !shown && scene.uiInput.captures(raster)
        ModelPresentationFrame(region.page, hovered, mode, scene.onboarding.managedBarInput, reveal, pressed)
        BoxWithConstraints(Modifier.fillMaxSize().modelOcclusionLayer(region.barOcclusion, raster) { 1f }) {
            val corner = maxHeight / 2
            // Keep both drawings and the three button nodes mounted. The handle does not
            // insert or remove a pointer target under the cursor during the crossfade.
            Box(Modifier.fillMaxSize()
                .graphicsLayer(
                    scaleX = COLLAPSED_REGION_SCALE,
                    scaleY = COLLAPSED_REGION_SCALE,
                    alpha = 1f - reveal
                )
                .clip(RoundedCornerShape(corner))
                .workspaceClearGlassBackground(corner, pressed, style = WorkspaceGlassStyle.NOTICE,
                    rimScale = ShellWindowControlAppearance.plateRimScale / COLLAPSED_REGION_SCALE)
                .drawBehind {
                    val half = Offset(size.width * .18f, 0f)
                    drawLine(ShellWindowControlAppearance.contentColor, center - half, center + half,
                        strokeWidth = size.height * .11f, cap = StrokeCap.Round, alpha = .64f)
                })
            Row(Modifier.fillMaxSize().graphicsLayer(alpha = reveal).clip(RoundedCornerShape(corner))
                .workspaceClearGlassBackground(corner).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                ShellRegionPage.entries.forEach { page ->
                    val handle = !shown && page == ShellRegionPage.SETTINGS
                    val label = if (handle) R.string.desktop_show_container_controls else region.pageLabel(page)
                    val enabled = scene.acceptsInput && (shown || handle) ||
                        page == ShellRegionPage.OPERATIONS && scene.onboarding.managedBarInput
                    NavigationRailButton(stringResource(label), region.pageIcon(page),
                        Modifier.weight(1f).fillMaxHeight().onGloballyPositioned {
                            slots[page] = it.boundsInRoot()
                            if (scene.onboarding.active && page == ShellRegionPage.OPERATIONS)
                                scene.onboarding.recordManagedBarBounds(it.boundsInRoot())
                        }, enabled, if (handle) null else region.page == page, 1f, reducedMotion) {
                        when {
                            scene.onboarding.active -> scene.onboarding.openManagedSwitchPanel()
                            !region.barShown -> region.revealBarFromTap()
                            else -> region.togglePage(page)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShellRegionTooltip(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.tooltipKey, null, inputEnabled = false)
    val label = region.hoveredPage
    val text = label?.let {stringResource(region.pageLabel(it))}
    ModelRasterScope(raster) {
        ModelPresentationFrame(text)
        // design-style: transparent-root Tooltip follows the existing navigation text presentation.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(region.tooltipOcclusion, raster) { 1f },
            contentAlignment = Alignment.Center) {
            if (text != null) Text(text, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = PicoTheme.typography.bodyMedium.copy(
                    shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        }
    }
}

/** Brief desktop-switch confirmation, with no visible frame or input target. */
@Composable
internal fun ShellRegionDesktopBadge(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene,region.desktopBadgeKey,null,inputEnabled = false)
    val workspace by remember(region) { derivedStateOf(structuralEqualityPolicy()) { region.canopyNotice?.workspace } }
    ModelRasterScope(raster) {
        ModelPresentationFrame(workspace)
        // design-style: transparent-root The desktop switch notification is text, not a control.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(region.desktopBadgeOcclusion,raster) {
            region.canopyNotice?.alpha ?: 0f
        },contentAlignment = Alignment.Center) {
            workspace?.let {
                Text(stringResource(R.string.desktop_canopy_number, it.ordinal + 1),
                    color = Color.White, maxLines = 1, style = PicoTheme.typography.bodyMedium.copy(
                        shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
            }
        }
    }
}

/** Measure only the real glass face inside the bounded SDK attachment. */
@Composable
private fun RegionGlassFace(region: ShellRegionPresentation, key: Any, raster: ModelHostRaster,
    visual: ModelOcclusionVisual, height: Dp? = null, reducedMotion: Boolean,
    content: @Composable ColumnScope.() -> Unit) {
    val corner = ShellNavigationBar.OperationCorner
    val density = LocalDensity.current
    var shown by remember(region.page, key) { mutableStateOf(false) }
    LaunchedEffect(region.page, key) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f,
        tween(if (reducedMotion) 100 else 280), label = "region-glass-open")
    ModelPresentationFrame(region.page)
    SideEffect { region.recordCorner(key, with(density) { corner.toPx() }) }
    if (region.isOperationsKey(key)) {
        LaunchedEffect(region, key) { snapshotFlow { alpha }.collect { region.recordOperationsReveal(it) } }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val faceHeight = height?.coerceAtMost(maxHeight)
        // design-style: transparent-root Only the measured face is recorded; no full-size opaque canvas.
        Column(Modifier.fillMaxWidth().then(if (faceHeight != null) Modifier.height(faceHeight)
            else Modifier.heightIn(max = maxHeight).wrapContentHeight())
            .onSizeChanged { raster.requestFrame() }
            .modelOcclusionLayer(visual, raster) { alpha }
            .clip(RoundedCornerShape(corner))
            .workspaceClearGlassBackground(corner)
            // Same readable darkening as the navigation detail page, not an opaque root.
            .background(Color.Black.copy(alpha = .38f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun RegionHeader(title: String, close: () -> Unit, reducedMotion: Boolean, closeEnabled:Boolean=true, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Color.White,
            style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
        NavigationRailButton(stringResource(R.string.desktop_close_panel), R.drawable.ic_workspace_close,
            Modifier.size(38.dp), closeEnabled, null, 1f, reducedMotion, close)
    }
}

/** The two menu pages share one real glass face and the existing additive selection transaction. */
@Composable
internal fun ShellRegionMenu(scene: ImmersiveScene, region: ShellRegionPresentation, surfaceKey: String,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit) {
    val raster = rememberModelHostRaster(scene, surfaceKey, null)
    val mode = scene.desktopModeForControls()
    val preferencesProvider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val settings = preferencesProvider.desktopSettings.collectAsStateWithLifecycle(initialValue = preferencesProvider.desktopPreferences)
    val reducedMotion by remember(settings) { derivedStateOf(structuralEqualityPolicy()) { settings.value.reducedMotion } }
    ModelRasterScope(raster) {
        ModelPresentationFrame(mode, reducedMotion)
        if (region.overviewOpen) {
            val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
            val records by scene.host.registry.windows.collectAsStateWithLifecycle()
            val rejection = scene.selectionRejection()
            ModelPresentationFrame(rejection)
            val overviewHeight = if(state.mode==ShellDesktopMode.TILED)
                (62+59*shellOverviewRows(state,state.topology).size.coerceAtMost(5)).dp
                else with(LocalDensity.current) { region.menuSize.height.toDp() }
            RegionGlassFace(region, surfaceKey, raster, region.menuOcclusion,
                height = overviewHeight, reducedMotion = reducedMotion) {
                RegionHeader(stringResource(region.pageLabel(ShellRegionPage.ADD)), region::closePanels, reducedMotion) {
                    if(state.mode==ShellDesktopMode.TILED) {
                        NavigationRailButton(stringResource(R.string.desktop_add_windows_label), R.drawable.ic_environment_plus,
                            Modifier.size(38.dp), true, null, 1f, reducedMotion, region::openTrackAddSelection)
                    }
                }
                val requestFrame = remember(raster) { raster::requestFrame }
                ShellRegionOverview(scene,state,records,requestFrame,appIcon,Modifier.weight(1f))
                if (rejection != null) Text(stringResource(rejection.labelRes()),
                    style = PicoTheme.typography.bodySmall,color = Color.White)
            }
        } else if (region.page == ShellRegionPage.ADD) {
            val flow = scene.modeSelection.flow?.takeIf { it.additive } ?: return@ModelRasterScope
            val windows = rememberShellSelectionWindows(scene, flow)
            // A short list gets a short glass face; only the list scrolls when it reaches the budget.
            val height = (118 + 49 * maxOf(1, windows.candidates.size)).dp
            RegionGlassFace(region, surfaceKey, raster, region.menuOcclusion, height, reducedMotion) {
                ShellWindowSelectionPage(scene, flow, Modifier.fillMaxSize(), windows = windows,
                    reducedMotion = reducedMotion, onCancelled = region::closePanels, onAccepted = region::closePanels)
            }
        } else if (region.page == ShellRegionPage.SETTINGS) {
            val preferences = settings.value
            val rejection = if (mode == ShellDesktopMode.CANOPY) scene.selectionRejection() else null
            ModelPresentationFrame(preferences, rejection)
            RegionGlassFace(region, surfaceKey, raster, region.menuOcclusion, reducedMotion = reducedMotion) {
                RegionHeader(stringResource(mode.productNameRes()), region::closePanels, reducedMotion)
                val showContainerTools = mode == ShellDesktopMode.CANOPY || mode == ShellDesktopMode.TILED
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showContainerTools) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.desktop_snap_free_windows), Modifier.weight(1f),
                                color = Color.White, style = PicoTheme.typography.bodyMedium)
                            WorkspaceSwitch(checked = preferences.snapFreeWindows, onCheckedChange = {
                                preferencesProvider.setDesktopPreferences(preferences.copy(snapFreeWindows = it))
                            })
                        }
                        RegionDivider()
                    }
                    SurfacePreferences(preferences, mode, onChange = { value ->
                        preferencesProvider.setDesktopPreferences(value)
                        scene.shell.immediatePreferenceApply = true
                    })
                    if (rejection == ShellPlanRejection.NO_FEASIBLE_LAYOUT)
                        Text(stringResource(rejection.labelRes()), style = PicoTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = .84f))
                }
            }
        }
    }
}

/** Both modes use the same directional icon controls; only their supported axes differ. */
@Composable
internal fun ShellRegionOperations(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.operationsKey, null)
    val desktop = scene.shell.desktop.state
    val directions = remember(desktop) {
        desktop.distinctUntilChanged { a, b ->
            a.mode == b.mode && a.activeCanopy == b.activeCanopy && a.activeRow == b.activeRow &&
                (a.adjacentTrack(1) != null) == (b.adjacentTrack(1) != null) &&
                (a.adjacentTrack(-1) != null) == (b.adjacentTrack(-1) != null)
        }
    }
    val state by directions.collectAsStateWithLifecycle(initialValue = desktop.value)
    val profiles = scene.gestures.profiles.state.collectAsStateWithLifecycle()
    val gestureEnabled by remember(profiles) { derivedStateOf(structuralEqualityPolicy()) { profiles.value.enabled } }
    val loading by remember(profiles) { derivedStateOf(structuralEqualityPolicy()) { profiles.value.phase == GestureProfilePhase.LOADING } }
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    ModelRasterScope(raster) {
        val permissionNeeded = !scene.onboarding.active && gestureEnabled && !loading && scene.handPermissionRequired
        ModelPresentationFrame(state, gestureEnabled, loading, region.gestureControlsVisible,
            scene.onboarding.managedDirectionInput, permissionNeeded, scene.acceptsInput)
        RegionGlassFace(region, region.operationsKey, raster, region.operationsOcclusion, reducedMotion = reducedMotion) {
            RegionHeader(stringResource(region.pageLabel(ShellRegionPage.OPERATIONS)), region::closePanels, reducedMotion,closeEnabled=scene.acceptsInput)
            ShellDirectionalOperations(scene, state, reducedMotion)
            if (region.gestureControlsVisible) {
                val track = state.mode == ShellDesktopMode.TILED
                RegionHint(if (track) R.string.region_track_click else R.string.region_canopy_click)
                RegionDivider()
                Text(stringResource(R.string.region_keyboard_shortcuts), color = Color.White,
                    style = PicoTheme.typography.bodyMedium)
                RegionHint(if (track) R.string.region_track_keys else R.string.region_canopy_keys)
                RegionDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.hand_control_enabled_label), color = Color.White,
                            style = PicoTheme.typography.bodyMedium)
                        if (permissionNeeded) Text(stringResource(R.string.hand_gesture_permission),
                            color = Color.White, style = PicoTheme.typography.bodySmall)
                    }
                    if (permissionNeeded) RegionTextButton(R.string.hand_gesture_permission_request,
                        scene::requestGesturePermission, enabled = scene.acceptsInput)
                    WorkspaceSwitch(checked = gestureEnabled, onCheckedChange = scene::setGestureEnabled,
                        enabled = scene.acceptsInput && !loading)
                }
                RegionHint(if (track) R.string.hand_control_track_help_text
                    else R.string.hand_control_help_text)
                RegionHint(R.string.hand_control_recording_hint) {
                    RegionTextButton(R.string.hand_control_open_recording, scene.host::openImmersiveGestureSettings,
                        Modifier.onGloballyPositioned {if(scene.onboarding.active)scene.onboarding.recordManagedRecordBounds(it.boundsInRoot())},enabled=scene.acceptsInput)
                }
            }
        }
    }
}

/** Keep the hint text aligned across input methods. */
@Composable
private fun RegionHint(@StringRes label: Int, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top) {
            Icon(painterResource(R.drawable.ic_workspace_hint), contentDescription = null,
                modifier = Modifier.size(18.dp).padding(top = 1.dp), tint = Color.White.copy(alpha = .84f))
            Text(stringResource(label), Modifier.weight(1f),
                style = PicoTheme.typography.bodySmall, color = Color.White.copy(alpha = .84f))
        }
        trailing()
    }
}

@Composable
private fun RegionDivider() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).drawBehind {
        drawLine(Color.White.copy(alpha = .2f), Offset(0f, size.height / 2f),
            Offset(size.width, size.height / 2f), strokeWidth = 1.dp.toPx())
    })
}

@Composable
private fun RegionTextButton(@StringRes label: Int, onClick: () -> Unit, modifier: Modifier = Modifier, enabled:Boolean=true) {
    WorkspaceButton(onClick, modifier, enabled=enabled, size = com.pico.spatial.ui.design.ButtonDefaults.Small,
        colors = com.pico.spatial.ui.design.ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = Color.White)) {
        Text(stringResource(label), style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Read-only Shell presentation, with no fake business window or full-container collider. */
@Composable
internal fun ShellEmptyRegion(scene: ImmersiveScene, region: ShellRegionPresentation,key:String) {
    val raster = rememberModelHostRaster(scene,key,null,inputEnabled=false)
    val mode = if (region.isCanopyEmptyKey(key)) ShellDesktopMode.CANOPY else scene.desktopModeForControls()
    ModelRasterScope(raster) {
        ModelPresentationFrame(mode)
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.emptyOcclusion(key), raster) {region.emptyAlpha(key)}
            .clip(RoundedCornerShape(ShellNavigationBar.OperationCorner))
            .workspaceClearGlassBackground(ShellNavigationBar.OperationCorner).background(Color.Black.copy(alpha = .38f)).padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(mode.productNameRes()), style = PicoTheme.typography.titleMedium, color = Color.White)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(if (mode == ShellDesktopMode.CANOPY) R.string.desktop_empty_canopy_hint else R.string.desktop_empty_container_hint), style = PicoTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = .84f))
        }
    }
}

/**
 * Live surface settings: distance and curvature are the real viewport inputs, so a
 * change re-plans the current desktop immediately and is persisted with the other desktop settings.
 */
@Composable
private fun SurfacePreferences(preferences: DesktopPreferences, mode: ShellDesktopMode,
    onChange: (DesktopPreferences) -> Unit) {
    // A local copy makes repeated taps accumulate before the asynchronous settings save lands.
    var shown by remember { mutableStateOf(preferences) }
    LaunchedEffect(preferences) { shown = preferences }
    ModelPresentationFrame(shown)
    fun apply(value: DesktopPreferences) { shown = value; onChange(value) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val canopyMode = mode == ShellDesktopMode.CANOPY
        val distance = shown.forMode(mode).distanceM
        val distanceRange = if (canopyMode) DesktopPreferences.CANOPY_DISTANCE_RANGE else DesktopPreferences.DISTANCE_RANGE
        fun stepDistance(increase: Boolean) {
            val next = distanceStep(distance, increase, distanceRange)
            apply(if (canopyMode) shown.copy(canopyDistanceM = next) else shown.copy(distanceM = next))
        }
        SurfaceParameter(R.string.desktop_surface_distance,
            String.format(Locale.US, if (distance % 1f == 0f) "%.0f m" else "%.2f m", distance),
            onMinus = { stepDistance(false) }, onPlus = { stepDistance(true) })
        if (canopyMode) {
            fun stepBend(increase: Boolean) {
                val degrees = canopyBendStep(shown.canopyVerticalBendDegrees, increase)
                apply(shown.copy(canopyVerticalBendDegrees = degrees))
            }
            SurfaceParameter(R.string.desktop_surface_canopy_curvature,
                String.format(Locale.US, "%.0f°", shown.canopyVerticalBendDegrees),
                onMinus = { stepBend(false) }, onPlus = { stepBend(true) })
        } else if (mode == ShellDesktopMode.TILED) {
            fun stepBend(increase: Boolean) {
                val degrees = trackBendStep(shown.verticalBendDegrees, increase)
                apply(shown.copy(verticalBendDegrees = degrees))
            }
            val bend = shown.verticalBendDegrees
            SurfaceParameter(R.string.desktop_surface_vertical_bend,
                String.format(Locale.US, if (bend % 1f == 0f) "%.0f°" else "%.1f°", bend),
                onMinus = { stepBend(false) }, onPlus = { stepBend(true) })
            Text(stringResource(R.string.desktop_track_size), style = PicoTheme.typography.bodyMedium, color = Color.White)
            val label = ShellWindowControlAppearance.contentColor
            val accent = ShellWindowControlAppearance.selectedColor
            val segmentColors = SegmentControlDefaults.colors(Color.Transparent, label, Color.Transparent, accent)
            SegmentControl(Modifier.fillMaxWidth(), backgroundColor = Color.Transparent, itemSpace = 4.dp) {
                DesktopTrackSize.entries.forEach { size ->
                    val selected = shown.trackSize == size
                    // Draw the capsule on the raster as in the note tabs, outside the SDK's selected-fill layer.
                    val fill = if (selected) accent.copy(alpha = .18f) else label.copy(alpha = .08f)
                    SegmentItem(selected = selected, onClick = {
                        apply(shown.copy(trackSize = size))
                    }, modifier = Modifier.weight(1f).clip(CircleShape).background(fill).workspaceControlFeedback(),
                        colors = segmentColors, title = {
                        Text(stringResource(when (size) {
                            DesktopTrackSize.LARGE -> R.string.desktop_track_size_large
                            DesktopTrackSize.MEDIUM -> R.string.desktop_track_size_medium
                            DesktopTrackSize.SMALL -> R.string.desktop_track_size_small
                        }))
                    })
                }
            }
        }
        RegionTextButton(R.string.desktop_surface_reset, {
            apply(if (canopyMode) shown.copy(canopyDistanceM = DesktopPreferences.DEFAULT_DISTANCE_M,
                canopyVerticalBendDegrees = DesktopPreferences.DEFAULT_CANOPY_VERTICAL_BEND_DEGREES)
                else shown.copy(distanceM = DesktopPreferences.DEFAULT_DISTANCE_M,
                    verticalBendDegrees = DesktopPreferences.DEFAULT_VERTICAL_BEND_DEGREES,
                    trackSize = DesktopPreferences.DEFAULT_TRACK_SIZE))
        }, Modifier.fillMaxWidth())
    }
}

/** Adjacent whole metres, including the first tap after a legacy fractional distance. */
private fun distanceStep(value: Float, increase: Boolean, range: ClosedFloatingPointRange<Float>): Float {
    val next = if (increase) kotlin.math.floor(value) + 1f else kotlin.math.ceil(value) - 1f
    val target = next.coerceIn(kotlin.math.ceil(range.start), kotlin.math.floor(range.endInclusive))
    return if (increase) target.coerceAtLeast(value) else target.coerceAtMost(value)
}

@Composable
private fun SurfaceParameter(@StringRes label: Int, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        WorkspaceButton(onMinus, size = com.pico.spatial.ui.design.ButtonDefaults.Small,
            colors = com.pico.spatial.ui.design.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White)) { Text("−") }
        Text(value, Modifier.width(54.dp), style = PicoTheme.typography.bodySmall,
            color = Color.White.copy(alpha = .84f), maxLines = 1, textAlign = TextAlign.End)
        WorkspaceButton(onPlus, size = com.pico.spatial.ui.design.ButtonDefaults.Small,
            colors = com.pico.spatial.ui.design.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White)) { Text("+") }
    }
}
