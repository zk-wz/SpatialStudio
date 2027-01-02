package com.zkwz.spatialstudio.content

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import com.zkwz.spatialstudio.windowhost.keyboardShortcutFromEvent
import com.zkwz.spatialstudio.windowhost.keyboardShortcutLabel

@Composable
internal fun ShortcutRecorderDialog(graph: AppGraph, title: String, current: KeyboardShortcut?,
    onApply: (KeyboardShortcut) -> Unit, onDismiss: () -> Unit) {
    var candidate by remember(title) { mutableStateOf<KeyboardShortcut?>(null) }
    val focus = remember { FocusRequester() }
    val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
    fun conflict(key: KeyboardShortcut) = key != current && settings.values.shortcutInUse(key)
    val rejected = candidate?.let(::conflict) == true
    DisposableEffect(graph.windowHost) {
        graph.windowHost.recordingShortcut = true
        onDispose { graph.windowHost.recordingShortcut = false }
    }
    ManagementPrompt(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.screenshot_settings_apply),
        confirmEnabled = settings.ready && settings.writable && candidate != null && !rejected,
        onConfirm = { candidate?.takeUnless(::conflict)?.let(onApply) },
        modifier = Modifier.onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP) onDismiss()
            } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                keyboardShortcutFromEvent(event)?.let { candidate = it }
            }
            true
        }.focusRequester(focus).focusable(),
    ) {
        ManagementBody(candidate?.let(::keyboardShortcutLabel) ?: stringResource(R.string.screenshot_settings_press))
        if (rejected) ManagementBody(stringResource(R.string.screenshot_settings_conflict))
        LaunchedEffect(title) { focus.requestFocus() }
    }
}
