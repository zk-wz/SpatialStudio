package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.launch

/** Bounded, single-line display title shared by the window and desktop pages. */
internal fun modelWindowTitle(records: Map<WindowId, WindowRecord>, id: WindowId, fallback: String): String {
    val record = records[id]
    return record?.applicationName?.takeIf { it.isNotBlank() }
        ?: record?.title?.takeIf { it.isNotBlank() }
        ?: fallback
}

private enum class DockMode { WINDOWS, DESKTOP, ENVIRONMENTS, MODELS }

/** Header is a quiet title plus counts; the mode entry states the real current product state. */
@Composable
private fun DockHeader(
    windowCount: Int,
    contextCount: Int,
    mode: ShellDesktopMode,
    onOpenDesktop: () -> Unit,
) {
    val colors = workspaceComponentColors()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.desktop_dock_title), Modifier.weight(1f),
                style = PicoTheme.typography.titleSmall, color = colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.desktop_header_count, windowCount, contextCount),
                style = PicoTheme.typography.bodySmall, color = colors.labelSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(
            colors = shellDockSelectedColors(mode != ShellDesktopMode.FREEFORM),
            onClick = onOpenDesktop,
            modifier = Modifier.fillMaxWidth(),
            size = ButtonDefaults.Small,
            contentPadding = ShellDockAppearance.RowActionPadding,
        ) {
            Text(stringResource(R.string.desktop_entry, stringResource(mode.productNameRes())),
                Modifier.weight(1f), style = PicoTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DockModeRow(activeMode: DockMode, showEnvironments: Boolean, onSelect: (DockMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
        DockMode.entries.forEach { mode ->
            if (mode == DockMode.ENVIRONMENTS && !showEnvironments) return@forEach
            if (mode == DockMode.MODELS && !BuildConfig.DEBUG) return@forEach
            Button(
                colors = shellDockSelectedColors(activeMode == mode),
                onClick = { onSelect(mode) },
                modifier = Modifier.weight(1f),
                size = ButtonDefaults.Small,
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                Text(stringResource(mode.labelRes()), style = PicoTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun DockMode.labelRes(): Int = when (this) {
    DockMode.WINDOWS -> R.string.desktop_dock_windows
    DockMode.DESKTOP -> R.string.desktop_page_title
    DockMode.ENVIRONMENTS -> R.string.desktop_dock_environments
    DockMode.MODELS -> R.string.model_application_test_label
}

/**
 * Pure workbench UI content: the Stage host owns raster, geometry and density. Listing reads the
 * business registry, so parked and minimized windows stay recoverable even when no [ModelWindow]
 * presentation currently exists. Window and desktop pages share one selection owner.
 */
@Composable
internal fun ModelWindowList(scene: ImmersiveScene, onOpenApplications: () -> Unit) {
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val environments = provider.immersiveEnvironments
    val comparisons = provider.renderComparisonControls
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val desktop by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val gazeCursor by provider.immersiveGazeCursorEnabled.collectAsStateWithLifecycle(initialValue = true)
    val freeChromeAlways by provider.immersiveFreeChromeAlwaysVisible.collectAsStateWithLifecycle(initialValue = false)
    var mode by remember { mutableStateOf(DockMode.WINDOWS) }
    var debugExpanded by remember { mutableStateOf(false) }
    val preview = scene.shell.preview
    LaunchedEffect(preview) {
        if (preview != null) mode = DockMode.DESKTOP
    }
    val windowIds = records.keys.filter { records[it]?.parentId == PARENT_ID_MAIN }
    // One workbench owner for every page: the region face reads the same selection.
    val selection = scene.workbenchSelection.selected
    val toggle: (WindowId, Boolean) -> Unit = { id, checked -> scene.workbenchSelection.toggle(id, checked) }
    val activeMode = when {
        mode == DockMode.ENVIRONMENTS && environments == null -> DockMode.WINDOWS
        mode == DockMode.MODELS && !BuildConfig.DEBUG -> DockMode.WINDOWS
        else -> mode
    }
    // A changed child display list does not submit this workbench's own HardwareRenderer. External
    // preview/state changes and page switches must request that real frame explicitly.
    ModelPresentationFrame(activeMode, desktop.revision, preview?.first)
    val applicationFallback = stringResource(R.string.model_application_window)
    val contextCount = when (desktop.mode) {
        ShellDesktopMode.FREEFORM -> 0
        ShellDesktopMode.TILED -> desktop.rows.size
        ShellDesktopMode.FOCUS -> desktop.tasks.size
    }
    // design-style: opaque-root Stage attachment: an app-owned quiet surface, not system glass.
    Column(Modifier.fillMaxSize()
            .workspacePanelBackground(RoundedCornerShape(ShellDockAppearance.RootCorner))
            .padding(ShellDockAppearance.RootPadding),
        verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.SectionGap)) {
        DockHeader(
            windowCount = windowIds.size,
            contextCount = contextCount,
            mode = desktop.mode,
            onOpenDesktop = { mode = DockMode.DESKTOP },
        )
        DockModeRow(
            activeMode = activeMode,
            showEnvironments = environments != null,
            onSelect = { mode = it },
        )
        when (activeMode) {
            DockMode.ENVIRONMENTS -> if (environments != null) ModelEnvironmentPicker(environments)
            DockMode.MODELS -> if (BuildConfig.DEBUG) ModelApplicationTestPanel(scene)
            DockMode.DESKTOP -> ShellDesktopControls(
                scene = scene,
                selected = selection,
                onToggle = toggle,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            DockMode.WINDOWS -> ShellWindowPage(
                scene = scene,
                records = records,
                selection = selection,
                mode = desktop.mode,
                fallback = applicationFallback,
                onToggle = toggle,
                onClear = { scene.workbenchSelection.clear() },
            )
        }
        if (debugExpanded && comparisons != null) RenderComparisonPanelButtons(comparisons)
        DockFooter(
            showDebug = comparisons != null,
            debugExpanded = debugExpanded,
            gazeCursor = gazeCursor,
            freeChromeAlways = freeChromeAlways,
            onOpenManagement = { scene.restore(ImmersiveScene.MANAGEMENT_ID) },
            onOpenApplications = {
                scene.restore(ImmersiveScene.MANAGEMENT_ID)
                onOpenApplications()
            },
            onToggleGazeCursor = { provider.setImmersiveGazeCursorEnabled(!gazeCursor) },
            onToggleFreeChrome = { provider.setImmersiveFreeChromeAlwaysVisible(!freeChromeAlways) },
            onToggleDebug = { debugExpanded = !debugExpanded },
        )
    }
}

/**
 * Each registry window gets a readable title, a real state caption and one restore/show action.
 * The selection summary stays fixed; every scope action is a full-width row in the same bounded
 * list, so no four-way squeeze and every affected window stays scrollable.
 */
@Composable
private fun ColumnScope.ShellWindowPage(
    scene: ImmersiveScene,
    records: Map<WindowId, WindowRecord>,
    selection: Set<WindowId>,
    mode: ShellDesktopMode,
    fallback: String,
    onToggle: (WindowId, Boolean) -> Unit,
    onClear: () -> Unit,
) {
    val colors = workspaceComponentColors()
    if (selection.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(bottom = ShellDockAppearance.ListGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            Text(stringResource(R.string.desktop_selected, selection.size), Modifier.weight(1f),
                style = PicoTheme.typography.bodySmall, color = colors.labelSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Button(colors = shellDockQuietButtonColors(), onClick = onClear,
                size = ButtonDefaults.Small, contentPadding = ShellDockAppearance.RowActionPadding) {
                Text(stringResource(R.string.desktop_clear_selection),
                    style = PicoTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        if (selection.isNotEmpty()) selectionActionItems(scene, selection, mode)
        if (records.isEmpty()) {
            item("window-empty") {
                Text(stringResource(R.string.model_window_list_hint), style = PicoTheme.typography.bodySmall,
                    color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        items(records.keys.toList(), key = { "window-${it.raw}" }) { id ->
            ShellWindowRow(
                scene = scene,
                id = id,
                records = records,
                title = modelWindowTitle(records, id, fallback),
                selected = id in selection,
                onSelectedChange = { onToggle(id, it) },
            )
        }
    }
}

/** Selected windows enter a managed desktop through the shared command owners, one row at a time. */
private fun LazyListScope.selectionActionItems(
    scene: ImmersiveScene,
    selection: Set<WindowId>,
    mode: ShellDesktopMode,
) {
    item("selection-boundless") {
        DesktopScopeAction(
            label = R.string.desktop_mode_boundless,
            caption = stringResource(when (mode) {
                ShellDesktopMode.FREEFORM -> R.string.desktop_scope_local
                ShellDesktopMode.TILED -> R.string.desktop_join_workspace
                ShellDesktopMode.FOCUS -> R.string.desktop_scope_global_switch
            }),
            onClick = { scene.shell.organizeSelection(ShellDesktopMode.TILED, selection.toList()) },
        )
    }
    item("selection-focus") {
        DesktopScopeAction(
            label = R.string.desktop_create_focus_task,
            caption = stringResource(
                if (mode == ShellDesktopMode.TILED) R.string.desktop_scope_global_switch
                else R.string.desktop_scope_create_task),
            onClick = { scene.shell.organizeSelection(ShellDesktopMode.FOCUS, selection.toList()) },
        )
    }
    // Merging into the current task is a focus-desktop action only; a tiled band has no task.
    if (mode == ShellDesktopMode.FOCUS) item("selection-current-task") {
        DesktopScopeAction(
            label = R.string.desktop_add_current_task,
            caption = null,
            onClick = { scene.shell.addToCurrentTask(selection.toList()) },
        )
    }
}

@Composable
private fun ShellWindowRow(
    scene: ImmersiveScene,
    id: WindowId,
    records: Map<WindowId, WindowRecord>,
    title: String,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
) {
    val colors = workspaceComponentColors()
    val window = scene.windows[id]
    val minimized = window?.minimized == true
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        WorkspaceCheckbox(checked = selected, onCheckedChange = onSelectedChange)
        Column(Modifier.weight(1f)) {
            Text(title, style = PicoTheme.typography.bodyMedium, color = colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(desktopWindowState(scene, id, records), style = PicoTheme.typography.bodySmall,
                color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if(records[id]?.contentSource!=WindowContentSource.HOST_TRANSLATION) {
            val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
            Button(colors = shellDockQuietButtonColors(), onClick = { scene.toggleTranslation(id) },
                enabled = provider.translationPreferences.enabled && !scene.panels.modal(id),
                size = ButtonDefaults.Small, contentPadding = ShellDockAppearance.RowActionPadding) {
                Text(stringResource(R.string.translation_title), style = PicoTheme.typography.labelMedium, maxLines = 1)
            }
        }
        Button(colors = shellDockQuietButtonColors(), onClick = { scene.restore(id) },
            size = ButtonDefaults.Small, contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(if (window == null || minimized) R.string.model_restore else R.string.model_show),
                style = PicoTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** Management/App Center shortcuts and the collapsed debug tools share one quiet footer row. */
@Composable
private fun DockFooter(
    showDebug: Boolean,
    debugExpanded: Boolean,
    gazeCursor: Boolean,
    freeChromeAlways: Boolean,
    onOpenManagement: () -> Unit,
    onOpenApplications: () -> Unit,
    onToggleGazeCursor: () -> Unit,
    onToggleFreeChrome: () -> Unit,
    onToggleDebug: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
        Button(colors = shellDockQuietButtonColors(), onClick = onOpenManagement,
            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
            contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(R.string.model_management), style = PicoTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(colors = shellDockQuietButtonColors(), onClick = onOpenApplications,
            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
            contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(R.string.model_applications), style = PicoTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(colors = shellDockSelectedColors(gazeCursor), onClick = onToggleGazeCursor,
            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
            contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(R.string.desktop_gaze_cursor), style = PicoTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(colors = shellDockSelectedColors(freeChromeAlways), onClick = onToggleFreeChrome,
            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
            contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(R.string.desktop_free_chrome_always), style = PicoTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showDebug) Button(colors = shellDockSelectedColors(debugExpanded), onClick = onToggleDebug,
            size = ButtonDefaults.Small, contentPadding = ShellDockAppearance.RowActionPadding) {
            Text(stringResource(R.string.desktop_debug), style = PicoTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun RenderComparisonPanelButtons(controls: RenderComparisonControls) {
    val opening by controls.opening.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    var failed by remember {mutableStateOf(false)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
        RenderComparisonKind.entries.forEach {kind ->
            Button(onClick={scope.launch {failed=false;failed=!controls.open(kind)}},
                enabled=kind !in opening,modifier=Modifier.weight(1f),size=ButtonDefaults.Small,
                colors=shellDockQuietButtonColors()) {
                Text(if(kind==RenderComparisonKind.HOST)"Host" else "Linux",style=PicoTheme.typography.labelMedium)
            }
        }
    }
    if(failed)Text(stringResource(R.string.desktop_reject_presentation_unavailable),
        style=PicoTheme.typography.bodySmall,color=workspaceComponentColors().labelSecondary)
}
