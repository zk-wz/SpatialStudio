package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Transition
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInRoot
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

private sealed interface NavigationFace {
    data class Root(val page: NavigationOperationPage) : NavigationFace
    data class Members(val flow: ShellModeSelection.Flow) : NavigationFace
    data object LeaveManaged : NavigationFace
    val detail get() = this is Members || this == LeaveManaged
    val height get() = when (this) {
        is Root -> page.rootHeight
        else -> ShellNavigationBar.OperationHeight
    }
}

/** One foreground operation surface attached to the navigation root, never a business window. */
@Composable
internal fun ShellNavigationOperation(scene: ImmersiveScene, exitPrompt: WorkspaceExitPrompt) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.OPERATION_KEY, null)
    val selection = scene.modeSelection
    val page = bar.operationPage
    val open = bar.operationOpen
    val spacePage = page == NavigationOperationPage.SPACE_MANAGEMENT
    LaunchedEffect(open, page) {
        if ((!bar.operationOpen || !spacePage) && selection.flow?.additive == false) {
            scene.shell.cancelPreview()
            selection.finish()
        }
    }
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val quickPreferences = remember(provider) { provider.navigationQuickState }
    val quickState by quickPreferences.collectAsStateWithLifecycle(initialValue = NavigationQuickState())
    val opacity = remember(bar) { { minOf(bar.operationProgress, bar.revealProgress) } }
    if (bar.operationFading) {
        // Detach the Compose source, not the raster. Stage fades the last committed face;
        // clearing the selection must not start a return transition beneath that fade.
        ModelRasterEffects(raster, bar.visual, alpha = opacity)
        Box(Modifier.fillMaxSize())
        return
    }
    ModelRasterScope(raster) {
        // Clear the fixed canvas only once fully hidden, so a later opening cannot flash the old face.
        ModelPresentationFrame(open)
        // design-style: transparent-root Only the rounded operation face is visible and hit-tested.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(bar.visual, raster, alpha = opacity),
            contentAlignment = Alignment.Center) {
            if (open) {
                val flow = if (spacePage) selection.flow?.takeUnless { it.additive } else null
                var leaveManaged by remember(page) { mutableStateOf(false) }
                val face = when {
                    flow != null -> NavigationFace.Members(flow)
                    leaveManaged -> NavigationFace.LeaveManaged
                    else -> NavigationFace.Root(page)
                }
                val tutorial = scene.onboarding.active
                val inputReady by remember(bar) { derivedStateOf(structuralEqualityPolicy()) { bar.operationInputEnabled } }
                val enabled = inputReady && (scene.acceptsInput || scene.onboarding.managedModeInput)
                val reducedMotion = provider.desktopPreferences.reducedMotion
                val duration = if (reducedMotion) 100 else 280
                val density = LocalDensity.current
                ModelPresentationFrame(enabled, face, tutorial, reducedMotion)
                // A newly opened surface starts directly on the requested face, not the hidden default.
                val transition = updateTransition(face, label = "navigation-face")
                val height = transition.animateDp(transitionSpec = { tween(duration, easing = FastOutSlowInEasing) },
                    label = "navigation-face-height") { it.height }
                val shade = transition.animateFloat(transitionSpec = { tween(duration) }, label = "navigation-face-shade") {
                    if (it.detail) .38f else 0f
                }
                NavigationFaceFrame(transition, height, shade)
                val corner = ShellNavigationBar.OperationCorner
                Box(Modifier.fillMaxWidth().modelMeasureTrace("ss.nav.operation.measure").layout { measurable, constraints ->
                    val pixels = height.value.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                    val measured = measurable.measure(constraints.copy(minHeight = pixels, maxHeight = pixels))
                    layout(measured.width, measured.height) { measured.placeRelative(0, 0) }
                }
                    // Descendant animation/layout can advance without recomposing this outer scope.
                    // Publish the actually measured face every time it grows or shrinks.
                    .onSizeChanged { size ->
                        bar.presentOperationHeight(with(density) { size.height.toDp() })
                        raster.requestFrame()
                    }
                    .clip(RoundedCornerShape(corner))
                    .workspaceClearGlassBackground(corner).drawBehind {
                        drawRect(Color.Black, alpha = shade.value)
                    }) {
                    transition.AnimatedContent(
                        // Measure both pages at their settled size; the outer glass clips the viewport.
                        modifier = Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)
                            .height(ShellNavigationBar.OperationHeight),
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
                        val pageLayout = Modifier.fillMaxSize().wrapContentHeight().height(target.height)
                            .modelMeasureTrace("ss.nav.page.measure").padding(horizontal = 12.dp, vertical = 8.dp)
                        when (target) {
                            is NavigationFace.Members -> ShellWindowSelectionPage(scene, target.flow,
                                pageLayout.onGloballyPositioned { raster.requestFrame() },
                                enabled = active, reducedMotion = reducedMotion, onAccepted = bar::closeOperation)
                            NavigationFace.LeaveManaged -> Column(pageLayout, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                NavigationOperationHeader({ leaveManaged = false }, active, reducedMotion)
                                Text(stringResource(R.string.desktop_leave_managed), color = Color.White, style = PicoTheme.typography.bodyMedium)
                                Spacer(Modifier.weight(1f))
                                SelectionFailure(scene)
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
                            is NavigationFace.Root -> if (target.page == NavigationOperationPage.EXIT_WORKSPACE) {
                                val records by scene.host.registry.windows.collectAsStateWithLifecycle()
                                val families = remember(records) { sharedWindowFamilies(records) }
                                val checks = remember { ShellWindowChecks() }
                                val windows = remember(records) { ShellSelectionWindows(records, families.keys.toList()) }
                                ShellWindowChecklist(windows, checks, pageLayout.onGloballyPositioned { raster.requestFrame() },
                                    enabled = active, reducedMotion = reducedMotion, windowListTitle = exitPrompt.title,
                                    confirmEnabled = active && exitPrompt.enabled, onCancel = bar::closeOperation,
                                    onConfirm = {
                                        val ids = checks.selected.flatMapTo(linkedSetOf()) { families[it].orEmpty() }
                                        bar.closeOperation()
                                        exitPrompt.onConfirm(ids)
                                    })
                            } else Column(pageLayout, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                NavigationOperationHeader(bar::closeOperation, active && !tutorial, reducedMotion)
                                Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    when (target.page) {
                                        NavigationOperationPage.CUSTOMIZE -> {
                                            ModelPresentationFrame(quickState.pinned, quickState.editable)
                                            NavigationQuickAction.entries.forEach { action ->
                                                val pinned = action in quickState.pinned
                                                NavigationOperationButton(stringResource(action.labelRes()), action.iconRes(),
                                                    selected = pinned, enabled = active && quickState.editable, reducedMotion = reducedMotion,
                                                    modifier = Modifier.weight(1f).fillMaxHeight(), iconSize = DpSize(46.dp, 46.dp),
                                                    checkbox = true) { provider.setNavigationQuickAction(action, !pinned) }
                                            }
                                        }
                                        NavigationOperationPage.SPACE_MANAGEMENT -> {
                                            val currentMode = scene.desktopModeForControls()
                                            ModelPresentationFrame(currentMode)
                                            for ((mode, icon) in navigationModes) {
                                                val lessonMode=tutorial && mode==scene.onboarding.page.managedMode
                                                val modifier=Modifier.weight(1f).fillMaxHeight().then(
                                                    if(lessonMode)Modifier.onGloballyPositioned {scene.onboarding.recordManagedModeBounds(it.boundsInRoot())}
                                                    else Modifier)
                                                NavigationOperationButton(stringResource(mode.productNameRes()), icon, currentMode == mode,
                                                    active && (!tutorial || lessonMode), reducedMotion, modifier) {
                                                    if(lessonMode)scene.onboarding.enterManagedLesson()
                                                    else if (mode == ShellDesktopMode.FREEFORM) {
                                                        if (scene.shell.desktop.state.value.mode == mode) bar.closeOperation() else leaveManaged = true
                                                    } else ModelRenderTrace.section("ss.nav.members.open") {
                                                        scene.shell.cancelPreview()
                                                        selection.begin(mode, additive = false, initial = scene.shell.desktop.state.value.membership.keys)
                                                    }
                                                }
                                            }
                                        }
                                        NavigationOperationPage.INPUT_SETTINGS -> NavigationInputControls(scene, provider, quickState, active, reducedMotion)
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

private val navigationModes = listOf(
    ShellDesktopMode.FREEFORM to R.drawable.ic_space_mode_freeform,
    ShellDesktopMode.CANOPY to R.drawable.ic_space_mode_canopy,
    ShellDesktopMode.TILED to R.drawable.ic_space_mode_multitrack,
)

/** Display-list submission stays explicit without making the page observe animation samples. */
@Composable
private fun NavigationFaceFrame(transition: Transition<NavigationFace>, height: State<Dp>, shade: State<Float>) {
    ModelPresentationFrame(height.value, shade.value, transition.targetState, transition.isRunning)
}

@Composable
internal fun NavigationOperationHeader(onBack: () -> Unit, enabled: Boolean, reducedMotion: Boolean,
    title: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        NavigationRailButton(stringResource(R.string.desktop_selection_back), R.drawable.ic_workspace_back,
            Modifier.size(38.dp), enabled, null, 1f, reducedMotion, onBack)
        if (title == null) Spacer(Modifier.weight(1f))
        else Text(title, modifier = Modifier.weight(1f), color = Color.White, maxLines = 1,
            textAlign = TextAlign.Center, style = PicoTheme.typography.bodyMedium)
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
    val workspace = scene.host.workspace.state.collectAsStateWithLifecycle()
    val inputMethod by remember(workspace) { derivedStateOf(structuralEqualityPolicy()) { workspace.value.immersiveInputMethod } }
    ModelPresentationFrame(inputMethod, value.keyboardVisible, value.keyboardEditable)
    NavigationControlGroup(R.string.full_navigation_keyboard, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_show, R.drawable.ic_navigation_keyboard, value.keyboardVisible,
            enabled && value.keyboardEditable, reducedMotion) { provider.setImmersiveKeyboardEntryVisible(true) }
        NavigationSettingOption(R.string.full_navigation_hide, R.drawable.ic_quick_keyboard_hide, !value.keyboardVisible,
            enabled && value.keyboardEditable, reducedMotion) { provider.setImmersiveKeyboardEntryVisible(false) }
    }
    NavigationGroupDivider()
    NavigationControlGroup(R.string.full_navigation_input_method, Modifier.weight(1f).fillMaxHeight()) {
        NavigationSettingOption(R.string.full_navigation_pinyin, R.drawable.ic_quick_pinyin,
            inputMethod == LinuxInputMethod.BUILTIN, enabled && value.keyboardEditable, reducedMotion) {
            scene.host.workspace.selectImmersiveInputMethod(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN)
        }
        NavigationSettingOption(R.string.full_navigation_english, R.drawable.ic_quick_english,
            inputMethod == LinuxInputMethod.ENGLISH, enabled && value.keyboardEditable, reducedMotion) {
            scene.host.workspace.selectImmersiveInputMethod(LinuxInputMethod.ENGLISH)
        }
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
internal fun NavigationTextAction(label: String, icon: Int, modifier: Modifier, enabled: Boolean, reducedMotion: Boolean,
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
