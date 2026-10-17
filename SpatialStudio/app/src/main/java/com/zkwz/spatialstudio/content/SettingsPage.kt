package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.content.store.StoreCaption
import com.zkwz.spatialstudio.content.tools.ApplicationRestartPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartResult
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.supervisor.AndroidFilesystem

enum class SettingsSection(val groupResource: Int, val labelResource: Int) {
    LANGUAGE(R.string.management_general, R.string.management_language),
    INTERFACE(R.string.management_general, R.string.management_font_size),
    ONBOARDING(R.string.management_general, R.string.management_onboarding),
    KEYBOARD(R.string.management_general, R.string.management_keyboard),
    FILES(R.string.management_files, R.string.management_file_access),
    VERSION(R.string.management_about, R.string.management_version_title)
}

/** Management preferences and device file access. */
@Composable
fun SettingsPage(graph: AppGraph, selected: SettingsSection, onSelect: (SettingsSection) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SegmentControl {
            for (section in SettingsSection.entries) {
                SegmentItem(
                    selected = selected == section,
                    onClick = { onSelect(section) },
                    title = { Text(stringResource(section.labelResource)) },
                    colors = SegmentControlDefaults.colors(
                        PicoTheme.colorScheme.fillTertiary,
                        PicoTheme.colorScheme.labelSecondary,
                        PicoTheme.colorScheme.fillPrimary,
                        PicoTheme.colorScheme.labelPrimaryLight,
                    ),
                )
            }
        }
        key(selected) {
            val contentScroll = rememberScrollState()
            Column(Modifier.weight(1f).fillMaxSize().managementScrollbar(contentScroll).verticalScroll(contentScroll).padding(end = 12.dp)) {
                when (selected) {
                    SettingsSection.LANGUAGE -> LanguageSetting(graph)
                    SettingsSection.INTERFACE -> FontSizeSetting(graph)
                    SettingsSection.ONBOARDING -> OnboardingSetting(graph)
                    SettingsSection.KEYBOARD -> KeyboardSetting(graph)
                    SettingsSection.FILES -> FileAccessSetting(graph)
                    SettingsSection.VERSION -> VersionSetting(graph)
                }
            }
        }
    }
}


@Composable
private fun OnboardingSetting(graph: AppGraph) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.management_onboarding), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_onboarding_help), fontSize = 16.sp, color = StoreCaption)
        ManagementButton(onClick = { graph.onboarding.reset() }) {
            Text(stringResource(R.string.management_replay_onboarding), fontSize = 16.sp)
        }
        Text(stringResource(R.string.management_replay_onboarding_help), fontSize = 14.sp, color = StoreCaption)
    }
}

@Composable
private fun KeyboardSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.keyboardSaving.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.management_keyboard), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_keyboard_help), fontSize = 16.sp, color = StoreCaption)
        for (show in listOf(true, false)) {
            ManagementButton(enabled = preferences.ready && preferences.writable && !saving,
                tone = if (preferences.values.linuxSoftKeyboardOnClick == show) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { graph.settings.saveLinuxSoftKeyboardOnClick(show) }) {
                Text(stringResource(if (show) R.string.management_keyboard_show else R.string.management_keyboard_hide))
            }
        }
        preferences.message?.let { Text(statusText(it), fontSize = 14.sp, color = StoreCaption) }
    }
}

@Composable
private fun FontSizeSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.fontSaving.collectAsState()
    val restart = graph.storeController.applicationRestart
    val restartState by restart.snapshot.collectAsState()
    val enabled = preferences.ready && preferences.writable && !saving && !restartState.running
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.management_font_size), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_font_help), fontSize = 16.sp, color = StoreCaption)
        Spacer(Modifier.height(4.dp))
        Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (size in GuestFontSize.entries.reversed()) {
                ManagementButton(enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    tone = if (preferences.values.linuxFontSize == size) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { graph.settings.saveLinuxFontSize(size) }) {
                    Text("${stringResource(when (size) { GuestFontSize.SMALL -> R.string.management_size_small; GuestFontSize.MEDIUM -> R.string.management_size_medium; GuestFontSize.LARGE -> R.string.management_size_large })} · ${size.percent}%" + if (preferences.values.linuxFontSize == size) stringResource(R.string.management_current) else "")
                }
            }
        }
        Text(stringResource(R.string.management_font_restart_help), fontSize = 15.sp, color = StoreCaption)
        Spacer(Modifier.height(4.dp))
        ManagementButton(enabled = enabled, onClick = restart::request) { Text(stringResource(R.string.management_restart)) }
        Text(stringResource(R.string.management_restart_help), fontSize = 14.sp, color = StoreCaption)
        preferences.message?.let { Text(statusText(it), fontSize = 14.sp, color = StoreCaption) }
        if (restartState.phase == ApplicationRestartPhase.FAILED) {
            Text(restartMessage(restartState.result), fontSize = 14.sp, color = StoreCaption)
        }
    }
    if (restartState.phase == ApplicationRestartPhase.CONFIRMATION || restartState.running) {
        BasicAlertDialog(onDismissRequest = { if (!restartState.running) restart.cancel(restartState.request) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (restartState.running) stringResource(R.string.management_restarting) else stringResource(R.string.management_restart_title), fontSize = 20.sp)
                if (!restartState.running) {
                    Text(stringResource(R.string.management_restart_warning), fontSize = 15.sp)
                    ManagementButton(onClick = { restart.confirmSaved(restartState.request) }) { Text(stringResource(R.string.management_restart_confirm)) }
                    ManagementButton(onClick = { restart.cancel(restartState.request) }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun restartMessage(result: ApplicationRestartResult?): String = when (result) {
    ApplicationRestartResult.BUSY -> stringResource(R.string.management_busy)
    ApplicationRestartResult.SETTINGS_NOT_SAVED -> stringResource(R.string.management_settings_unsaved)
    ApplicationRestartResult.STOP_UNCONFIRMED -> stringResource(R.string.management_stop_unconfirmed)
    else -> stringResource(R.string.management_restart_failed)
}

@Composable
private fun FileAccessSetting(graph: AppGraph) {
    val access by graph.fileAccess.snapshot.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.management_file_access), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_file_help), fontSize = 16.sp, color = StoreCaption)
        Text(stringResource(R.string.management_status_prefix) + if (access.granted) stringResource(R.string.management_granted) else stringResource(R.string.management_not_granted), fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ManagementButton(onClick = graph.fileAccess::requestAccess) {
                Text(if (access.granted) stringResource(R.string.management_manage_access) else stringResource(R.string.management_allow_access))
            }
            ManagementButton(onClick = graph.fileAccess::refresh) { Text(stringResource(R.string.management_refresh_status)) }
        }
        if (access.granted) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.management_file_locations), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.management_file_paths_help), fontSize = 15.sp, color = StoreCaption)
            Text(stringResource(R.string.management_shared_path, AndroidFilesystem.SHARED), fontSize = 15.sp)
            Text(stringResource(R.string.management_root_path, AndroidFilesystem.ROOT), fontSize = 15.sp)
            Text(stringResource(R.string.management_external_path, AndroidFilesystem.ROOT), fontSize = 15.sp)
        }
        access.message?.let { Text(statusText(it), fontSize = 14.sp, color = StoreCaption) }
    }
}

@Composable
private fun VersionSetting(graph: AppGraph) {
    val store by graph.catalog.store.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.management_version_title), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_version_help), fontSize = 16.sp, color = StoreCaption)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.management_app_version, BuildConfig.VERSION_NAME), fontSize = 16.sp)
        Text(stringResource(R.string.management_center_version, store.clientVersion.ifBlank { "—" }), fontSize = 16.sp)
    }
}

@Composable
private fun LanguageSetting(graph: AppGraph) {
    val saving by graph.settings.languageSaving.collectAsState()
    val preferences by graph.settings.snapshot.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.management_language), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.management_language_help), fontSize = 16.sp, color = StoreCaption)
        for (language in listOf(null, com.zkwz.spatialstudio.settings.DisplayLanguage.CHINESE,
            com.zkwz.spatialstudio.settings.DisplayLanguage.ENGLISH)) {
            ManagementButton(enabled = preferences.ready && preferences.writable && !saving,
                tone = if (preferences.values.displayLanguage == language) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { graph.settings.saveDisplayLanguage(language) }) {
                Text(when (language) {
                    null -> stringResource(R.string.management_follow_system)
                    com.zkwz.spatialstudio.settings.DisplayLanguage.CHINESE -> "中文"
                    com.zkwz.spatialstudio.settings.DisplayLanguage.ENGLISH -> "English"
                })
            }
        }
        preferences.message?.let { Text(statusText(it), fontSize = 14.sp, color = StoreCaption) }
    }
}
