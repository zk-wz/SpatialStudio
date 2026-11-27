package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

private sealed interface NavigationFace {
    data class Root(val page: NavigationOperationPage) : NavigationFace
    data class Members(val flow: ShellModeSelection.Flow) : NavigationFace
    data object LeaveManaged : NavigationFace
    val detail get() = this is Members || this == LeaveManaged || this == Root(NavigationOperationPage.EXIT_WORKSPACE)
    val height get() = when {
        detail -> ShellNavigationBar.OperationHeight
        this == Root(NavigationOperationPage.SPACE_MANAGEMENT) -> ShellNavigationBar.OperationHomeHeight
        else -> ShellNavigationBar.OperationSettingsHeight
    }
}

/** One foreground operation surface attached to the navigation root, never a business window. */
@Composable
internal fun ShellNavigationOperation(scene: ImmersiveScene, exitPrompt: WorkspaceExitPrompt) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.OPERATION_KEY, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val selection = scene.modeSelection
    val flow = selection.flow?.takeUnless { it.additive }
    val page = bar.operationPage
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val quickPreferences = remember(provider) { provider.navigationQuickState }
    val quickState by quickPreferences.collectAsStateWithLifecycle(initialValue = NavigationQuickState())
    var leaveManaged by remember(bar.operationOpen, page) { mutableStateOf(false) }
    val spacePage = page == NavigationOperationPage.SPACE_MANAGEMENT
    val face = when {
        spacePage && flow != null -> NavigationFace.Members(flow)
        spacePage && leaveManaged -> NavigationFace.LeaveManaged
        else -> NavigationFace.Root(page)
    }
    val shown = bar.operationOpen || bar.operationProgress > 0f
    val enabled = bar.operationInputEnabled && scene.acceptsInput
    val reducedMotion = provider.desktopPreferences.reducedMotion
    val duration = if (reducedMotion) 100 else 280
    val transition = updateTransition(face, label = "navigation-face")
    val height by transition.animateDp(transitionSpec = { tween(duration, easing = FastOutSlowInEasing) },
        label = "navigation-face-height") { it.height }
    val shade by transition.animateFloat(transitionSpec = { tween(duration) }, label = "navigation-face-shade") {
        if (it.detail) .38f else 0f
    }
    LaunchedEffect(bar.operationOpen, page) {
        if ((!bar.operationOpen || !spacePage) && selection.flow?.additive == false) {
            scene.shell.cancelPreview()
            selection.finish()
        }
    }
    val density = LocalDensity.current
    ModelRasterScope(raster) {
        ModelPresentationFrame(bar.operationProgress, bar.revealProgress, enabled, height, shade, face, transition.isRunning,
            quickState, exitPrompt.enabled, state.revision, selection.selected, scene.shell.result)
        // design-style: transparent-root Only the rounded operation face is visible and hit-tested.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster) {
            minOf(bar.operationProgress, bar.revealProgress)
        }, contentAlignment = Alignment.Center) {
            if (shown) {
                val corner = ShellNavigationBar.OperationCorner
                Box(Modifier.fillMaxWidth().height(height)
                    // Descendant animation/layout can advance without recomposing this outer scope.
                    // Publish the actually measured face every time it grows or shrinks.
                    .onSizeChanged { size ->
                        bar.presentOperationHeight(with(density) { size.height.toDp() })
                        raster.requestFrame()
                    }
                    .clip(RoundedCornerShape(corner))
                    .workspaceClearGlassBackground(corner).background(Color.Black.copy(alpha = shade))) {
                    transition.AnimatedContent(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                        transitionSpec = {
                            val direction = if (targetState.detail) 1 else -1
                            val slide = if (reducedMotion) 0f else .35f
                            // The glass already animates the viewport height. Do not interpolate a second,
                            // independently clipped content height or leave a late raster layout unsubmitted.
                            ((fadeIn(tween(duration)) + slideInHorizontally(tween(duration)) { (it*slide*direction).toInt() }) togetherWith
                                (fadeOut(tween(duration)) + slideOutHorizontally(tween(duration)) { (-it*slide*direction).toInt() })).using(null)
                        }
                    ) { target ->
                        // The outgoing page remains visual only; controls belong to the incoming route.
                        val active = enabled && target == face
                        when (target) {
                            is NavigationFace.Members -> ShellWindowSelectionPage(scene, target.flow,
                                Modifier.fillMaxSize().onGloballyPositioned { raster.requestFrame() },
                                navigation = true, enabled = active, reducedMotion = reducedMotion, onAccepted = bar::closeOperation)
                            NavigationFace.LeaveManaged -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                NavigationOperationHeader({ leaveManaged = false }, active, reducedMotion)
                                Text(stringResource(R.string.desktop_leave_managed), color = Color.White, style = PicoTheme.typography.bodyMedium)
                                Spacer(Modifier.weight(1f))
                                SelectionFailure(scene, navigation = true)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NavigationModeAction(R.string.desktop_cancel, { leaveManaged = false }, Modifier.weight(1f),
                                        enabled = active, reducedMotion = reducedMotion)
                                    NavigationModeAction(R.string.desktop_confirm, {
                                        val result = scene.shell.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
                                        if (result is ShellCommandResult.Preview) scene.shell.applyPreview()
                                        if (scene.shell.result !is ShellCommandResult.Rejected) bar.closeOperation()
                                    }, Modifier.weight(1f), primary = true, enabled = active, reducedMotion = reducedMotion)
                                }
                            }
                            is NavigationFace.Root -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                NavigationOperationHeader(bar::closeOperation, active, reducedMotion)
                                if (target.page == NavigationOperationPage.EXIT_WORKSPACE) {
                                    Text(exitPrompt.title, color = Color.White, style = PicoTheme.typography.titleSmall)
                                    Text(exitPrompt.warning, color = Color.White, style = PicoTheme.typography.bodyMedium)
                                    Spacer(Modifier.weight(1f))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NavigationModeAction(exitPrompt.cancel, bar::closeOperation, Modifier.weight(1f), enabled = active, reducedMotion = reducedMotion)
                                        NavigationModeAction(exitPrompt.confirm, {
                                            bar.closeOperation(); exitPrompt.onConfirm()
                                        }, Modifier.weight(1f), primary = true, enabled = active && exitPrompt.enabled, reducedMotion = reducedMotion)
                                    }
                                } else Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    when (target.page) {
                                        NavigationOperationPage.CUSTOMIZE -> NavigationQuickAction.entries.forEach { action ->
                                            val pinned = action in quickState.pinned
                                            NavigationOperationButton(stringResource(action.labelRes()), action.iconRes(),
                                                selected = pinned, enabled = active && quickState.editable, reducedMotion = reducedMotion,
                                                modifier = Modifier.weight(1f).fillMaxHeight(), iconSize = DpSize(46.dp, 46.dp),
                                                checkbox = true) { provider.setNavigationQuickAction(action, !pinned) }
                                        }
                                        NavigationOperationPage.SPACE_MANAGEMENT -> listOf(
                                            ShellDesktopMode.FREEFORM to R.drawable.ic_space_mode_freeform,
                                            ShellDesktopMode.CANOPY to R.drawable.ic_space_mode_canopy,
                                            ShellDesktopMode.TILED to R.drawable.ic_space_mode_multitrack,
                                        ).forEach { (mode, icon) ->
                                            NavigationOperationButton(stringResource(mode.productNameRes()), icon, state.mode == mode,
                                                active, reducedMotion, Modifier.weight(1f).fillMaxHeight()) {
                                                if (mode == ShellDesktopMode.FREEFORM) {
                                                    if (state.mode == mode) bar.closeOperation() else leaveManaged = true
                                                } else {
                                                    scene.shell.cancelPreview()
                                                    selection.begin(mode, additive = false, initial = state.membership.keys)
                                                }
                                            }
                                        }
                                        NavigationOperationPage.INPUT_SETTINGS -> NavigationInputControls(scene, provider, quickState, active, reducedMotion)
                                        NavigationOperationPage.DISPLAY_CONTROLS -> NavigationDisplayControls(provider, quickState, active, reducedMotion)
                                        NavigationOperationPage.GESTURE_NAVIGATION -> NavigationGestureControls(scene, active, reducedMotion)
                                        NavigationOperationPage.EXIT_WORKSPACE -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NavigationOperationHeader(onBack: () -> Unit, enabled: Boolean, reducedMotion: Boolean,
    trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        NavigationRailButton(stringResource(R.string.desktop_selection_back), R.drawable.ic_workspace_back,
            Modifier.size(38.dp), enabled, null, 1f, reducedMotion, onBack)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun NavigationOperationButton(label: String, icon: Int, selected: Boolean, enabled: Boolean,
    reducedMotion: Boolean, modifier: Modifier, iconSize: DpSize = DpSize(78.dp, 58.dp), checkbox: Boolean = false, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val motion = rememberWorkspaceCardMotion(interactions, enabled)
    val glow = remember { Brush.radialGradient(listOf(Color.White.copy(alpha = .36f), Color.Transparent)) }
    val semantics = if (checkbox) Modifier.semantics { toggleableState = if (selected) ToggleableState.On else ToggleableState.Off } else Modifier
    Box(modifier.then(motion.hitRegion).then(semantics).clickable(interactionSource = interactions, indication = null,
        enabled = enabled, role = if (checkbox) Role.Checkbox else Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().drawBehind {
            val alpha = maxOf(motion.hoverProgress, if (selected) .7f else 0f)
            drawCircle(glow, radius = size.minDimension * .55f, alpha = alpha)
        })
        Column(motion.transform(hoverScale = if (reducedMotion) .03f else .12f,
            hoverLift = if (reducedMotion) 0.dp else 3.dp, pressScale = .08f),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.height(58.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = Color.Black.copy(alpha = .55f),
                    modifier = Modifier.size(iconSize.width, iconSize.height).offset(y = 1.dp))
                Icon(painterResource(icon), contentDescription = null, tint = Color.White,
                    modifier = Modifier.size(iconSize.width, iconSize.height))
            }
            Text(label, color = Color.White, maxLines = if (checkbox) 2 else 1, textAlign = TextAlign.Center,
                style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
            if (checkbox) Icon(painterResource(if (selected) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox),
                contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
            else Box(Modifier.size(16.dp, 2.dp).clip(RoundedCornerShape(1.dp))
                .background(if (selected) Color.White else Color.Transparent))
        }
    }
}

@Composable
private fun RowScope.NavigationInputControls(scene: ImmersiveScene, provider: SpatialWindowHostProvider, value: NavigationQuickState,
    enabled: Boolean, reducedMotion: Boolean) {
    val workspace by scene.host.workspace.state.collectAsStateWithLifecycle()
    ModelPresentationFrame(workspace.immersiveInputMethod, value)
    NavigationControlGroup(R.string.full_navigation_keyboard, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_show, R.drawable.ic_navigation_keyboard, value.keyboardVisible,
            enabled && value.keyboardEditable, reducedMotion) { provider.setImmersiveKeyboardEntryVisible(true) }
        NavigationSettingOption(R.string.full_navigation_hide, R.drawable.ic_quick_keyboard_hide, !value.keyboardVisible,
            enabled && value.keyboardEditable, reducedMotion) { provider.setImmersiveKeyboardEntryVisible(false) }
    }
    NavigationGroupDivider()
    NavigationControlGroup(R.string.full_navigation_input_method, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_pinyin, R.drawable.ic_quick_pinyin,
            workspace.immersiveInputMethod == LinuxInputMethod.BUILTIN, enabled && value.keyboardEditable, reducedMotion) {
            scene.host.workspace.selectImmersiveInputMethod(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN)
        }
        NavigationSettingOption(R.string.full_navigation_english, R.drawable.ic_quick_english,
            workspace.immersiveInputMethod == LinuxInputMethod.ENGLISH, enabled && value.keyboardEditable, reducedMotion) {
            scene.host.workspace.selectImmersiveInputMethod(LinuxInputMethod.ENGLISH)
        }
    }
}

@Composable
private fun RowScope.NavigationDisplayControls(provider: SpatialWindowHostProvider, value: NavigationQuickState,
    enabled: Boolean, reducedMotion: Boolean) {
    NavigationControlGroup(R.string.full_navigation_gaze_cursor, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_enabled, R.drawable.ic_quick_gaze, value.gazeCursorEnabled,
            enabled && value.gazeEditable, reducedMotion) { provider.setImmersiveGazeCursorEnabled(true) }
        NavigationSettingOption(R.string.full_navigation_disabled, R.drawable.ic_quick_gaze, !value.gazeCursorEnabled,
            enabled && value.gazeEditable, reducedMotion) { provider.setImmersiveGazeCursorEnabled(false) }
    }
    NavigationGroupDivider()
    NavigationControlGroup(R.string.full_navigation_bottom_bar, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_show, R.drawable.ic_quick_bottom_bar, value.bottomBarAlwaysVisible,
            enabled && value.bottomBarEditable, reducedMotion) { provider.setImmersiveFreeChromeAlwaysVisible(true) }
        NavigationSettingOption(R.string.full_navigation_hide, R.drawable.ic_quick_bottom_bar, !value.bottomBarAlwaysVisible,
            enabled && value.bottomBarEditable, reducedMotion) { provider.setImmersiveFreeChromeAlwaysVisible(false) }
    }
}

@Composable
private fun RowScope.NavigationGestureControls(scene: ImmersiveScene, enabled: Boolean, reducedMotion: Boolean) {
    val profile by scene.gestures.profiles.state.collectAsStateWithLifecycle()
    ModelPresentationFrame(profile.enabled, profile.phase)
    NavigationControlGroup(R.string.full_navigation_gesture_context, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_enabled, R.drawable.ic_navigation_gesture, profile.enabled,
            enabled && profile.phase != GestureProfilePhase.LOADING, reducedMotion) { scene.gestures.setEnabled(true) }
        NavigationSettingOption(R.string.full_navigation_disabled, R.drawable.ic_navigation_gesture, !profile.enabled,
            enabled && profile.phase != GestureProfilePhase.LOADING, reducedMotion) { scene.gestures.setEnabled(false) }
    }
}

@Composable
private fun NavigationGroupDivider() {
    Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
        Box(Modifier.width(1.dp).fillMaxHeight(.78f).background(Color.White.copy(alpha = .45f)))
    }
}

@Composable
private fun NavigationControlGroup(title: Int, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), color = Color.White, textAlign = TextAlign.Center,
            style = PicoTheme.typography.bodySmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun RowScope.NavigationSettingOption(label: Int, icon: Int, selected: Boolean, enabled: Boolean, reducedMotion: Boolean,
    onClick: () -> Unit) {
    NavigationOperationButton(stringResource(label), icon, selected, enabled, reducedMotion,
        Modifier.weight(1f).fillMaxHeight(), iconSize = DpSize(42.dp, 42.dp), onClick = onClick)
}

@Composable
internal fun NavigationModeAction(label: Int, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false,
    enabled: Boolean = true, reducedMotion: Boolean = false) =
    NavigationModeAction(stringResource(label), onClick, modifier, primary, enabled, reducedMotion)

@Composable
private fun NavigationModeAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true, reducedMotion: Boolean = false) {
    NavigationTextAction(label, if (primary) R.drawable.ic_environment_done else R.drawable.ic_workspace_close,
        modifier.height(44.dp), enabled, reducedMotion, onClick = onClick)
}

@Composable
internal fun NavigationSelectAll(selected: Boolean, enabled: Boolean, reducedMotion: Boolean, onClick: () -> Unit) {
    NavigationTextAction(stringResource(R.string.desktop_select_all),
        if (selected) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox,
        Modifier.height(38.dp).widthIn(min = 88.dp), enabled, reducedMotion, checked = selected, onClick = onClick)
}

@Composable
private fun NavigationTextAction(label: String, icon: Int, modifier: Modifier, enabled: Boolean, reducedMotion: Boolean,
    checked: Boolean? = null, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val motion = rememberWorkspaceCardMotion(interactions, enabled)
    val glow = remember { Brush.radialGradient(listOf(Color.White.copy(alpha = .30f), Color.Transparent)) }
    val semantics = if (checked != null) Modifier.semantics { toggleableState = if (checked) ToggleableState.On else ToggleableState.Off } else Modifier
    Box(modifier.then(motion.hitRegion).then(semantics).clickable(interactionSource = interactions,
        indication = null, enabled = enabled, role = if (checked != null) Role.Checkbox else Role.Button, onClick = onClick)
        .drawBehind { drawCircle(glow, radius = size.minDimension * .7f, alpha = motion.hoverProgress) },
        contentAlignment = Alignment.Center) {
        val ink = Color.White.copy(alpha = if (enabled) 1f else .45f)
        Row(motion.transform(hoverScale = if (reducedMotion) .02f else .07f,
            hoverLift = if (reducedMotion) 0.dp else 2.dp, pressScale = .07f),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
            Text(label, color = ink, maxLines = 2, textAlign = TextAlign.Center,
                style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)))
        }
    }
}
