package com.zkwz.spatialstudio.content

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.keyboardShortcutFromEvent
import com.zkwz.spatialstudio.windowhost.keyboardShortcutLabel

@Composable
internal fun ShortcutRecorderDialog(graph: AppGraph, title: String, conflict: (KeyboardShortcut) -> Boolean,
    onApply: (KeyboardShortcut) -> Unit, onDismiss: () -> Unit) {
    var candidate by remember(title) { mutableStateOf<KeyboardShortcut?>(null) }
    val focus = remember { FocusRequester() }
    val settings by graph.settings.snapshot.collectAsState()
    val rejected = candidate?.let(conflict) == true
    DisposableEffect(graph.windowHost) {
        graph.windowHost.recordingShortcut = true
        onDispose { graph.windowHost.recordingShortcut = false }
    }
    WorkspaceAlertDialog(onDismissRequest = onDismiss) {
        Column(Modifier.padding(24.dp).onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP) onDismiss()
            } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                keyboardShortcutFromEvent(event)?.let { candidate = it }
            }
            true
        }.focusRequester(focus).focusable(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            ManagementSubheading(title)
            ManagementBody(candidate?.let(::keyboardShortcutLabel) ?: stringResource(R.string.screenshot_settings_press))
            if (rejected) ManagementBody(stringResource(R.string.screenshot_settings_conflict))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementButton(enabled = settings.ready && settings.writable && candidate != null && !rejected,
                    onClick = { candidate?.takeUnless(conflict)?.let(onApply) }) { Text(stringResource(R.string.screenshot_settings_apply)) }
                ManagementButton(onClick = onDismiss) { Text(stringResource(R.string.management_cancel)) }
            }
        }
        LaunchedEffect(title) { focus.requestFocus() }
    }
}
