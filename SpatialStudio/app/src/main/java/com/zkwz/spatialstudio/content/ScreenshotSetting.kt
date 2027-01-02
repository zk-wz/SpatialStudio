package com.zkwz.spatialstudio.content

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction

@Composable
internal fun ScreenshotSetting(graph: AppGraph, writable: Boolean) {
    val preferences by graph.settings.snapshot.collectAsStateWithLifecycle()
    val saving by graph.settings.screenshotSaving.collectAsStateWithLifecycle()
    val value = preferences.values.screenshot
    ShortcutFeature(stringResource(R.string.screenshot_settings_title), value.enabled, writable && !saving,
        onChange = { graph.settings.saveScreenshotEnabled(it) },
        onReset = { graph.settings.resetScreenshotShortcuts() }) { enabled ->
        for (action in ScreenshotShortcutAction.entries) {
            ShortcutBinding(graph, stringResource(action.label()), value.shortcut(action), enabled) {
                graph.settings.saveScreenshotShortcut(action, it)
            }
        }
    }
}

private fun ScreenshotShortcutAction.label() = when (this) {
    ScreenshotShortcutAction.CAPTURE -> R.string.screenshot_settings_capture
    ScreenshotShortcutAction.PIN -> R.string.screenshot_settings_pin
    ScreenshotShortcutAction.CLOSE_ALL -> R.string.screenshot_settings_close_all
}
