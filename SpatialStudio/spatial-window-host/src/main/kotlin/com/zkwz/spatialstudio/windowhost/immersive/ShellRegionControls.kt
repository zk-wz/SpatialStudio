package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

/** Container panels do not own an editing mode: member gestures are always available. */
@Composable
internal fun ShellRegionBar(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.barKey, null)
    ModelRasterScope(raster) {
        ModelPresentationFrame(region.menuOpen, region.operationsOpen)
        Row(Modifier.fillMaxSize().modelOcclusionLayer(region.barOcclusion, raster) { 1f }
                .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            DesktopButton(R.string.desktop_menu, { region.toggleMenu() },
                Modifier.weight(1f), primary = region.menuOpen)
            DesktopButton(R.string.desktop_operations, { region.toggleOperations() },
                Modifier.weight(1f), primary = region.operationsOpen)
        }
    }
}

/** Normal menu retains only parameters and incremental Add. */
@Composable
internal fun ShellRegionMenu(scene: ImmersiveScene, region: ShellRegionPresentation, surfaceKey: String) {
    val raster = rememberModelHostRaster(scene, surfaceKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val preferencesProvider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by preferencesProvider.desktopSettings.collectAsStateWithLifecycle(initialValue = preferencesProvider.desktopPreferences)
    val selection = scene.modeSelection
    val flow = selection.flow?.takeIf { it.additive }
    val result=scene.shell.result
    var bendPreviewId by remember { mutableStateOf<Long?>(null) }
    DisposableEffect(scene) {
        onDispose {
            if (bendPreviewId != null && scene.shell.controller.pendingPreview?.first == bendPreviewId)
                scene.shell.cancelPreview()
        }
    }
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.revision, preferences, flow, selection.selected,result)
        // design-style: opaque-root Existing Stage parameter surface.
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.menuOcclusion, raster) { 1f }
            .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (flow != null) ShellWindowSelectionPage(scene, flow, Modifier.weight(1f))
            else {
                Text(stringResource(R.string.desktop_menu_title, stringResource(state.mode.productNameRes())),
                    style = PicoTheme.typography.titleSmall)
                DesktopButton(R.string.desktop_add_windows_label, {
                    scene.shell.cancelPreview()
                    selection.begin(state.mode, additive = true)
                }, Modifier.fillMaxWidth(), primary = true)
                val showContainerTools = state.mode == ShellDesktopMode.CANOPY || state.mode == ShellDesktopMode.TILED
                if (showContainerTools && scene.host.desktopDebugWindowsAvailable) {
                    DesktopButton(R.string.desktop_add_debug_window, scene.shell::addDesktopDebugWindow, Modifier.fillMaxWidth())
                }
                if(state.mode==ShellDesktopMode.CANOPY && result is ShellCommandResult.Rejected &&
                    result.reason==ShellPlanRejection.NO_FEASIBLE_LAYOUT)
                    Text(stringResource(result.reason.labelRes()),style=PicoTheme.typography.bodySmall,
                        color=workspaceComponentColors().labelSecondary)
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    if (showContainerTools) {
                        item("free-window-snap") {
                            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.desktop_snap_free_windows), Modifier.weight(1f),
                                    style = PicoTheme.typography.bodySmall)
                                WorkspaceSwitch(checked = preferences.snapFreeWindows, onCheckedChange = {
                                    preferencesProvider.setDesktopPreferences(preferences.copy(snapFreeWindows = it))
                                })
                            }
                        }
                    }
                    item("parameters") { SurfacePreferences(preferences, state.mode,
                        scene.host.desktopDebugWindowsAvailable,
                        onBendPreview = { value ->
                            val previous = bendPreviewId
                            val result = scene.shell.request(ShellDesktopCommand.Configure(preferences = value))
                            bendPreviewId = (result as? ShellCommandResult.Preview)?.id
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
                        }) }
                }
            }
        }
    }
}

/** Navigation and hand controls share the existing region surface and its certified extent. */
@Composable
internal fun ShellRegionOperations(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.operationsKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val profiles by scene.gestures.profiles.state.collectAsStateWithLifecycle()
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.mode, profiles, region.gestureControlsVisible)
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.operationsOcclusion, raster) { 1f }
            .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            if (state.mode == ShellDesktopMode.CANOPY) {
                Text(stringResource(R.string.desktop_canopy_operations_hint),
                    style = PicoTheme.typography.bodyMedium)
            } else ShellDirectionalOperations(scene)
            if (region.gestureControlsVisible) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.hand_control_right), Modifier.weight(1f), style = PicoTheme.typography.labelMedium)
                        WorkspaceSwitch(checked = profiles.enabled, onCheckedChange = scene.gestures::setEnabled,
                            enabled = profiles.phase != GestureProfilePhase.LOADING)
                    }
                }
                DesktopButton(R.string.hand_control_manage, scene.host::openImmersiveGestureSettings, Modifier.fillMaxWidth())
            }
        }
    }
}

/** Read-only Shell presentation, with no fake business window or full-container collider. */
@Composable
internal fun ShellEmptyRegion(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.emptyKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.mode, state.revision)
        // design-style: opaque-root Existing Stage empty-container presentation.
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.emptyOcclusion, raster) { 1f }
            .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(state.mode.productNameRes()), style = PicoTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.desktop_empty_container_hint), style = PicoTheme.typography.bodyMedium,
                color = workspaceComponentColors().labelSecondary)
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
    val colors = workspaceComponentColors()
    // A local copy makes repeated taps accumulate before the asynchronous settings save lands.
    var shown by remember { mutableStateOf(preferences) }
    LaunchedEffect(preferences) { shown = preferences }
    ModelPresentationFrame(shown)
    fun apply(value: DesktopPreferences) { shown = value; onChange(value) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.desktop_surface_title), style = PicoTheme.typography.bodySmall,
            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    style = PicoTheme.typography.bodySmall, color = colors.labelPrimary)
                Text(String.format(Locale.US,"%.1f°",bend),
                    style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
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
                style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        }
        DesktopButton(R.string.desktop_surface_reset, {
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
    val colors = workspaceComponentColors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        DesktopLabelButton("−", onMinus)
        Text(value, Modifier.width(62.dp), style = PicoTheme.typography.bodySmall,
            color = colors.labelSecondary, maxLines = 1, textAlign = TextAlign.End)
        DesktopLabelButton("+", onPlus)
    }
}
