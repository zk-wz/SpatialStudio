package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import android.view.KeyEvent
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.AnnotatedString
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog as BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.translation.*
import com.zkwz.spatialstudio.windowhost.*

@Composable
internal fun TranslationSetting(graph: AppGraph) {
    val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
    val saving by graph.settings.translationSaving.collectAsStateWithLifecycle()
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
            TranslationDefaultLanguages(graph, value, enabled)
            ManagementSubheading(stringResource(R.string.translation_settings_shortcuts))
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
                if (provider == TranslationProvider.DEEPSEEK) {
                    AnimatedVisibility(provider in value.providers,
                        enter = expandVertically(tween(220)) + fadeIn(tween(140)),
                        exit = shrinkVertically(tween(220)) + fadeOut(tween(140))) {
                        TranslationKeySetting(graph, settings.ready && settings.writable)
                    }
                }
            }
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

@Composable private fun TranslationDefaultLanguages(graph: AppGraph, value: TranslationPreferences, enabled: Boolean) {
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    fun label(language: TranslationLanguage, source: Boolean): String =
        if (language == TranslationLanguage.AUTO && !source) if (chinese) "自动选择" else "Automatic" else language.displayName(chinese)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (source in listOf(true, false)) {
            var picking by remember(source) { mutableStateOf(false) }
            ManagementBody(stringResource(if (source) R.string.translation_settings_source else R.string.translation_settings_target))
            Box {
                ManagementButton(enabled = enabled, modifier = Modifier.testTag(if (source) "translation-default-source" else "translation-default-target"), onClick = { picking = !picking }) {
                    Text(label(if (source) value.defaultSource else value.defaultTarget, source))
                    Text(" ▾")
                }
                TranslationLanguageDropdown(picking, source, { picking = false }) { language ->
                    graph.settings.saveTranslationDefaults(if (source) language else value.defaultSource, if (source) value.defaultTarget else language)
                }
            }
        }
    }
}

@Composable private fun TranslationKeySetting(graph: AppGraph, editable: Boolean) {
    val service = (androidx.compose.ui.platform.LocalContext.current.applicationContext as SpatialWindowHostProvider).translationService ?: return
    val configuration = service.keyConfiguration
    val state by configuration.state.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf<String?>(null) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    var focused by remember { mutableStateOf(false) }
    val mask = remember {
        VisualTransformation { text ->
            val obscured = if (text.length <= 8) "*".repeat(text.length)
                else text.text.take(4) + "*".repeat(text.length - 8) + text.text.takeLast(4)
            TransformedText(AnnotatedString(obscured), OffsetMapping.Identity)
        }
    }
    LaunchedEffect(configuration) { configuration.load() }
    LaunchedEffect(state.preview) {
        if (draft == null) field = TextFieldValue(state.preview,
            selection = if (focused) TextRange(0, state.preview.length) else TextRange.Zero)
    }
    LaunchedEffect(focused) {
        if (focused && draft == null) field = field.copy(selection = TextRange(0, field.text.length))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(stringResource(R.string.translation_settings_key), Modifier.width(156.dp))
            TextField(value = field, onValueChange = { next ->
                if (next.text == field.text) field = next
                else {
                    val replacingPreview = draft == null
                    val prefix = if (replacingPreview) field.text.take(field.selection.min) else ""
                    val suffix = if (replacingPreview) field.text.drop(field.selection.max) else ""
                    val candidate = if (replacingPreview && next.text.startsWith(prefix) && next.text.endsWith(suffix) && next.text.length >= prefix.length + suffix.length)
                        next.text.substring(prefix.length, next.text.length - suffix.length) else next.text
                    if (candidate.length <= TranslationKeyConfiguration.MAX_LENGTH) {
                        draft = candidate
                        field = if (replacingPreview) TextFieldValue(candidate, TextRange(candidate.length)) else next
                        configuration.clearFailure()
                        // Application ownership: hiding the service row never cancels persistence.
                        configuration.saveAsync(candidate, graph.appScope)
                    }
                }
            }, modifier = Modifier.weight(1f).widthIn(max = 440.dp).testTag("translation-deepseek-key")
                .onFocusChanged { focused = it.isFocused }, singleLine = true, clearable = false,
                enabled = editable, isError = state.failure != null,
                visualTransformation = if (draft == null) VisualTransformation.None else mask,
                textStyle = ManagementTypography.Body,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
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
