package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.zkwz.spatialstudio.content.environments.prepareWorkspaceStageEntry
import com.zkwz.spatialstudio.content.environments.WorkspaceStageEntry
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.IMMERSIVE_WORKSPACE_ID
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceMode
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.workspaceInputSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
private fun workspaceSwitchAction(graph: AppGraph, target: WorkspaceMode): () -> Unit {
    val environments=(LocalContext.current.applicationContext as com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider).immersiveEnvironments
    val workspace=graph.windowHost.workspace
    val navigator=LocalSpatialNavigator.current
    return {
        // Keep Application ownership, but navigator/Entity work and finally cleanup require Main.
        graph.appScope.launch(Dispatchers.Main.immediate) {
            var openedStage=false
            var entry: WorkspaceStageEntry?=null
            try {
                val switched=workspace.switchConfirmed(target,prepareImmersive={
                    entry=prepareWorkspaceStageEntry(graph.windowHost,environments)
                }) {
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
                if(target==WorkspaceMode.IMMERSIVE && openedStage) {
                    if(switched)navigator.closeWindowContainer()else navigator.closeStage()
                }
            } finally {entry?.close()}
        }
    }
}
