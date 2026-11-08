package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.settings.AppPreferences
import com.zkwz.spatialstudio.windowhost.DesktopAction
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction
import com.zkwz.spatialstudio.windowhost.WorkspaceSlider
import com.zkwz.spatialstudio.windowhost.keyboardShortcutLabel
import kotlin.math.roundToInt

@Composable
internal fun DesktopSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.desktopSaving.collectAsState()
    val value = preferences.values.desktop
    val enabled = preferences.ready && preferences.writable && !saving
    var distance by remember(value.distanceM) { mutableStateOf(value.distanceM) }
    var horizontalCurvature by remember(value.horizontalCurvature) { mutableStateOf(value.horizontalCurvature) }
    var verticalCurvature by remember(value.verticalCurvature) { mutableStateOf(value.verticalCurvature) }
    var recording by remember { mutableStateOf<DesktopAction?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ManagementSectionHeading(stringResource(R.string.desktop_settings_title))
        ManagementBody(stringResource(R.string.desktop_settings_description))
        DesktopSlider(
            label = stringResource(R.string.desktop_settings_distance),
            valueText = stringResource(R.string.desktop_settings_distance_value, distance),
            value = distance,
            range = .9f..3.5f,
            enabled = enabled,
            onValueChange = { distance = it },
            onValueChangeFinished = { if (distance != value.distanceM) graph.settings.saveDesktopPreferences(value.copy(distanceM = distance)) },
        )
        DesktopSlider(
            label = stringResource(R.string.desktop_settings_horizontal_curvature),
            valueText = stringResource(R.string.desktop_settings_curvature_value, (horizontalCurvature * 100).roundToInt()),
            value = horizontalCurvature,
            range = 0f..1f,
            enabled = enabled,
            onValueChange = { horizontalCurvature = it },
            onValueChangeFinished = {
                if (horizontalCurvature != value.horizontalCurvature) {
                    graph.settings.saveDesktopPreferences(value.copy(horizontalCurvature = horizontalCurvature))
                }
            },
        )
        DesktopSlider(
            label = stringResource(R.string.desktop_settings_vertical_curvature),
            valueText = stringResource(R.string.desktop_settings_curvature_value, (verticalCurvature * 100).roundToInt()),
            value = verticalCurvature,
            range = 0f..1f,
            enabled = enabled,
            onValueChange = { verticalCurvature = it },
            onValueChangeFinished = {
                if (verticalCurvature != value.verticalCurvature) {
                    graph.settings.saveDesktopPreferences(value.copy(verticalCurvature = verticalCurvature))
                }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(stringResource(R.string.desktop_settings_reduced_motion))
            Switch(checked = value.reducedMotion, enabled = enabled, onCheckedChange = {
                graph.settings.saveDesktopPreferences(value.copy(reducedMotion = it))
            })
        }
        ManagementBody(stringResource(R.string.desktop_settings_reduced_motion_description))
        ManagementSubheading(stringResource(R.string.desktop_settings_shortcuts))
        ManagementBody(stringResource(R.string.desktop_settings_shortcuts_description))
        for (action in DesktopAction.entries) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementBody(stringResource(action.label()), Modifier.width(156.dp))
                    ManagementBody(value.shortcuts[action]?.let(KeyboardShortcut::parse)?.let(::keyboardShortcutLabel)
                        ?: stringResource(R.string.desktop_settings_shortcut_unassigned), Modifier.width(140.dp))
                    ManagementButton(enabled = enabled, modifier = Modifier.widthIn(min = 96.dp), onClick = { recording = action }) {
                        Text(stringResource(R.string.desktop_settings_shortcut_record))
                    }
                    ManagementButton(enabled = enabled && value.shortcuts[action] != null,
                        onClick = { graph.settings.saveDesktopShortcut(action, null) }) {
                        Text(stringResource(R.string.desktop_settings_shortcut_remove))
                    }
                }
                if (action in value.conflictedShortcuts) ManagementBody(stringResource(R.string.desktop_settings_shortcut_conflict))
            }
        }
    }
    recording?.let { action ->
        ShortcutRecorderDialog(
            graph = graph,
            title = stringResource(R.string.desktop_settings_record_title, stringResource(action.label())),
            conflict = { candidate -> reservedBindings(preferences.values, action).contains(candidate.wireValue) },
            onApply = { shortcut -> graph.settings.saveDesktopShortcut(action, shortcut); recording = null },
            onDismiss = { recording = null },
        )
    }
}

/** Every other desktop raw binding keeps its collision even when disabled, as do screenshot and translation bindings. */
private fun reservedBindings(values: AppPreferences, exclude: DesktopAction): Set<String> {
    val used = mutableSetOf<String>()
    for (action in DesktopAction.entries) {
        if (action != exclude) values.desktop.shortcuts[action]?.let { used.add(it) }
    }
    for (action in ScreenshotShortcutAction.entries) values.screenshot.shortcut(action)?.wireValue?.let { used.add(it) }
    for (binding in values.translation.bindings.values) binding?.let { used.add(it) }
    return used
}

@Composable
private fun DesktopSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>,
    enabled: Boolean, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ManagementBody(label)
            ManagementSubheading(valueText)
        }
        WorkspaceSlider(value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(),
            valueRange = range, onValueChangeFinished = onValueChangeFinished, enabled = enabled)
    }
}

private fun DesktopAction.label() = when (this) {
    DesktopAction.PREVIOUS_WINDOW -> R.string.desktop_settings_action_previous_window
    DesktopAction.NEXT_WINDOW -> R.string.desktop_settings_action_next_window
    DesktopAction.PREVIOUS_CONTEXT -> R.string.desktop_settings_action_previous_context
    DesktopAction.NEXT_CONTEXT -> R.string.desktop_settings_action_next_context
    DesktopAction.OVERVIEW -> R.string.desktop_settings_action_overview
    DesktopAction.CENTER -> R.string.desktop_settings_action_center
    DesktopAction.RELOCATE -> R.string.desktop_settings_action_relocate
}
