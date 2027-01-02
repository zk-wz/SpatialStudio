package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.LocalDisableAlpha
import com.pico.spatial.ui.design.R as SpatialUiR
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.*
import com.zkwz.spatialstudio.windowhost.R as HostR

@Composable
internal fun ShortcutSettings(graph: AppGraph) {
    val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
    val saving by graph.settings.inputShortcutsSaving.collectAsStateWithLifecycle()
    val writable = settings.ready && settings.writable
    val value = settings.values.inputShortcuts
    val defaults = remember { InputShortcuts() }
    val quickInputAllowed = graph.windowHost.quickInputAllowed
    val showNotice = rememberSettingsNotice(durationMs = 3_000L)
    val blockedMessage = stringResource(R.string.quick_input_pico_blocked)
    ModelPresentationFrame(settings.values.screenshot, settings.values.translation, value, saving)
    Column(verticalArrangement = Arrangement.spacedBy(FeatureRowGap)) {
        ManagementSectionHeading(stringResource(R.string.shortcut_features))
        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
            ScreenshotSetting(graph, writable)
            TranslationSetting(graph, writable)
            ShortcutFeature(stringResource(R.string.shortcut_scroll), value.scrollEnabled, writable && !saving,
                onChange = { checked -> graph.settings.saveInputShortcuts { it.copy(scrollEnabled = checked) } },
                onReset = { graph.settings.saveInputShortcuts { it.copy(up = defaults.up, down = defaults.down) } }) { enabled ->
                ShortcutBinding(graph, stringResource(R.string.shortcut_scroll_up), value.up, enabled) { key ->
                    graph.settings.saveInputShortcuts { it.copy(up = key) }
                }
                ShortcutBinding(graph, stringResource(R.string.shortcut_scroll_down), value.down, enabled) { key ->
                    graph.settings.saveInputShortcuts { it.copy(down = key) }
                }
            }
            ShortcutFeature(stringResource(R.string.shortcut_quick_input), quickInputAllowed && value.quickInputEnabled, writable && !saving,
                help = stringResource(R.string.quick_input_example),
                onChange = { checked ->
                    if (checked && !graph.windowHost.quickInputAllowed) showNotice(blockedMessage)
                    else graph.settings.saveInputShortcuts { it.copy(quickInputEnabled = checked) }
                },
                onReset = { graph.settings.saveInputShortcuts { it.copy(prefix = defaults.prefix) } }) { enabled ->
                ShortcutBinding(graph, stringResource(R.string.shortcut_prefix), value.prefix, enabled) { key ->
                    graph.settings.saveInputShortcuts { it.copy(prefix = key) }
                }
                if (value.prefix == null) ManagementBody(stringResource(R.string.quick_input_no_prefix))
                QuickInputRows(graph, value.table, enabled)
            }
        }
    }
}

@Composable
internal fun ShortcutFeature(title: String, checked: Boolean, writable: Boolean, help: String? = null,
    onChange: (Boolean) -> Unit, onReset: () -> Unit, content: @Composable (Boolean) -> Unit) {
    val enabled = writable && checked
    ModelPresentationFrame(checked, writable)
    Column(verticalArrangement = Arrangement.spacedBy(FeatureRowGap)) {
        FeatureRow {
            ManagementSubheading(title)
            WorkspaceSwitch(checked, onChange, enabled = writable, modifier = Modifier.semantics { contentDescription = title })
            if (help != null) SettingsHelpButton(title, help)
            Spacer(Modifier.weight(1f))
            ManagementButton(onClick = onReset, modifier = Modifier.widthIn(min = 112.dp), enabled = enabled,
                tone = ManagementButtonTone.TEXT) {
                ManagementControlText(stringResource(R.string.management_reset_default))
            }
        }
        Column(Modifier.fillMaxWidth().alpha(if (checked) 1f else LocalDisableAlpha.current),
            verticalArrangement = Arrangement.spacedBy(FeatureRowGap)) {
            // The whole group, including labels, fades once. Individual controls still reject input.
            CompositionLocalProvider(LocalDisableAlpha provides if (checked) LocalDisableAlpha.current else 1f) {
                content(enabled)
            }
        }
    }
}

@Composable
internal fun ShortcutBinding(graph: AppGraph, label: String, shortcut: KeyboardShortcut?,
    enabled: Boolean, change: (KeyboardShortcut?) -> Unit) {
    var recording by remember { mutableStateOf(false) }
    FeatureRow(label) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SettingsIconGap)) {
            SettingsValueButton(enabled, Modifier.weight(1f, fill = false).widthIn(min = 72.dp),
                onClick = { recording = true }) {
                Text(shortcut?.let(::keyboardShortcutLabel) ?: stringResource(R.string.screenshot_settings_unassigned),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ClearButton(stringResource(R.string.shortcut_clear, label), enabled && shortcut != null) { change(null) }
        }
    }
    if (recording) {
        ShortcutRecorderDialog(graph, label, shortcut, onApply = { change(it); recording = false },
            onDismiss = { recording = false })
    }
}

@Composable
private fun ClearButton(description: String, enabled: Boolean, clear: () -> Unit) {
    ManagementActionIconButton(painterResource(SpatialUiR.drawable.ic_sui_close_circle_fill), description,
        fromSettings = true, enabled = enabled, onClick = clear)
}

@Composable
internal fun settingsTextFieldColors() = if (workspaceUsesRaster()) {
    val palette = workspaceComponentColors()
    TextFieldDefaults.textFieldColors(textColor = palette.labelPrimary, backgroundColor = palette.fillTertiary,
        focusedColor = palette.fillSecondary, placeholderColor = palette.labelQuaternary, errorColor = palette.error)
} else TextFieldDefaults.textFieldColors()

@Composable
private fun QuickInputRows(graph: AppGraph, saved: QuickInputTable, enabled: Boolean) {
    val draft by graph.settings.quickInputDraft.collectAsStateWithLifecycle()
    val table = draft ?: saved
    ModelPresentationFrame(table)
    val colors = settingsTextFieldColors()
    val raster = workspaceUsesRaster()
    val style = if (raster) ManagementTypography.Body else ManagementTypography.Body.copy(color = Color.Unspecified)
    val placeholderColor = if (raster) ManagementCaption.copy(alpha = 0.55f) else workspaceComponentColors().labelQuaternary
    val codeColumn = Modifier.width(104.dp)
    val codeLabel = stringResource(R.string.quick_input_code)
    val textLabel = stringResource(R.string.quick_input_text)
    val listLabel = stringResource(R.string.quick_input_list)
    FeatureRow {
        FeatureGroupHeading(codeLabel, codeColumn)
        FeatureGroupHeading(stringResource(R.string.quick_input_column), Modifier.weight(1f))
    }
    @Composable
    fun CodeField(value: String, editable: Boolean, change: (String) -> Unit) {
        TextField(value = value, onValueChange = { next ->
            val code = next.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.take(2)
            if (code != value) change(code)
        }, modifier = codeColumn.semantics { contentDescription = codeLabel },
            enabled = editable, singleLine = true, clearable = false,
            placeholder = { Text(stringResource(R.string.quick_input_code_placeholder), color = placeholderColor, fontSize = style.fontSize) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), colors = colors, textStyle = style)
    }
    FeatureRow {
        CodeField(table.listCode, enabled && table.listEnabled) { code ->
            graph.settings.editQuickInput { it.copy(listCode = code) }
        }
        ManagementBody(listLabel, Modifier.weight(1f).alpha(if (table.listEnabled) 1f else LocalDisableAlpha.current))
        WorkspaceSwitch(table.listEnabled, { checked -> graph.settings.editQuickInput { it.copy(listEnabled = checked) } },
            enabled = enabled, modifier = Modifier.semantics { contentDescription = listLabel })
        Spacer(Modifier.width(SettingsIconDiameter))
    }
    table.entries.forEachIndexed { index, entry ->
        fun edit(change: (QuickInputEntry) -> QuickInputEntry) = graph.settings.editQuickInput { rows ->
            rows.copy(entries = rows.entries.toMutableList().also { it[index] = change(it[index]) })
        }
        FeatureRow {
            val editable = enabled && entry.enabled
            CodeField(entry.code, editable) { code -> edit { it.copy(code = code) } }
            TextField(value = entry.text, onValueChange = { value -> edit { it.copy(text = value) } },
                modifier = Modifier.weight(1f).semantics { contentDescription = textLabel },
                enabled = editable, singleLine = false, maxLines = 3, clearable = false,
                placeholder = { Text(stringResource(R.string.quick_input_text_placeholder), color = placeholderColor, fontSize = style.fontSize) },
                colors = colors, textStyle = style)
            val description = stringResource(R.string.quick_input_enable, index + 1)
            WorkspaceSwitch(entry.enabled, { checked -> edit { it.copy(enabled = checked) } },
                enabled = enabled, modifier = Modifier.semantics { contentDescription = description })
            ClearButton(stringResource(R.string.quick_input_delete, index + 1), enabled) {
                graph.settings.editQuickInput { rows ->
                    rows.copy(entries = rows.entries.toMutableList().apply { removeAt(index) }.ifEmpty { listOf(QuickInputEntry()) })
                }
            }
        }
    }
    ManagementButton(enabled = enabled, onClick = { graph.settings.editQuickInput { it.copy(entries = it.entries + QuickInputEntry()) } }) {
        Icon(painterResource(HostR.drawable.ic_environment_plus), null, Modifier.size(SettingsGlyphSize))
        Spacer(Modifier.width(8.dp))
        ManagementControlText(stringResource(R.string.quick_input_add))
    }
}
