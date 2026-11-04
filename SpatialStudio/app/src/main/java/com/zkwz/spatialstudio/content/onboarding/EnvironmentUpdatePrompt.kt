package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph

/** Detection reads the ledger only. The matching button grants permission to prepare a patch. */
@Composable
fun EnvironmentUpdatePrompt(
    graph: AppGraph,
    showProgress: Boolean = true,
    dialog: @Composable (onDismissRequest: () -> Unit, content: @Composable () -> Unit) -> Unit = { dismiss, content ->
        BasicAlertDialog(onDismissRequest = dismiss, dialogContent = content)
    },
) {
    val workflow = graph.tools.rootfsInstall
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, workflow) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && workflow.snapshot.value.phase == RootfsInstallPhase.UPDATE_DEFERRED)
                workflow.prepareExisting()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val update = state.update ?: return
    if (state.phase == RootfsInstallPhase.UPDATE_CONFIRMATION) {
        dialog({ workflow.deferUpdate(state.request) }) {
            Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.environment_update_available), fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold, color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
                Text(stringResource(R.string.environment_update_question, update.source, update.target),
                    color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(onClick = { workflow.confirmUpdate(state.request) }) {
                        Text(stringResource(R.string.environment_update_accept))
                    }
                    Button(onClick = { workflow.deferUpdate(state.request) }) {
                        Text(stringResource(R.string.environment_update_later))
                    }
                }
            }
        }
    } else if (showProgress && state.running) {
        var expanded by remember(state.request) { mutableStateOf(false) }
        dialog({}) {
            InitializationProgressPanel(state.progress, expanded, { expanded = it }, compact = true, updating = true)
        }
    }
}
