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
import com.zkwz.spatialstudio.windowhost.workspaceInputSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun WorkspaceModeButton(graph: AppGraph, showEntry: Boolean = true) {
    val environments=(LocalContext.current.applicationContext as com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider).immersiveEnvironments
    val workspace=graph.windowHost.workspace
    val snapshot by workspace.state.collectAsStateWithLifecycle()
    val navigator=LocalSpatialNavigator.current
    val tx by graph.storeController.tx.collectAsStateWithLifecycle()
    val starting by graph.storeController.startingApps.collectAsStateWithLifecycle()
    var confirming by remember {mutableStateOf(false)}
    val exitRequest by workspace.exitRequests.collectAsStateWithLifecycle()
    LaunchedEffect(exitRequest) {
        if (exitRequest > 0L) {
            if (snapshot.mode == WorkspaceMode.IMMERSIVE) confirming = true
            workspace.consumeExitRequest()
        }
    }
    val target=if(snapshot.mode==WorkspaceMode.SHARED)WorkspaceMode.IMMERSIVE else WorkspaceMode.SHARED
    if(showEntry) {
        ManagementButton(modifier=Modifier.workspaceInputSource(workspace),enabled=!snapshot.switching && !tx.inFlight && starting.isEmpty(),
            onClick={confirming=true}) {
            Text(stringResource(if(snapshot.switching)R.string.workspace_switching else if(target==WorkspaceMode.IMMERSIVE)R.string.workspace_enter_full else R.string.workspace_enter_shared))
        }
        if(snapshot.error)ManagementBody(stringResource(R.string.workspace_switch_failed))
    }
    if(confirming) {
        WorkspaceAlertDialog(onDismissRequest={confirming=false}) {
            Column(Modifier.workspaceInputSource(workspace).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(stringResource(R.string.workspace_switch_title))
                ManagementBody(stringResource(R.string.workspace_switch_warning))
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick={confirming=false}) {Text(stringResource(R.string.management_cancel))}
                    ManagementButton(enabled=!tx.inFlight && starting.isEmpty(),onClick={
                        confirming=false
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
                                                workspace.awaitPresenter()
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
                    }) {Text(stringResource(R.string.workspace_switch_confirm))}
                }
            }
        }
    }
}
