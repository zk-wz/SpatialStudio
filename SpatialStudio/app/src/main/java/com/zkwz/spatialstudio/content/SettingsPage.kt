package com.zkwz.spatialstudio.content

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.WorkspaceHandGestureSettings
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import com.zkwz.spatialstudio.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.windowhost.LinuxInputMethod
import com.zkwz.spatialstudio.windowhost.InputMethodSettings
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.ModelAnimationFrames
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog as BasicAlertDialog
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.content.onboarding.EnvironmentUpdatePrompt
import com.zkwz.spatialstudio.content.onboarding.messageResource
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartResult
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.supervisor.AndroidFilesystem
import com.zkwz.spatialstudio.windowhost.MouseWheelMode
import com.zkwz.spatialstudio.windowhost.TouchpadScrollSpeed
import com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration
import com.zkwz.spatialstudio.windowhost.WorkspaceMode
import kotlinx.coroutines.launch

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
    val transition = updateTransition(selected, label = "settings-section")
    ModelAnimationFrames(transition.isRunning)
    val reducedMotion = preferences.values.desktop.reducedMotion
    transition.AnimatedContent(modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                // The section enum is also the sidebar's top-to-bottom order.
                val direction = if (targetState > initialState) 1 else -1
                (fadeIn(tween(180)) + slideInVertically(tween(180)) { direction * it / 16 }) togetherWith
                    (fadeOut(tween(120)) + slideOutVertically(tween(120)) { -direction * it / 16 })
            }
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
                    SettingsSection.ONBOARDING -> OnboardingSetting(graph, workspace.mode == WorkspaceMode.IMMERSIVE)
                    SettingsSection.FEATURES -> Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        EyeHandControlSetting(graph, workspace.mode == WorkspaceMode.IMMERSIVE)
                        ScreenshotSetting(graph)
                        TranslationSetting(graph)
                    }
                    SettingsSection.KEYBOARD -> KeyboardSetting(graph)
                    SettingsSection.FILES -> FileAccessSetting(graph)
                    SettingsSection.VERSION -> Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        VersionSetting(graph, onOpenAdvanced)
                        ContactSection()
                    }
                }
                preferences.message?.let { ManagementBody(statusText(it)) }
            }
        }
    }
}


@Composable
private fun EyeHandControlSetting(graph: AppGraph, full: Boolean) {
    val preferences by graph.settings.snapshot.collectAsState()
    val gazeSaving by graph.settings.immersiveGazeCursorSaving.collectAsState()
    val handSaving by graph.settings.handProtectionSaving.collectAsState()
    val scrollSaving by graph.settings.dragScrollSaving.collectAsState()
    val values = preferences.values
    val enabled = preferences.ready && preferences.writable
    com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(values.immersiveGazeCursorEnabled,
        values.windowHandProtection, values.windowDragScroll,
        gazeSaving, handSaving, scrollSaving)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.shell_interaction_settings_title))
        if (full) {
            EyeHandOption(stringResource(R.string.shell_gaze_cursor_settings_enabled), values.immersiveGazeCursorEnabled,
                enabled && !gazeSaving, stringResource(R.string.shell_gaze_cursor_settings_help)) { graph.settings.saveImmersiveGazeCursorEnabled(it) }
        }
        EyeHandOption(stringResource(R.string.management_hand_protection), values.windowHandProtection,
            enabled && !handSaving, stringResource(R.string.management_hand_protection_help)) { graph.settings.saveWindowHandProtection(it) }
        EyeHandOption(stringResource(R.string.drag_scroll_settings_enabled), values.windowDragScroll,
            enabled && !scrollSaving, stringResource(R.string.drag_scroll_settings_help)) { graph.settings.saveWindowDragScroll(it) }
    }
}

@Composable
private fun EyeHandOption(label: String, checked: Boolean, enabled: Boolean, help: String, onChange: (Boolean) -> Unit) {
    var helpOpen by remember { mutableStateOf(false) }
    com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(helpOpen)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementBody(label)
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
        WorkspaceIconButton(
            onClick = { helpOpen = true },
            modifier = Modifier.size(36.dp),
            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Transparent,
                contentColor = workspaceComponentColors().labelTertiary),
        ) {
            Icon(painterResource(R.drawable.ic_settings_info), stringResource(R.string.management_mode_help, label),
                modifier = Modifier.size(18.dp))
        }
    }
    if (helpOpen) {
        BasicAlertDialog(onDismissRequest = { helpOpen = false }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(label)
                ManagementBody(help)
                ManagementButton(onClick = { helpOpen = false }) { Text(stringResource(R.string.management_close)) }
            }
        }
    }
}

@Composable
private fun GeneralSetting(graph: AppGraph) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementSectionHeading(stringResource(R.string.workspace_settings_title))
            WorkspaceModeButton(graph, showBothModes = true)
        }
        LanguageSetting(graph)
        FontSizeSetting(graph)
        AndroidSettingsShortcut()
    }
}

@Composable
private fun OnboardingSetting(graph: AppGraph, full: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_onboarding))
        ManagementBody(stringResource(R.string.management_onboarding_help))
        ManagementButton(onClick = { if (full) graph.windowHost.workspace.openOnboarding() else graph.onboarding.reset() }) {
            Text(stringResource(R.string.management_replay_onboarding))
        }
        ManagementBody(stringResource(if (full) R.string.management_replay_full_onboarding_help else R.string.management_replay_onboarding_help))
    }
}

@Composable
private fun AndroidSettingsShortcut() {
    val context = LocalContext.current
    var openFailed by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_system_settings))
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
        SettingOptions {
            if (full) for (visible in listOf(true, false)) {
                ManagementButton(enabled = preferences.ready && preferences.writable && !saving,
                    tone = if (preferences.values.immersiveKeyboardEntryVisible == visible) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { graph.settings.saveImmersiveKeyboardEntryVisible(visible) }) {
                    Text(stringResource(if (visible) R.string.management_keyboard_show else R.string.management_keyboard_entry_off))
                }
            } else for (mode in listOf(LinuxKeyboardMode.STANDARD, LinuxKeyboardMode.FULL, LinuxKeyboardMode.BUILTIN, LinuxKeyboardMode.HIDDEN)) {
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
        }
        Spacer(Modifier.height(12.dp))
        InputMethodSetting(graph, preferences, saving)
        Spacer(Modifier.height(12.dp))
        ManagementSectionHeading(stringResource(R.string.management_mouse_wheel_mode))
        SettingOptions {
            for (mode in MouseWheelMode.entries) {
                val selected = preferences.values.mouseWheelMode == mode
                ManagementButton(enabled = preferences.ready && preferences.writable,
                    tone = if (selected) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { if (!selected) graph.settings.saveMouseWheelMode(mode) }) {
                    Text(stringResource(if (mode == MouseWheelMode.WINDOWS) R.string.management_wheel_windows else R.string.management_wheel_mac))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        TouchpadSetting(graph, preferences)
        Spacer(Modifier.height(12.dp))
        MicrophoneSetting(graph)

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
        SettingOptions {
            if (!full) ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.SYSTEM, full),
                tone = if (selected == LinuxInputMethod.SYSTEM) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { graph.settings.saveLinuxInputMethod(LinuxInputMethod.SYSTEM) }) {
                Text(stringResource(R.string.management_input_system))
            }
            for (method in if (full) listOf(InputMethodSettings.pinyin) else methods) {
                val name = if (method.id == InputMethodSettings.DEFAULT_BUILTIN) stringResource(R.string.management_input_pinyin) else method.name
                ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.BUILTIN, full),
                    tone = if (selected == LinuxInputMethod.BUILTIN && builtinId == method.id) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { if (full) graph.windowHost.workspace.selectImmersiveInputMethod(LinuxInputMethod.BUILTIN, method.id)
                        else graph.settings.saveLinuxInputMethod(LinuxInputMethod.BUILTIN, method.id) }) {
                    Text(stringResource(R.string.management_input_builtin, name))
                }
            }
            ManagementButton(enabled = enabled && InputMethodSettings.isAllowed(values.linuxKeyboardMode, LinuxInputMethod.ENGLISH, full),
                tone = if (selected == LinuxInputMethod.ENGLISH) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                onClick = { if (full) graph.windowHost.workspace.selectImmersiveInputMethod(LinuxInputMethod.ENGLISH)
                    else graph.settings.saveLinuxInputMethod(LinuxInputMethod.ENGLISH) }) {
                Text(stringResource(R.string.management_input_english))
            }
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
    val restartRequired by graph.settings.fontRestartRequired.collectAsState()
    val enabled = preferences.ready && preferences.writable && !saving && !restartState.running
    val saved = preferences.values.linuxFontSize
    com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(saved, saving, restartRequired, restartState)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_font_size))
        ManagementBody(stringResource(R.string.management_font_help))
        SettingOptions {
            for (size in listOf(GuestFontSize.LARGE, GuestFontSize.MEDIUM, GuestFontSize.SMALL)) {
                val label = when (size) {
                    GuestFontSize.LARGE -> R.string.management_font_large
                    GuestFontSize.MEDIUM -> R.string.management_font_medium
                    GuestFontSize.SMALL -> R.string.management_font_small
                }
                ManagementButton(
                    modifier = Modifier.sizeIn(minWidth = 136.dp, minHeight = 48.dp).semantics { selected = size == saved },
                    enabled = enabled,
                    tone = if (size == saved) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { if (size != saved) graph.settings.saveLinuxFontSize(size) },
                ) { Text(stringResource(label, size.percent)) }
            }
        }
        if (restartRequired) {
            Spacer(Modifier.height(4.dp))
            ManagementButton(enabled = enabled, onClick = restart::request) { Text(stringResource(R.string.management_restart)) }
            ManagementBody(stringResource(R.string.management_restart_help))
            if (restartState.phase == ApplicationRestartPhase.FAILED) {
                ManagementBody(restartMessage(restartState.result))
            }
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
private fun MicrophoneSetting(graph: AppGraph) {
    val context = LocalContext.current
    val granted by graph.microphone.granted.collectAsState()
    var openFailed by remember { mutableStateOf(false) }
    val request = rememberMicrophoneRequest(graph.microphone)
    fun manage() {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", context.packageName, null))
        openFailed = listOf(details, Intent(Settings.ACTION_SETTINGS)).none { intent ->
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_microphone))
        ManagementBody(stringResource(R.string.management_microphone_help))
        ManagementBody(stringResource(R.string.management_status_prefix) +
            stringResource(if (granted) R.string.management_granted else R.string.management_not_granted))
        SettingOptions {
            if (!granted) ManagementButton(onClick = { if (!request()) manage() }) {
                Text(stringResource(R.string.management_allow_access))
            }
            ManagementButton(onClick = ::manage) { Text(stringResource(R.string.management_manage_access)) }
        }
        if (openFailed) ManagementBody(stringResource(R.string.management_subprocess_limit_open_failed))
    }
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
        RuntimeUpdateSetting(graph)
        Spacer(Modifier.height(16.dp))
        ManagementButton(onClick = onOpenAdvanced) { Text(stringResource(R.string.management_advanced)) }
    }
}

@Composable
private fun RuntimeUpdateSetting(graph: AppGraph) {
    val workflow = graph.tools.rootfsInstall
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(state.phase, state.update)
    if (state.update == null) return
    state.availableUpdate?.let { update ->
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ManagementButton(onClick = { workflow.prepareExisting() }) {
                Text(stringResource(R.string.management_runtime_update))
            }
            ManagementBody("${update.source} → ${update.target}")
        }
    }
    if (state.phase == RootfsInstallPhase.PREPARE_FAILED || state.phase == RootfsInstallPhase.REFRESH_FAILED) {
        ManagementBody(stringResource(state.issue?.messageResource ?: R.string.management_home_runtime_failed))
        ManagementButton(onClick = {
            if (state.phase == RootfsInstallPhase.REFRESH_FAILED) workflow.retryRefresh() else workflow.prepareExisting()
        }) { Text(stringResource(R.string.onboarding_retry)) }
    }
    EnvironmentUpdatePrompt(workflow, state, dialog = { dismiss, content -> BasicAlertDialog(dismiss, content) })
}

@Composable
private fun ContactSection() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_contact_title))
        ManagementBody(stringResource(R.string.management_contact_help))
        ContactGroup(
            stringResource(R.string.management_contact_email),
            stringResource(R.string.management_contact_email_address),
            stringResource(R.string.management_contact_email_outlook),
        )
        ContactGroup(stringResource(R.string.management_contact_github), stringResource(R.string.management_contact_repository))
    }
}

@Composable
private fun ContactGroup(label: String, vararg addresses: String) {
    val context = LocalContext.current
    val snackbar = LocalWorkspaceSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.management_contact_copied)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ManagementSubheading(label)
        for (address in addresses) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ManagementBody(address, Modifier.weight(1f))
                ManagementButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, address))
                    scope.launch { snackbar.show(copied, duration = WorkspaceSnackbarDuration.custom(1500)) }
                }) {
                    Text(stringResource(R.string.management_contact_copy))
                }
            }
        }
    }
}

@Composable
private fun LanguageSetting(graph: AppGraph) {
    val saving by graph.settings.languageSaving.collectAsState()
    val preferences by graph.settings.snapshot.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.management_language))
        ManagementBody(stringResource(R.string.management_language_help))
        SettingOptions {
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingOptions(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
