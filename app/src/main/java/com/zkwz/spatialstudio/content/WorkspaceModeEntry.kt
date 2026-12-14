package com.zkwz.spatialstudio.content

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.zkwz.spatialstudio.content.environments.prepareWorkspaceStageEntry
import com.zkwz.spatialstudio.content.environments.WorkspaceStageEntry
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.IMMERSIVE_WORKSPACE_ID
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceMode
import com.zkwz.spatialstudio.windowhost.workspaceInputSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.pico.spatial.ui.foundation.layout.offset as spatialOffset

@Composable
fun WorkspaceModeButton(graph: AppGraph, showBothModes: Boolean = false) {
    val workspace=graph.windowHost.workspace
    val snapshot by workspace.state.collectAsStateWithLifecycle()
    val tx by graph.storeController.tx.collectAsStateWithLifecycle()
    val starting by graph.storeController.startingApps.collectAsStateWithLifecycle()
    var confirming by remember {mutableStateOf(false)}
    val target=if(snapshot.mode==WorkspaceMode.SHARED)WorkspaceMode.IMMERSIVE else WorkspaceMode.SHARED
    val switch = workspaceSwitchAction(graph, target)
    ModelPresentationFrame(snapshot.mode, snapshot.switching, snapshot.error, tx.inFlight, starting.isEmpty(), confirming)
    val canSwitch = !snapshot.switching && !tx.inFlight && starting.isEmpty()
    if (showBothModes) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementButton(modifier = Modifier.workspaceInputSource(workspace),
                enabled = canSwitch && snapshot.mode != WorkspaceMode.IMMERSIVE, onClick = { confirming = true }) {
                Text(stringResource(R.string.workspace_settings_full))
            }
            ManagementButton(modifier = Modifier.workspaceInputSource(workspace),
                enabled = canSwitch && snapshot.mode != WorkspaceMode.SHARED, onClick = { confirming = true }) {
                Text(stringResource(R.string.workspace_settings_shared))
            }
        }
        if (snapshot.switching) ManagementBody(stringResource(R.string.workspace_switching))
    } else {
        ManagementButton(modifier=Modifier.workspaceInputSource(workspace),enabled=canSwitch,
            onClick={confirming=true}) {
            Text(stringResource(if (snapshot.switching) R.string.workspace_switching
                else if (target == WorkspaceMode.IMMERSIVE) R.string.workspace_enter_full else R.string.workspace_enter_shared))
        }
    }
    if(snapshot.error)ManagementBody(stringResource(R.string.workspace_switch_failed))
    if(confirming) {
        WorkspaceAlertDialog(onDismissRequest={confirming=false}) {
            Column(Modifier.workspaceInputSource(workspace).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(stringResource(R.string.workspace_switch_title))
                ManagementBody(stringResource(R.string.workspace_switch_warning))
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick={confirming=false}) {Text(stringResource(R.string.management_cancel))}
                    ManagementButton(enabled=!tx.inFlight && starting.isEmpty(),onClick={
                        confirming=false
                        switch()
                    }) {Text(stringResource(R.string.workspace_switch_confirm))}
                }
            }
        }
    }
}


@Composable
internal fun SharedImmersiveEntry(
    graph: AppGraph,
    modifier: Modifier,
    windowContext: Context,
    showArtwork: Boolean,
    switching: Boolean,
    reducedMotion: Boolean,
) {
    val workspace = graph.windowHost.workspace
    val tx by graph.storeController.tx.collectAsStateWithLifecycle()
    val starting by graph.storeController.startingApps.collectAsStateWithLifecycle()
    val canSwitch = !tx.inFlight && starting.isEmpty()
    var confirming by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var mouseHovered by remember { mutableStateOf(false) }
    var entryAnimation by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val awaitEntryAnimation: suspend () -> Unit = {
        entryAnimation?.await()
        entryAnimation = null
    }
    val finishEntry = { if (!confirming) entryAnimation = null }
    val enter = workspaceSwitchAction(
        graph, WorkspaceMode.IMMERSIVE,
        onConfirmationRequired = { confirming = true },
        awaitEntryAnimation = awaitEntryAnimation,
        onFinished = finishEntry,
    )
    val enterConfirmed = workspaceSwitchAction(
        graph, WorkspaceMode.IMMERSIVE,
        awaitEntryAnimation = awaitEntryAnimation,
        onFinished = finishEntry,
    )
    val label = stringResource(R.string.workspace_enter_full)
    val hoverGroup = remember { SpatialHoverEffectGroup.obtain() }
    val showPortal = showArtwork && (!switching || entryAnimation != null)
    val enabled = showArtwork && !switching && canSwitch
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(.94f).height(222.dp)) {
            if (showPortal) {
                DisposableEffect(Unit) {
                    onDispose { entryAnimation?.complete(Unit) }
                }
                // SpatialView needs the Activity's SpatialContainer, not a locale-only ContextImpl.
                CompositionLocalProvider(LocalContext provides windowContext) {
                    SharedHomeArtwork(
                        Modifier.matchParentSize(),
                        expanded = entryAnimation != null || confirming || enabled && (mouseHovered || focused),
                        reducedMotion = reducedMotion,
                        entryAnimation = entryAnimation,
                    )
                }
                Box(
                    Modifier.matchParentSize().clip(RoundedCornerShape(percent = HomePortalCornerPercent))
                        .spatialHoverEffectGroup(hoverGroup.behavior(SpatialHoverEffectGroup.Behavior.Trigger), enable = enabled)
                        // Use a custom trigger with no tint; only the sibling label draws hover feedback.
                        .spatialHoverEffect { alpha(1f) }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.none { it.type == PointerType.Mouse }) continue
                                    when (event.type) {
                                        PointerEventType.Enter -> mouseHovered = true
                                        PointerEventType.Exit -> mouseHovered = false
                                    }
                                }
                            }
                        }
                        .workspaceInputSource(workspace)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = label }
                        .clickable(
                            interactionSource = null, indication = null,
                            enabled = enabled, role = Role.Button,
                            onClick = {
                                if (entryAnimation == null && !confirming) {
                                    if (!reducedMotion) entryAnimation = CompletableDeferred()
                                    enter()
                                }
                            },
                        ),
                )
            }

            if (showPortal || switching) {
                val reveal = if (switching || confirming || focused) Modifier else Modifier
                    .spatialHoverEffectGroup(hoverGroup.behavior(SpatialHoverEffectGroup.Behavior.Responder))
                    .spatialHoverEffect {
                        val duration = if (reducedMotion) 0 else if (it.isActive) 500 else 320
                        animation(tween(durationMillis = duration)) {
                            alpha(if (it.isActive) 1f else 0f)
                            offset(y = if (it.isActive || reducedMotion) 0.dp else 12.dp)
                        }
                    }
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).spatialOffset(z = 4.dp).clipToBounds()
                        // The compositor punches this layer through the portal; match its recess.
                        .background(Color(HomePortalGray, HomePortalGray, HomePortalGray)),
                ) {
                    Text(
                        if (switching) stringResource(R.string.workspace_switching) else label,
                        modifier = Modifier.clearAndSetSemantics { }.then(reveal),
                        color = PicoTheme.colorScheme.labelPrimary,
                        style = ManagementTypography.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (confirming) {
        WorkspaceAlertDialog(onDismissRequest = {
            confirming = false
            entryAnimation = null
        }) {
            Column(Modifier.workspaceInputSource(workspace).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(stringResource(R.string.workspace_switch_title))
                ManagementBody(stringResource(R.string.workspace_switch_warning))
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick={confirming=false}) {Text(stringResource(R.string.management_cancel))}
                    ManagementButton(enabled = canSwitch, onClick = {
                        confirming = false
                        enterConfirmed()
                    }) { Text(stringResource(R.string.workspace_switch_confirm)) }
                }
            }
        }
    }
}


/** Full Space no longer depends on a hidden management window to confirm leaving the Stage. */
@Composable
internal fun workspaceExitPrompt(graph: AppGraph): com.zkwz.spatialstudio.windowhost.WorkspaceExitPrompt {
    val tx by graph.storeController.tx.collectAsStateWithLifecycle()
    val starting by graph.storeController.startingApps.collectAsStateWithLifecycle()
    val localized = managementLocalizedContext(graph)
    return com.zkwz.spatialstudio.windowhost.WorkspaceExitPrompt(
        title = localized.getString(R.string.workspace_switch_title),
        warning = localized.getString(R.string.workspace_switch_warning),
        cancel = localized.getString(R.string.management_cancel),
        confirm = localized.getString(R.string.workspace_switch_confirm),
        enabled = !tx.inFlight && starting.isEmpty(),
        onConfirm = workspaceSwitchAction(graph, WorkspaceMode.SHARED),
    )
}

@Composable
private fun workspaceSwitchAction(
    graph: AppGraph,
    target: WorkspaceMode,
    onConfirmationRequired: (() -> Unit)? = null,
    awaitEntryAnimation: suspend () -> Unit = {},
    onFinished: () -> Unit = {},
): () -> Unit {
    val environments=(LocalContext.current.applicationContext as com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider).immersiveEnvironments
    val workspace=graph.windowHost.workspace
    val navigator=LocalSpatialNavigator.current
    return {
        // Keep Application ownership, but navigator/Entity work and finally cleanup require Main.
        graph.appScope.launch(Dispatchers.Main.immediate) {
            var openedStage=false
            var entry: WorkspaceStageEntry?=null
            try {
                val prepare: suspend () -> Unit = {
                    entry = prepareWorkspaceStageEntry(graph.windowHost, environments)
                    awaitEntryAnimation()
                }
                val changeSpace: suspend () -> Boolean = {
                    if(target==WorkspaceMode.IMMERSIVE) {
                        when(navigator.openStage(IMMERSIVE_WORKSPACE_ID,checkNotNull(entry).style,checkNotNull(entry).bundle)) {
                            is OpenStageResult.Allowed -> {
                                openedStage=true
                                checkNotNull(entry).awaitLauncherHandoff(workspace)
                            }
                            else -> false
                        }
                    } else {
                        navigator.openWindowContainer("launcher")
                        navigator.closeStage()
                        true
                    }
                }
                val switched = if (onConfirmationRequired == null) {
                    workspace.switchConfirmed(target, prepare, changeSpace)
                } else {
                    workspace.enterImmersiveWithoutClosingWindows(prepare, onConfirmationRequired, changeSpace)
                }
                if(target==WorkspaceMode.IMMERSIVE && openedStage) {
                    if(switched)navigator.closeWindowContainer()else navigator.closeStage()
                }
            } finally {
                onFinished()
                entry?.close()
            }
        }
    }
}
