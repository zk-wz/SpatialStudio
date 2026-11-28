package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.util.Locale

/** Container controls use exactly the navigation rail's glyphs and interaction feedback. */
@Composable
internal fun ShellRegionBar(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.barKey, null)
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val slots = remember { mutableStateMapOf<ShellRegionPage, androidx.compose.ui.geometry.Rect>() }
    val pointer = if (scene.host.workspace.inputSource == WorkspaceInputSource.POINTER) raster.hoverPosition else raster.gazePosition
    val hovered = pointer?.let { p -> ShellRegionPage.entries.firstOrNull { slots[it]?.contains(p) == true } }
    SideEffect { region.observeBarHover(hovered) }
    DisposableEffect(region) { onDispose { region.observeBarHover(null) } }
    ModelRasterScope(raster) {
        ModelPresentationFrame(region.page, hovered)
        BoxWithConstraints(Modifier.fillMaxSize().modelOcclusionLayer(region.barOcclusion, raster) { 1f }) {
            val corner = maxHeight / 2
            Row(Modifier.fillMaxSize().clip(RoundedCornerShape(corner))
                .workspaceClearGlassBackground(corner).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                ShellRegionPage.entries.forEach { page ->
                    NavigationRailButton(stringResource(page.label), page.icon, Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { slots[page] = it.boundsInRoot() },
                        scene.acceptsInput, region.page == page, 1f, reducedMotion) { region.togglePage(page) }
                }
            }
        }
    }
}

@Composable
internal fun ShellRegionTooltip(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.tooltipKey, null, inputEnabled = false)
    val label = region.hoveredPage
    ModelRasterScope(raster) {
        ModelPresentationFrame(label)
        // design-style: transparent-root Tooltip follows the existing navigation text presentation.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(region.tooltipOcclusion, raster) { 1f },
            contentAlignment = Alignment.Center) {
            if (label != null) Text(stringResource(label.label), color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = PicoTheme.typography.bodyMedium.copy(
                    shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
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
    ModelPresentationFrame(alpha, region.page)
    SideEffect { region.recordCorner(key, with(density) { corner.toPx() }) }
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
private fun RegionHeader(title: String, close: () -> Unit, reducedMotion: Boolean) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Color.White,
            style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        NavigationRailButton(stringResource(R.string.desktop_close_panel), R.drawable.ic_workspace_close,
            Modifier.size(38.dp), true, null, 1f, reducedMotion, close)
    }
}

/** The two menu pages share one real glass face and the existing additive selection transaction. */
@Composable
internal fun ShellRegionMenu(scene: ImmersiveScene, region: ShellRegionPresentation, surfaceKey: String) {
    val raster = rememberModelHostRaster(scene, surfaceKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val preferencesProvider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by preferencesProvider.desktopSettings.collectAsStateWithLifecycle(initialValue = preferencesProvider.desktopPreferences)
    val selection = scene.modeSelection
    val flow = selection.flow?.takeIf { it.additive && region.page == ShellRegionPage.ADD }
    val result = scene.shell.result
    var bendPreviewId by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(scene, region.page) {
        onDispose {
            if (bendPreviewId != null && scene.shell.controller.pendingPreview?.first == bendPreviewId)
                scene.shell.cancelPreview()
            bendPreviewId = null
        }
    }
    val reducedMotion = preferences.reducedMotion
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.revision, preferences, flow, selection.selected, result, records)
        if (flow != null) {
            val candidates = shellSelectionCandidates(scene, records, state, flow)
            // A short list gets a short glass face; only the list scrolls when it reaches the budget.
            val height = (118 + 49 * maxOf(1, candidates.size)).dp
            RegionGlassFace(region, surfaceKey, raster, region.menuOcclusion, height, reducedMotion) {
                ShellWindowSelectionPage(scene, flow, Modifier.fillMaxSize(),
                    reducedMotion = reducedMotion, onCancelled = region::closePanels, onAccepted = region::closePanels)
            }
        } else if (region.page == ShellRegionPage.SETTINGS) {
            RegionGlassFace(region, surfaceKey, raster, region.menuOcclusion, reducedMotion = reducedMotion) {
                RegionHeader(stringResource(state.mode.productNameRes()), region::closePanels, reducedMotion)
                val showContainerTools = state.mode == ShellDesktopMode.CANOPY || state.mode == ShellDesktopMode.TILED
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
                    SurfacePreferences(preferences, state.mode, scene.host.desktopDebugWindowsAvailable,
                        onBendPreview = { value ->
                            val previous = bendPreviewId
                            val preview = scene.shell.request(ShellDesktopCommand.Configure(preferences = value))
                            bendPreviewId = (preview as? ShellCommandResult.Preview)?.id
                            if (bendPreviewId == null && previous != null &&
                                scene.shell.controller.pendingPreview?.first == previous) scene.shell.cancelPreview()
                        }, onChange = { value ->
                            preferencesProvider.setDesktopPreferences(value)
                            scene.shell.immediatePreferenceApply = true
                            val pending = scene.shell.controller.pendingPreview
                            if (bendPreviewId != null && pending != null && pending.first == bendPreviewId) {
                                if (pending.second.preferences == value.forMode(state.mode)) scene.shell.applyPreview()
                                else scene.shell.cancelPreview()
                            }
                            bendPreviewId = null
                        })
                    if (showContainerTools && scene.host.desktopDebugWindowsAvailable)
                        RegionTextButton(R.string.desktop_add_debug_window, scene.shell::addDesktopDebugWindow, Modifier.fillMaxWidth())
                    if (state.mode == ShellDesktopMode.CANOPY && result is ShellCommandResult.Rejected &&
                        result.reason == ShellPlanRejection.NO_FEASIBLE_LAYOUT)
                        Text(stringResource(result.reason.labelRes()), style = PicoTheme.typography.bodySmall,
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
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val profiles by scene.gestures.profiles.state.collectAsStateWithLifecycle()
    val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.mode, profiles, region.gestureControlsVisible)
        RegionGlassFace(region, region.operationsKey, raster, region.operationsOcclusion, reducedMotion = reducedMotion) {
            RegionHeader(stringResource(R.string.desktop_operations), region::closePanels, reducedMotion)
            ShellDirectionalOperations(scene, state.mode, reducedMotion)
            if (region.gestureControlsVisible) {
                RegionDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.hand_control_right), Modifier.weight(1f), color = Color.White,
                        style = PicoTheme.typography.bodyMedium)
                    WorkspaceSwitch(checked = profiles.enabled, onCheckedChange = scene.gestures::setEnabled,
                        enabled = profiles.phase != GestureProfilePhase.LOADING)
                }
                RegionTextButton(R.string.hand_control_manage, scene.host::openImmersiveGestureSettings, Modifier.fillMaxWidth())
            }
        }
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
private fun RegionTextButton(@StringRes label: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    WorkspaceButton(onClick, modifier, size = com.pico.spatial.ui.design.ButtonDefaults.Small,
        colors = com.pico.spatial.ui.design.ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = Color.White)) {
        Text(stringResource(label), style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Read-only Shell presentation, with no fake business window or full-container collider. */
@Composable
internal fun ShellEmptyRegion(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.emptyKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.mode, state.revision)
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.emptyOcclusion, raster) { 1f }
            .clip(RoundedCornerShape(ShellNavigationBar.OperationCorner))
            .workspaceClearGlassBackground(ShellNavigationBar.OperationCorner).background(Color.Black.copy(alpha = .38f)).padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(state.mode.productNameRes()), style = PicoTheme.typography.titleMedium, color = Color.White)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.desktop_empty_container_hint), style = PicoTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = .84f))
        }
    }
}

/**
 * Live surface tuning for the debug pass: distance and curvature are the real viewport inputs, so a
 * change re-plans the current desktop immediately and is persisted with the other desktop settings.
 */
@Composable
private fun SurfacePreferences(preferences: DesktopPreferences, mode: ShellDesktopMode, canopyDebug: Boolean,
    onBendPreview: (DesktopPreferences) -> Unit, onChange: (DesktopPreferences) -> Unit) {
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
        val canopy=mode==ShellDesktopMode.CANOPY && canopyDebug
        if (mode==ShellDesktopMode.TILED || canopy) {
            val bend=if(canopy)shown.canopyVerticalBendDegrees else shown.verticalBendDegrees
            if(canopy) {
                fun stepBend(increase: Boolean) {
                    val degrees=canopyBendStep(shown.canopyVerticalBendDegrees,increase)
                    apply(shown.copy(canopyVerticalBendDegrees=degrees))
                }
                SurfaceParameter(R.string.desktop_surface_canopy_curvature,String.format(Locale.US,"%.0f°",bend),
                    onMinus={stepBend(false)},onPlus={stepBend(true)})
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.desktop_surface_vertical_bend), Modifier.weight(1f),
                    style = PicoTheme.typography.bodySmall, color = Color.White)
                Text(String.format(Locale.US,"%.1f°",bend),
                    style = PicoTheme.typography.bodySmall, color = Color.White.copy(alpha = .84f))
            }
            WorkspaceSlider(value = bend, valueRange = if(canopy)DesktopPreferences.CANOPY_VERTICAL_BEND_RANGE
                else DesktopPreferences.VERTICAL_BEND_RANGE,
                modifier = Modifier.fillMaxWidth(), onValueChange = { value ->
                    val snapped = if(canopy)canopyBendStop(value) else kotlin.math.round(value*10f)/10f
                    val current=if(canopy)shown.canopyVerticalBendDegrees else shown.verticalBendDegrees
                    if (snapped != current) {
                        shown = if(canopy)shown.copy(canopyVerticalBendDegrees = snapped)
                            else shown.copy(verticalBendDegrees = snapped)
                        onBendPreview(shown)
                    }
                }, onValueChangeFinished = { apply(shown) })
            Text(stringResource(if(canopy)R.string.desktop_surface_canopy_curvature_hint else R.string.desktop_surface_bend_hint),
                style = PicoTheme.typography.bodySmall, color = Color.White.copy(alpha = .84f))
        }
        RegionTextButton(R.string.desktop_surface_reset, {
            val defaults = DesktopPreferences(snapFreeWindows = shown.snapFreeWindows)
            apply(if (canopyMode) defaults.copy(distanceM = shown.distanceM)
                else defaults.copy(canopyDistanceM = shown.canopyDistanceM))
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
