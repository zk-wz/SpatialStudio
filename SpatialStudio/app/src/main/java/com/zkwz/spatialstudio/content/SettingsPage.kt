package com.zkwz.spatialstudio.content

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.WorkspaceHandGestureSettings
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import com.zkwz.spatialstudio.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.windowhost.LinuxInputMethod
import com.zkwz.spatialstudio.windowhost.InputMethodSettings
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog as BasicAlertDialog
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.content.tools.ApplicationRestartPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartResult
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.supervisor.AndroidFilesystem
import com.zkwz.spatialstudio.windowhost.TouchpadScrollSpeed
import com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode
import com.zkwz.spatialstudio.windowhost.WorkspaceMode

enum class SettingsSection(val iconResource: Int, val labelResource: Int) {
    GENERAL(R.drawable.ic_settings_language, R.string.management_general),
    ONBOARDING(R.drawable.ic_settings_guide, R.string.management_onboarding),
    FEATURES(R.drawable.ic_settings_features, R.string.management_features),
    KEYBOARD(R.drawable.ic_settings_input, R.string.management_input),
    FILES(R.drawable.ic_settings_files, R.string.management_files),
    VERSION(R.drawable.ic_settings_version, R.string.management_about)
}

/** Settings uses exactly the same compact panel as App Center. */
@Composable
fun SettingsNavigationPanel(selected: SettingsSection,
    scrollState: ScrollState = rememberScrollState(), onSelect: (SettingsSection) -> Unit) {
    ManagementNavigationPanel(SettingsSection.entries, selected, onSelect,
        icon = { it.iconResource }, label = { stringResource(it.labelResource) }, scrollState = scrollState)
}

/** The heading and back action are shared by the Settings tab and the independent window. */
@Composable
internal fun SettingsPageHeading(navigator: SettingsNavigator) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (navigator.route.advanced) {
            WorkspaceIconButton(onClick = { navigator.back() }, modifier = Modifier.size(42.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Transparent,
                    contentColor = workspaceComponentColors().labelPrimary)) {
                Icon(painterResource(R.drawable.management_back), stringResource(R.string.management_back_about),
                    modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        ManagementPageHeading(stringResource(if (navigator.route.advanced) R.string.management_advanced else R.string.management_settings))
    }
}

/** Settings content shared by the Shared Space tab and the Full Space window. */
@Composable
internal fun SettingsPage(graph: AppGraph, navigator: SettingsNavigator) {
    ManagementPageTransition(true.takeIf { navigator.route.advanced }, label = "settings-advanced-page") { advanced ->
        if (advanced == true) AdvancedPage()
        else SettingsSectionContent(graph, navigator.route.section, navigator.gestureEntryRevision, navigator::openAdvanced)
    }
}

@Composable
private fun SettingsSectionContent(graph: AppGraph, selected: SettingsSection, gestureEntryRevision:Int, onOpenAdvanced: () -> Unit) {
    val preferences by graph.settings.snapshot.collectAsState()
    val workspace by graph.windowHost.workspace.state.collectAsState()
    AnimatedContent(targetState = selected, modifier = Modifier.fillMaxSize(), label = "settings-section",
        transitionSpec = {
            (fadeIn(tween(180)) + slideInHorizontally(tween(180)) { it / 20 }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { -it / 20 })
        }) { section ->
        key(section) {
            val contentScroll = rememberScrollState()
            LaunchedEffect(section,gestureEntryRevision) {
                // The recording controls are the first section of Input. A repeated shortcut
                // must also bring an already-open, scrolled Settings window back to them.
                if(section==SettingsSection.KEYBOARD && gestureEntryRevision>0)contentScroll.scrollTo(0)
            }
            Column(Modifier.fillMaxSize().workspaceScrollMotion(contentScroll).managementScrollbar(contentScroll).verticalScroll(contentScroll).padding(end = 12.dp)) {
                when (section) {
                    SettingsSection.GENERAL -> GeneralSetting(graph)
                    SettingsSection.ONBOARDING -> OnboardingSetting(graph)
                    SettingsSection.FEATURES -> Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (workspace.mode == WorkspaceMode.IMMERSIVE) {
                            GazeCursorSetting(graph)
                            DesktopSetting(graph)
                        }
                        DragScrollSetting(graph)
                        ScreenshotSetting(graph)
                        TranslationSetting(graph)
                    }
                    SettingsSection.KEYBOARD -> KeyboardSetting(graph)
                    SettingsSection.FILES -> FileAccessSetting(graph)
                    SettingsSection.VERSION -> VersionSetting(graph, onOpenAdvanced)
                }
                preferences.message?.let { ManagementBody(statusText(it)) }
            }
        }
    }
}


@Composable
private fun GazeCursorSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.immersiveGazeCursorSaving.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ManagementSectionHeading(stringResource(R.string.shell_interaction_settings_title))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(stringResource(R.string.shell_gaze_cursor_settings_enabled))
            Switch(checked = preferences.values.immersiveGazeCursorEnabled,
                enabled = preferences.ready && preferences.writable && !saving,
                onCheckedChange = { graph.settings.saveImmersiveGazeCursorEnabled(it) })
        }
        ManagementBody(stringResource(R.string.shell_gaze_cursor_settings_description))
    }
}

@Composable
private fun DragScrollSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.dragScrollSaving.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ManagementSectionHeading(stringResource(R.string.drag_scroll_settings_title))
        val enabled = preferences.ready && preferences.writable && !saving
        DragScrollOption(stringResource(R.string.drag_scroll_settings_enabled), preferences.values.windowDragScroll, enabled) {
            graph.settings.saveWindowDragScroll(it)
        }
        DragScrollOption(stringResource(R.string.drag_scroll_settings_default), preferences.values.windowDragScrollDefaultEnabled,
            enabled && preferences.values.windowDragScroll) { graph.settings.saveWindowDragScrollDefaultEnabled(it) }
        DragScrollOption(stringResource(R.string.drag_scroll_settings_remember), preferences.values.windowDragScrollRememberApplications,
            enabled && preferences.values.windowDragScroll) { graph.settings.saveWindowDragScrollRememberApplications(it) }
        ManagementBody(stringResource(R.string.drag_scroll_settings_description))
    }
}

@Composable
private fun DragScrollOption(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ManagementBody(label)
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

@Composable
private fun GeneralSetting(graph: AppGraph) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        LanguageSetting(graph)
        FontSizeSetting(graph)
        AndroidSettingsShortcut()
    }
}

@Composable
private fun OnboardingSetting(graph: AppGraph) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_onboarding))
        ManagementBody(stringResource(R.string.management_onboarding_help))
        ManagementButton(onClick = { graph.onboarding.reset() }) {
            Text(stringResource(R.string.management_replay_onboarding))
        }
        ManagementBody(stringResource(R.string.management_replay_onboarding_help))
    }
}

@Composable
private fun AndroidSettingsShortcut() {
    val context = LocalContext.current
    var openFailed by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementButton(onClick = {
            val intent = Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            openFailed = try {
                context.startActivity(intent)
                false
            } catch (_: ActivityNotFoundException) {
                true
            } catch (_: SecurityException) {
                true
            }
        }) {
            Text(stringResource(R.string.management_subprocess_limit_open_settings))
        }
        if (openFailed) {
            ManagementBody(stringResource(R.string.management_subprocess_limit_open_failed))
        }
    }
}

@Composable
private fun KeyboardSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.keyboardSaving.collectAsState()
    val unsupported by graph.settings.keyboardUnsupported.collectAsState()
    val workspace by graph.windowHost.workspace.state.collectAsState()
    val full=workspace.usesImmersiveInput
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (full && workspaceUsesRaster()) {
            ManagementSectionHeading(stringResource(com.zkwz.spatialstudio.windowhost.R.string.hand_control_title))
            WorkspaceHandGestureSettings(Modifier.fillMaxWidth(), button = { label, modifier, enabled, tone, action -> WorkspaceManagementAction(label, modifier, enabled, tone, action) },
                subheading = { title, modifier -> ManagementSubheading(title, modifier) }, body = { ManagementBody(it) })
            Spacer(Modifier.height(12.dp))
        }
        ManagementSectionHeading(stringResource(R.string.management_keyboard))
        if(full)for(visible in listOf(true,false)) {
            ManagementButton(enabled = preferences.ready && preferences.writable && !saving,
                tone = if(preferences.values.immersiveKeyboardEntryVisible == visible) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { graph.settings.saveImmersiveKeyboardEntryVisible(visible) }) {
                Text(stringResource(if(visible)R.string.management_keyboard_show else R.string.management_keyboard_entry_off))
            }
        } else for (mode in listOf(LinuxKeyboardMode.STANDARD,LinuxKeyboardMode.FULL,LinuxKeyboardMode.BUILTIN,LinuxKeyboardMode.HIDDEN)) {
            ManagementButton(enabled = preferences.ready && preferences.writable && !saving,
                tone = if (preferences.values.linuxKeyboardMode == mode) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { graph.settings.saveLinuxKeyboardMode(mode) }) {
                Text(stringResource(when (mode) {
                    LinuxKeyboardMode.STANDARD -> R.string.management_keyboard_pico_default
                    LinuxKeyboardMode.FULL -> R.string.management_keyboard_full
                    LinuxKeyboardMode.BUILTIN -> R.string.management_keyboard_builtin
                    LinuxKeyboardMode.HIDDEN -> R.string.management_keyboard_hide
                }))
            }
        }
        Spacer(Modifier.height(12.dp))
        InputMethodSetting(graph, preferences, saving)
        Spacer(Modifier.height(12.dp))
        TouchpadSetting(graph, preferences)
        Spacer(Modifier.height(12.dp))
        val handSaving by graph.settings.handProtectionSaving.collectAsState()
        ManagementSectionHeading(stringResource(R.string.management_protection))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ManagementBody(stringResource(R.string.management_hand_protection))
            Switch(checked = preferences.values.windowHandProtection,
                enabled = preferences.ready && preferences.writable && !handSaving,
                onCheckedChange = { graph.settings.saveWindowHandProtection(it) })
        }
        if (preferences.values.windowHandProtection) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ManagementBody(stringResource(R.string.management_hand_default_locked))
                Switch(checked = preferences.values.windowHandProtectionDefaultLocked,
                    enabled = preferences.ready && preferences.writable && !handSaving,
                    onCheckedChange = { graph.settings.saveWindowHandProtectionDefaultLocked(it) })
            }
        }
    }
    if (unsupported) {
        BasicAlertDialog(onDismissRequest = graph.settings::dismissKeyboardUnsupported) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ManagementBody(stringResource(R.string.management_keyboard_unsupported))
                ManagementButton(onClick = graph.settings::dismissKeyboardUnsupported) { Text(stringResource(R.string.management_close)) }
            }
        }
    }
}

@Composable
private fun InputMethodSetting(graph: AppGraph, preferences: com.zkwz.spatialstudio.settings.SettingsSnapshot, saving: Boolean) {
    val input = graph.compositorHost.chineseInput
    val methods = input?.availableMethods?.collectAsState()?.value ?: listOf(InputMethodSettings.pinyin)
    val values = preferences.values
    val workspace by graph.windowHost.workspace.state.collectAsState()
    val full=workspace.usesImmersiveInput
    val selected=workspace.inputMethod(values.linuxInputMethod)
    val builtinId=workspace.builtinInputMethod(values.linuxBuiltinInputMethod)
    val enabled = preferences.ready && preferences.writable && !saving
    LaunchedEffect(input) { input?.refreshMethods() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_input_method))
        if(!full)ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.SYSTEM, full),
            tone = if (selected == LinuxInputMethod.SYSTEM) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
            onClick = { graph.settings.saveLinuxInputMethod(LinuxInputMethod.SYSTEM) }) {
            Text(stringResource(R.string.management_input_system))
        }
        for (method in if(full)listOf(InputMethodSettings.pinyin)else methods) {
            val name = if (method.id == InputMethodSettings.DEFAULT_BUILTIN) stringResource(R.string.management_input_pinyin) else method.name
            ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.BUILTIN, full),
                tone = if (selected == LinuxInputMethod.BUILTIN && builtinId == method.id) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { if(full)graph.windowHost.workspace.selectImmersiveInputMethod(LinuxInputMethod.BUILTIN, method.id)
                    else graph.settings.saveLinuxInputMethod(LinuxInputMethod.BUILTIN, method.id) }) {
                Text(stringResource(R.string.management_input_builtin, name))
            }
        }
        ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.ENGLISH, full),
            tone = if (selected == LinuxInputMethod.ENGLISH) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
            onClick = { if(full)graph.windowHost.workspace.selectImmersiveInputMethod(LinuxInputMethod.ENGLISH)
                else graph.settings.saveLinuxInputMethod(LinuxInputMethod.ENGLISH) }) {
            Text(stringResource(R.string.management_input_english))
        }
        if (!full && values.linuxKeyboardMode == LinuxKeyboardMode.FULL) ManagementBody(stringResource(R.string.management_input_full_help))
        if (selected == LinuxInputMethod.BUILTIN) {
            val scaleSaving by graph.settings.inputScaleSaving.collectAsState()
            ManagementSubheading(stringResource(R.string.management_input_size_title))
            PercentageAdjustment(values.linuxInputMethodScalePercent, 50, 200, 100,
                enabled && !scaleSaving, stringResource(R.string.management_input_smaller), stringResource(R.string.management_input_larger)) {
                graph.settings.saveLinuxInputMethodScalePercent(it)
            }
            ManagementBody(stringResource(R.string.management_input_toggle_tip))
        }
    }
}

@Composable
private fun TouchpadSetting(graph: AppGraph, preferences: com.zkwz.spatialstudio.settings.SettingsSnapshot) {
    val saving by graph.settings.touchpadSaving.collectAsState()
    ManagementSectionHeading(stringResource(R.string.management_touchpad))
    ManagementSubheading(stringResource(R.string.management_touchpad_scroll))
    PercentageAdjustment(preferences.values.linuxTouchpadScrollPercent, TouchpadScrollSpeed.MIN, TouchpadScrollSpeed.MAX,
        TouchpadScrollSpeed.DEFAULT, preferences.ready && preferences.writable && !saving,
        stringResource(R.string.management_scroll_slower), stringResource(R.string.management_scroll_faster)) {
        graph.settings.saveLinuxTouchpadScrollPercent(it)
    }
}

@Composable
private fun PercentageAdjustment(value: Int, minimum: Int, maximum: Int, default: Int, enabled: Boolean,
    decrease: String, increase: String, save: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        ManagementButton(enabled = enabled && value > minimum, onClick = { save((value - 10).coerceAtLeast(minimum)) }) { Text(decrease) }
        ManagementSubheading(stringResource(R.string.management_scroll_percent, value))
        ManagementButton(enabled = enabled && value < maximum, onClick = { save((value + 10).coerceAtMost(maximum)) }) { Text(increase) }
        ManagementButton(enabled = enabled && value != default, onClick = { save(default) }) { Text(stringResource(R.string.management_reset_default)) }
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
        ManagementSectionHeading(stringResource(R.string.management_font_size))
        ManagementBody(stringResource(R.string.management_font_help))
        Spacer(Modifier.height(4.dp))
        Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (size in GuestFontSize.entries.reversed()) {
                ManagementButton(enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    tone = if (preferences.values.linuxFontSize == size) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { if (preferences.values.linuxFontSize != size) graph.settings.saveLinuxFontSize(size) }) {
                    Text("${stringResource(when (size) { GuestFontSize.SMALL -> R.string.management_size_small; GuestFontSize.MEDIUM -> R.string.management_size_medium; GuestFontSize.LARGE -> R.string.management_size_large })} · ${size.percent}%" + if (preferences.values.linuxFontSize == size) stringResource(R.string.management_current) else "")
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        ManagementButton(enabled = enabled, onClick = restart::request) { Text(stringResource(R.string.management_restart)) }
        ManagementBody(stringResource(R.string.management_restart_help))
        if (restartState.phase == ApplicationRestartPhase.FAILED) {
            ManagementBody(restartMessage(restartState.result))
        }
    }
    if (restartState.phase == ApplicationRestartPhase.CONFIRMATION || restartState.running) {
        BasicAlertDialog(onDismissRequest = { if (!restartState.running) restart.cancel(restartState.request) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(if (restartState.running) stringResource(R.string.management_restarting) else stringResource(R.string.management_restart_title))
                if (!restartState.running) {
                    ManagementBody(stringResource(R.string.management_restart_warning))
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
        ManagementSectionHeading(stringResource(R.string.management_file_access))
        ManagementBody(stringResource(R.string.management_file_help))
        ManagementBody(stringResource(R.string.management_status_prefix) + if (access.granted) stringResource(R.string.management_granted) else stringResource(R.string.management_not_granted))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ManagementButton(onClick = graph.fileAccess::requestAccess) {
                Text(if (access.granted) stringResource(R.string.management_manage_access) else stringResource(R.string.management_allow_access))
            }
            ManagementButton(onClick = graph.fileAccess::refresh) { Text(stringResource(R.string.management_refresh_status)) }
        }
        if (access.granted) {
            Spacer(Modifier.height(8.dp))
            ManagementSubheading(stringResource(R.string.management_file_locations))
            ManagementBody(stringResource(R.string.management_file_paths_help))
            ManagementBody(stringResource(R.string.management_shared_path, AndroidFilesystem.SHARED))
            ManagementBody(stringResource(R.string.management_root_path, AndroidFilesystem.ROOT))
            ManagementBody(stringResource(R.string.management_external_path, AndroidFilesystem.ROOT))
            Spacer(Modifier.height(16.dp))
            ResourceCacheSetting(graph)
        }
        access.message?.let { ManagementBody(statusText(it)) }
    }
}

@Composable
private fun VersionSetting(graph: AppGraph, onOpenAdvanced: () -> Unit) {
    val store by graph.catalog.store.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_version_title))
        ManagementBody(stringResource(R.string.management_version_help))
        Spacer(Modifier.height(8.dp))
        ManagementBody(stringResource(R.string.management_app_version, BuildConfig.VERSION_NAME))
        ManagementBody(stringResource(R.string.management_center_version, store.catalogVersion.ifBlank { "—" }))
        Spacer(Modifier.height(16.dp))
        ManagementButton(onClick = onOpenAdvanced) { Text(stringResource(R.string.management_advanced)) }
    }
}

@Composable
private fun LanguageSetting(graph: AppGraph) {
    val saving by graph.settings.languageSaving.collectAsState()
    val preferences by graph.settings.snapshot.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_language))
        ManagementBody(stringResource(R.string.management_language_help))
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
    }
}
