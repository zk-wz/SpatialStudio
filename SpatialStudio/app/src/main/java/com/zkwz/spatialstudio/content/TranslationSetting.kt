package com.zkwz.spatialstudio.content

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.translation.*
import com.zkwz.spatialstudio.windowhost.*
import kotlinx.coroutines.launch

@Composable
internal fun TranslationSetting(graph: AppGraph) {
    val settings by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.translationSaving.collectAsState()
    val value = settings.values.translation
    val enabled = settings.ready && settings.writable && !saving
    var recording by remember { mutableStateOf<TranslationAction?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ManagementSectionHeading(stringResource(R.string.translation_settings_title))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(stringResource(R.string.translation_settings_enabled))
            Switch(checked = value.enabled, enabled = enabled, onCheckedChange = { graph.settings.saveTranslationEnabled(it) })
        }
        if (value.enabled) {
            TranslationAction.entries.forEach { action ->
                val binding = value.binding(action)?.let(ScreenshotShortcut::parse)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementBody(stringResource(action.translationLabel()), Modifier.width(156.dp))
                    ManagementButton(enabled = enabled, modifier = Modifier.widthIn(min = 140.dp), onClick = { recording = action }) {
                        Text(binding?.let(::screenshotShortcutLabel) ?: stringResource(R.string.screenshot_settings_unassigned))
                    }
                    ManagementButton(enabled = enabled && binding != null, onClick = { graph.settings.saveTranslationShortcut(action, null) }) {
                        Text(stringResource(R.string.screenshot_settings_remove))
                    }
                }
            }
            ManagementButton(enabled = enabled, onClick = { graph.settings.resetTranslationShortcuts() }) { Text(stringResource(R.string.management_reset_default)) }
            ManagementSubheading(stringResource(R.string.translation_settings_services))
            TranslationProvider.entries.forEach { provider ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ManagementBody(provider.title, Modifier.width(156.dp))
                    Switch(checked = provider in value.providers, enabled = enabled,
                        onCheckedChange = { graph.settings.saveTranslationProvider(provider, it) })
                }
            }
            TranslationKeySetting(graph)
        }
    }
    recording?.let { action ->
        var candidate by remember(action) { mutableStateOf<ScreenshotShortcut?>(null) }
        val focus = remember { FocusRequester() }
        val conflict = candidate != null && (TranslationAction.entries.any { it != action && value.binding(it) == candidate?.wireValue } ||
            ScreenshotShortcutAction.entries.any { settings.values.screenshot.shortcut(it) == candidate })
        DisposableEffect(graph.windowHost) {
            graph.windowHost.recordingScreenshotShortcut = true
            onDispose { graph.windowHost.recordingScreenshotShortcut = false }
        }
        BasicAlertDialog(onDismissRequest = { recording = null }) {
            Column(Modifier.padding(24.dp).onPreviewKeyEvent {
                val event = it.nativeKeyEvent
                if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (event.action == KeyEvent.ACTION_UP) recording = null; true }
                else { if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) screenshotShortcutFromEvent(event)?.let { candidate = it }; true }
            }.focusRequester(focus).focusable(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                ManagementSubheading(stringResource(action.translationLabel()))
                ManagementBody(candidate?.let(::screenshotShortcutLabel) ?: stringResource(R.string.screenshot_settings_press))
                if (conflict) ManagementBody(stringResource(R.string.screenshot_settings_conflict))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(enabled = enabled && candidate != null && !conflict, onClick = {
                        graph.settings.saveTranslationShortcut(action, candidate); recording = null
                    }) { Text(stringResource(R.string.screenshot_settings_apply)) }
                    ManagementButton(onClick = { recording = null }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
            LaunchedEffect(action) { focus.requestFocus() }
        }
    }
}

@Composable private fun TranslationKeySetting(graph: AppGraph) {
    val service = (androidx.compose.ui.platform.LocalContext.current.applicationContext as SpatialWindowHostProvider).translationService ?: return
    val configuration = service.keyConfiguration
    val state by configuration.state.collectAsState()
    val focus = LocalFocusManager.current
    var draft by remember { mutableStateOf<String?>(null) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    var focused by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf(true) }
    LaunchedEffect(configuration) { configuration.load() }
    LaunchedEffect(state.preview) {
        if (draft == null) field = TextFieldValue(state.preview,
            selection = if (focused) TextRange(0, state.preview.length) else TextRange.Zero)
    }
    LaunchedEffect(focused) {
        if (focused && draft == null) field = field.copy(selection = TextRange(0, field.text.length))
    }
    DisposableEffect(configuration) { attached = true; onDispose { attached = false; draft = null; field = TextFieldValue() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(stringResource(R.string.translation_settings_key), Modifier.width(156.dp))
            TextField(value = field, onValueChange = { next ->
                if (next.text.length <= 512) {
                    if (next.text != field.text) { draft = next.text; configuration.clearFailure() }
                    field = next
                }
            }, modifier = Modifier.weight(1f).widthIn(max = 440.dp).testTag("translation-deepseek-key")
                .onFocusChanged { focused = it.isFocused }, singleLine = true, clearable = false,
                enabled = !state.checking, isError = state.failure != null,
                textStyle = ManagementTypography.Body,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            ManagementButton(enabled = !state.checking && !draft.isNullOrBlank(), onClick = {
                val candidate = draft.orEmpty()
                graph.appScope.launch {
                    if (configuration.verifyAndSave(candidate) && attached) {
                        draft = null
                        field = TextFieldValue(configuration.state.value.preview)
                        focus.clearFocus()
                    }
                }
            }) { Text(stringResource(if (state.checking) R.string.translation_settings_key_checking else R.string.translation_settings_key_verify)) }
        }
        if (state.failure != null) ManagementBody(stringResource(R.string.translation_settings_key_error))
    }
}

private fun TranslationAction.translationLabel() = when (this) {
    TranslationAction.SELECTION -> R.string.translation_settings_selection
    TranslationAction.INPUT -> R.string.translation_settings_input
    TranslationAction.OCR -> R.string.translation_settings_ocr
    TranslationAction.SCREENSHOT -> R.string.translation_settings_screenshot
}
