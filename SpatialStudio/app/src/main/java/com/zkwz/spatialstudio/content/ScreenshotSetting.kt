package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog as BasicAlertDialog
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
                        Text(value.shortcut(action)?.let(::screenshotShortcutLabel) ?: stringResource(R.string.screenshot_settings_unassigned))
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
        var candidate by remember(action) { mutableStateOf<ScreenshotShortcut?>(null) }
        val focus = remember { FocusRequester() }
        val conflict = candidate != null && (ScreenshotShortcutAction.entries.any { it != action && value.shortcut(it) == candidate } ||
            preferences.values.translation.bindings.values.any { it == candidate?.wireValue })
        DisposableEffect(graph.windowHost) {
            graph.windowHost.recordingScreenshotShortcut = true
            onDispose { graph.windowHost.recordingScreenshotShortcut = false }
        }
        BasicAlertDialog(onDismissRequest = { recording = null }) {
            Column(Modifier.padding(24.dp).onPreviewKeyEvent {
                val event = it.nativeKeyEvent
                if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (event.action == KeyEvent.ACTION_UP) recording = null; true }
                else {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) screenshotShortcutFromEvent(event)?.let { chord -> candidate = chord }
                    true
                }
            }.focusRequester(focus).focusable(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                ManagementSubheading(stringResource(action.label()))
                ManagementBody(candidate?.let(::screenshotShortcutLabel) ?: stringResource(R.string.screenshot_settings_press))
                if (conflict) ManagementBody(stringResource(R.string.screenshot_settings_conflict))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(enabled = candidate != null && !conflict && enabled, onClick = {
                        graph.settings.saveScreenshotShortcut(action, candidate)
                        recording = null
                    }) { Text(stringResource(R.string.screenshot_settings_apply)) }
                    ManagementButton(onClick = { recording = null }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
            LaunchedEffect(action) { focus.requestFocus() }
        }
    }
}

private fun ScreenshotShortcutAction.label() = when (this) {
    ScreenshotShortcutAction.CAPTURE -> R.string.screenshot_settings_capture
    ScreenshotShortcutAction.PIN -> R.string.screenshot_settings_pin
    ScreenshotShortcutAction.CLOSE_ALL -> R.string.screenshot_settings_close_all
}
