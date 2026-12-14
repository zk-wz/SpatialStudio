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
import androidx.compose.ui.platform.LocalContext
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
import com.zkwz.spatialstudio.platform.openPicoStore

@Composable
fun AdditionalCapabilityPrompt(controller: StoreController) {
    val workflow = controller.additionalCapabilities ?: return
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    var expanded by remember(state.request) { mutableStateOf(false) }
    var storeFailed by remember(state.request) { mutableStateOf(false) }
    val context = LocalContext.current
    if (state.phase in setOf(CapabilityInstallPhase.IDLE, CapabilityInstallPhase.CHECKING)) return
    WorkspaceAlertDialog(onDismissRequest = { workflow.dismiss(state.request) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(state.appName)
            if (state.phase == CapabilityInstallPhase.INSTALLING || state.phase == CapabilityInstallPhase.CONTINUING) {
                ManagementSubheading(stringResource(R.string.management_capability_installing))
                ManagementBody(stringResource(R.string.management_capability_keep_open))
                InitializationProgressPanel(state.progress, expanded, { expanded = it }, compact = true, updating = true)
            } else {
                val storeUpdate = state.phase == CapabilityInstallPhase.STORE_UPDATE_REQUIRED
                val systemUpdate = state.requirements.any { it.capability == "system" }
                ManagementSubheading(stringResource(when {
                    storeUpdate -> R.string.management_requirement_store_title
                    state.phase == CapabilityInstallPhase.FAILED -> R.string.management_capability_failed
                    systemUpdate -> R.string.management_requirement_system_title
                    else -> R.string.management_capability_question
                }))
                if (state.phase == CapabilityInstallPhase.FAILED) {
                    ManagementBody(stringResource(when (state.failureReason) {
                        "ArtifactUnavailable", "ArtifactMissing", "SocketTimeoutException", "UnknownHostException" -> R.string.management_requirement_download_failed
                        "ArtifactIntegrityFailure", "ArtifactHashMismatch" -> R.string.environment_issue_invalid
                        "EnvironmentDownloadStopped" -> R.string.environment_issue_stopped
                        "ArtifactSpaceInsufficient" -> R.string.status_store_space
                        "INTERRUPTED", "HOST_RECORD_MISSING", "HOST_RECORD_INVALID", "GUEST_VERSION_MISSING", "GUEST_VERSION_INVALID",
                        "VERSION_UNKNOWN", "RECORD_MISMATCH", "UNSAFE_PATH", "IO_FAILURE" -> R.string.management_requirement_record_failed
                        else -> R.string.management_requirement_step_failed
                    }))
                    if (state.progress.segments.isNotEmpty()) InitializationProgressPanel(state.progress, expanded,
                        { expanded = it }, compact = true, updating = true)
                }
                state.requirements.forEach { requirement ->
                    val name = if (requirement.capability == "system") stringResource(R.string.management_requirement_system)
                        else if (requirement.capability == "wine") "Wine" else requirement.capability
                    val version = state.currentVersions[requirement.capability]
                        ?: stringResource(R.string.management_requirement_absent)
                    ManagementBody(stringResource(R.string.management_requirement_versions, name, version, requirement.minVersion))
                }
                ManagementBody(stringResource(when {
                    storeUpdate -> R.string.management_requirement_store_message
                    systemUpdate -> R.string.management_requirement_system_message
                    else -> R.string.management_requirement_component_message
                }))
                if (storeFailed) ManagementBody(stringResource(R.string.management_requirement_store_manual))
                if (!storeUpdate) ManagementBody(stringResource(R.string.management_capability_keep_open))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WorkspaceButton(onClick = {
                        if (storeUpdate) storeFailed = !openPicoStore(context) else workflow.confirm(state.request)
                    }) {
                        Text(stringResource(when {
                            storeUpdate -> R.string.management_requirement_open_store
                            state.phase == CapabilityInstallPhase.FAILED -> R.string.management_capability_retry
                            systemUpdate -> R.string.management_requirement_upgrade
                            else -> R.string.management_requirement_component_install
                        }))
                    }
                    WorkspaceButton(onClick = { workflow.dismiss(state.request) }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
        }
    }
}
