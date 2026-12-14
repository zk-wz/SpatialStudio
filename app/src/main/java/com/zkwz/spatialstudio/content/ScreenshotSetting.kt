package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.*

@Composable
internal fun ScreenshotSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.screenshotSaving.collectAsState()
    val value = preferences.values.screenshot
    val enabled = preferences.ready && preferences.writable && !saving
    var recording by remember { mutableStateOf<ScreenshotShortcutAction?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ManagementSectionHeading(stringResource(R.string.screenshot_settings_title))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(stringResource(R.string.screenshot_settings_enabled))
            Switch(checked = value.enabled, enabled = enabled, onCheckedChange = { graph.settings.saveScreenshotEnabled(it) })
        }
        if (value.enabled) {
            for (action in ScreenshotShortcutAction.entries) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementBody(stringResource(action.label()), Modifier.width(156.dp))
                    ManagementButton(enabled = enabled, modifier = Modifier.widthIn(min = 140.dp), onClick = { recording = action }) {
                        Text(value.shortcut(action)?.let(::keyboardShortcutLabel) ?: stringResource(R.string.screenshot_settings_unassigned))
                    }
                    ManagementButton(enabled = enabled && value.shortcut(action) != null,
                        onClick = { graph.settings.saveScreenshotShortcut(action, null) }) {
                        Text(stringResource(R.string.screenshot_settings_remove))
                    }
                }
            }
            ManagementButton(enabled = enabled, onClick = { graph.settings.resetScreenshotShortcuts() }) {
                Text(stringResource(R.string.management_reset_default))
            }
        }
    }
    recording?.let { action ->
        ShortcutRecorderDialog(graph, stringResource(action.label()), conflict = { candidate ->
            ScreenshotShortcutAction.entries.any { it != action && value.shortcut(it) == candidate } ||
                preferences.values.translation.bindings.values.any { it == candidate.wireValue } ||
                preferences.values.desktop.shortcuts.values.any { it == candidate.wireValue }
        }, onApply = { graph.settings.saveScreenshotShortcut(action, it); recording = null },
            onDismiss = { recording = null })
    }
}

private fun ScreenshotShortcutAction.label() = when (this) {
    ScreenshotShortcutAction.CAPTURE -> R.string.screenshot_settings_capture
    ScreenshotShortcutAction.PIN -> R.string.screenshot_settings_pin
    ScreenshotShortcutAction.CLOSE_ALL -> R.string.screenshot_settings_close_all
}
