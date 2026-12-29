package com.zkwz.spatialstudio.content.store

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt
import com.zkwz.spatialstudio.content.onboarding.InitializationProgressPanel
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import com.zkwz.spatialstudio.platform.openPicoStore

@Composable
fun AdditionalCapabilityPrompt(controller: StoreController) {
    val workflow = controller.additionalCapabilities ?: return
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    var expanded by remember(state.request) { mutableStateOf(false) }
    var storeFailed by remember(state.request) { mutableStateOf(false) }
    val context = LocalContext.current
    if (state.phase in setOf(CapabilityInstallPhase.IDLE, CapabilityInstallPhase.CHECKING)) return
    if (state.phase == CapabilityInstallPhase.CURRENT) {
        ManagementPrompt(
            title = state.appName,
            onDismiss = { workflow.dismiss(state.request) },
            dismissLabel = stringResource(R.string.management_close),
        ) {
            ManagementBody(stringResource(R.string.management_wine_current, state.requirements.single().minVersion))
        }
        return
    }
    val running = state.phase == CapabilityInstallPhase.INSTALLING || state.phase == CapabilityInstallPhase.CONTINUING
    val storeUpdate = state.phase == CapabilityInstallPhase.STORE_UPDATE_REQUIRED
    val systemUpdate = state.requirements.any { it.capability == "system" }
    ManagementPrompt(
        title = stringResource(when {
            running -> R.string.management_capability_installing
            storeUpdate -> R.string.management_requirement_store_title
            state.phase == CapabilityInstallPhase.FAILED -> R.string.management_capability_failed
            state.standalone -> R.string.management_wine_update
            systemUpdate -> R.string.management_requirement_system_title
            else -> R.string.management_capability_question
        }),
        onDismiss = { workflow.dismiss(state.request) },
        confirmLabel = stringResource(when {
            storeUpdate -> R.string.management_requirement_open_store
            state.phase == CapabilityInstallPhase.FAILED -> R.string.management_capability_retry
            state.standalone -> R.string.management_confirm
            systemUpdate -> R.string.management_requirement_upgrade
            else -> R.string.management_requirement_component_install
        }),
        onConfirm = {
            if (storeUpdate) storeFailed = !openPicoStore(context) else workflow.confirm(state.request)
        },
        running = running,
    ) {
        ManagementBody(state.appName)
        if (running) {
            ManagementBody(stringResource(R.string.management_capability_keep_open))
            InitializationProgressPanel(state.progress, expanded, { expanded = it })
            return@ManagementPrompt
        }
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
                { expanded = it })
        }
        state.requirements.forEach { requirement ->
            val name = if (requirement.capability == "system") stringResource(R.string.management_requirement_system)
                else if (requirement.capability == "wine") "Wine" else requirement.capability
            val version = state.currentVersions[requirement.capability]
                ?: stringResource(R.string.management_requirement_absent)
            val versions = if (state.standalone) R.string.management_wine_versions else R.string.management_requirement_versions
            ManagementBody(stringResource(versions, name, version, requirement.minVersion))
        }
        ManagementBody(stringResource(when {
            storeUpdate -> R.string.management_requirement_store_message
            state.standalone -> R.string.management_wine_update_message
            systemUpdate -> R.string.management_requirement_system_message
            else -> R.string.management_requirement_component_message
        }))
        if (storeFailed) ManagementBody(stringResource(R.string.management_requirement_store_manual))
        if (!storeUpdate) ManagementBody(stringResource(R.string.management_capability_keep_open))
    }
}
