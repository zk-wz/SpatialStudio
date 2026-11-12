package com.zkwz.spatialstudio.content.store

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementSubheading
import com.zkwz.spatialstudio.content.onboarding.InitializationProgressPanel
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceButton

@Composable
fun AdditionalCapabilityPrompt(controller: StoreController) {
    val workflow = controller.additionalCapabilities ?: return
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    var expanded by remember(state.request) { mutableStateOf(false) }
    if (state.phase in setOf(CapabilityInstallPhase.IDLE, CapabilityInstallPhase.CHECKING)) return
    WorkspaceAlertDialog(onDismissRequest = { workflow.dismiss(state.request) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.phase == CapabilityInstallPhase.INSTALLING) {
                ManagementSubheading(stringResource(R.string.management_capability_installing))
                ManagementBody(stringResource(R.string.management_capability_keep_open))
                InitializationProgressPanel(state.progress, expanded, { expanded = it }, compact = true, updating = true)
            } else {
                ManagementSubheading(stringResource(if (state.phase == CapabilityInstallPhase.FAILED)
                    R.string.management_capability_failed else R.string.management_capability_question))
                ManagementBody("Wine")
                ManagementBody(stringResource(R.string.management_capability_keep_open))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WorkspaceButton(onClick = { workflow.confirm(state.request) }) {
                        Text(stringResource(if (state.phase == CapabilityInstallPhase.FAILED) R.string.management_capability_retry else R.string.management_install))
                    }
                    WorkspaceButton(onClick = { workflow.dismiss(state.request) }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
        }
    }
}
