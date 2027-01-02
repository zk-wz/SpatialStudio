package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.AnnotatedString
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.windows.rememberSpatialPopupPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import com.pico.spatial.ui.design.TextField
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.translation.*
import com.zkwz.spatialstudio.windowhost.*

@Composable
internal fun TranslationSetting(graph: AppGraph, writable: Boolean) {
    val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
    val saving by graph.settings.translationSaving.collectAsStateWithLifecycle()
    val value = settings.values.translation
    ShortcutFeature(stringResource(R.string.translation_settings_title), value.enabled, writable && !saving,
        onChange = { graph.settings.saveTranslationEnabled(it) },
        onReset = { graph.settings.resetTranslationShortcuts() }) { enabled ->
        TranslationAction.entries.forEach { action ->
            ShortcutBinding(graph, stringResource(action.translationLabel()),
                value.binding(action)?.let(KeyboardShortcut::parse), enabled) {
                graph.settings.saveTranslationShortcut(action, it)
            }
        }
        FeatureGroupHeading(stringResource(R.string.translation_settings_languages))
        TranslationDefaultLanguages(graph, value, enabled)
        FeatureGroupHeading(stringResource(R.string.translation_settings_services))
        TranslationProvider.entries.forEach { provider ->
            FeatureRow(provider.title) {
                Switch(checked = provider in value.providers, enabled = enabled,
                    onCheckedChange = { graph.settings.saveTranslationProvider(provider, it) })
            }
            if (provider == TranslationProvider.DEEPSEEK) {
                AnimatedVisibility(provider in value.providers,
                    enter = expandVertically(tween(220)) + fadeIn(tween(140)),
                    exit = shrinkVertically(tween(220)) + fadeOut(tween(140))) {
                    TranslationKeySetting(graph, writable && value.enabled)
                }
            }
        }
    }
}

@Composable private fun TranslationDefaultLanguages(graph: AppGraph, value: TranslationPreferences, enabled: Boolean) {
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    fun label(language: TranslationLanguage, source: Boolean): String =
        if (language == TranslationLanguage.AUTO && !source) if (chinese) "自动选择" else "Automatic" else language.displayName(chinese)
    for (source in listOf(true, false)) {
        var picking by remember(source) { mutableStateOf(false) }
        val selected = if (source) value.defaultSource else value.defaultTarget
        val tag = if (source) "translation-default-source" else "translation-default-target"
        ModelPresentationFrame(picking, selected, enabled)
        FeatureRow(stringResource(if (source) R.string.translation_settings_source else R.string.translation_settings_target)) {
            Box {
                SettingsValueButton(enabled = enabled, modifier = Modifier.width(200.dp).testTag(tag), onClick = { picking = !picking }) {
                    Text(label(selected, source), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(painterResource(com.zkwz.spatialstudio.windowhost.R.drawable.ic_translation_down), null, Modifier.size(SettingsGlyphSize))
                }
                ManagementLanguageMenu(picking && enabled, selected, { picking = false }, { label(it, source) }) { language ->
                    graph.settings.saveTranslationDefaults(if (source) language else value.defaultSource, if (source) value.defaultTarget else language)
                    picking = false
                }
            }
        }
    }
}

/** Settings owns its language menu appearance; only the spatial popup transport is shared. */
@Composable private fun ManagementLanguageMenu(visible: Boolean, selected: TranslationLanguage,
    onDismiss: () -> Unit, label: (TranslationLanguage) -> String, onSelect: (TranslationLanguage) -> Unit) {
    val raster = workspaceUsesRaster()
    val bounds = Modifier.width(200.dp).height(340.dp)
    WorkspaceAnimatedPopup(visible = visible, onDismiss = onDismiss, modifier = bounds, cornerRadius = 16.dp,
        position = rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.alignEnd(),
            verticalPlacement = VerticalPlacement.below(offset = 4.dp)),
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true,
            clippingEnabled = false, usePlatformDefaultWidth = false), disableMaterialBackground = raster) {
        PicoTheme {
            val scroll = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
            LazyColumn(bounds.then(if (raster) Modifier.workspaceManagementPanelBackground(RoundedCornerShape(16.dp)) else Modifier)
                .padding(8.dp).workspaceScrollMotion(scroll).managementScrollbar(scroll), state = scroll,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(TranslationLanguage.entries, key = { it.code }) { language ->
                    ManagementButton(onClick = { onSelect(language) }, modifier = Modifier.fillMaxWidth()
                        .semantics { this.selected = language == selected },
                        tone = if (language == selected) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY) {
                        Text(label(language), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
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
        FeatureRow(stringResource(R.string.translation_settings_key)) {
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
                textStyle = if (workspaceUsesRaster()) ManagementTypography.Body else ManagementTypography.Body.copy(color = Color.Unspecified),
                colors = settingsTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        }
        if (state.failure != null) ManagementBody(stringResource(R.string.translation_settings_key_error))
    }
}
