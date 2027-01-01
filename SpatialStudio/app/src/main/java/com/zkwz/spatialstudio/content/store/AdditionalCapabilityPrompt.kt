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
fun AdditionalCapabilityPrompt(controller: StoreController, standalone: Boolean? = null) {
    val workflow = controller.additionalCapabilities ?: return
    val state by workflow.snapshot.collectAsStateWithLifecycle()
    if (standalone != null && state.standalone != standalone) return
    var expanded by remember(state.request) { mutableStateOf(false) }
    var storeFailed by remember(state.request) { mutableStateOf(false) }
    val context = LocalContext.current
    if (state.phase in setOf(CapabilityInstallPhase.IDLE, CapabilityInstallPhase.CHECKING)) return
    val wine = state.requirements.firstOrNull { it.capability == "wine" }
    if (state.phase == CapabilityInstallPhase.WINE_OUTDATED && wine != null) {
        val shown = state
        ManagementPrompt(
            title = stringResource(R.string.management_wine_outdated_title),
            onDismiss = { workflow.checkWine(shown) },
            dismissLabel = stringResource(R.string.management_close),
        ) {
            ManagementBody(stringResource(R.string.management_wine_outdated_message,
                shown.appName, wine.minVersion, shown.currentVersions.getValue("wine").orEmpty()))
        }
        return
    }
    if (state.phase == CapabilityInstallPhase.WINE_CHECK_FAILED) {
        val shown = state
        ManagementPrompt(
            title = stringResource(R.string.management_wine_update),
            onDismiss = { workflow.dismiss(shown.request) },
            dismissLabel = stringResource(R.string.management_close),
            confirmLabel = stringResource(R.string.management_capability_retry),
            onConfirm = { workflow.checkWine(shown) },
        ) {
            ManagementBody(stringResource(R.string.management_update_check_failed))
        }
        return
    }
    if (state.phase == CapabilityInstallPhase.CURRENT) {
        ManagementPrompt(
            title = state.appName,
            onDismiss = { workflow.dismiss(state.request) },
            dismissLabel = stringResource(R.string.management_close),
        ) {
            val result = when {
                state.currentVersions.isEmpty() -> R.string.management_update_current
                state.currentVersions["wine"] == null -> R.string.management_wine_installed
                else -> R.string.management_wine_updated
            }
            ManagementBody(stringResource(result))
        }
        return
    }
    val running = state.phase == CapabilityInstallPhase.INSTALLING || state.phase == CapabilityInstallPhase.CONTINUING
    val failed = state.phase == CapabilityInstallPhase.FAILED
    val storeUpdate = state.phase == CapabilityInstallPhase.STORE_UPDATE_REQUIRED
    val systemUpdate = state.requirements.any { it.capability == "system" }
    val wineUpdate = wine != null && state.currentVersions["wine"] != null
    val wineOnly = wine != null && state.requirements.size == 1
    ManagementPrompt(
        title = stringResource(when {
            running -> R.string.management_capability_installing
            storeUpdate -> R.string.management_requirement_store_title
            failed -> R.string.management_capability_failed
            systemUpdate -> R.string.management_requirement_system_title
            wineUpdate -> R.string.management_wine_update
            wineOnly -> R.string.management_wine_install_title
            else -> R.string.management_capability_question
        }),
        onDismiss = { workflow.dismiss(state.request) },
        confirmLabel = stringResource(when {
            storeUpdate -> R.string.management_requirement_open_store
            failed -> R.string.management_capability_retry
            state.standalone && wineUpdate -> R.string.management_wine_confirm_update
            state.standalone -> R.string.management_install
            systemUpdate -> R.string.management_requirement_upgrade
            wineUpdate -> R.string.management_wine_update_continue
            else -> R.string.management_requirement_component_install
        }),
        onConfirm = {
            if (storeUpdate) storeFailed = !openPicoStore(context) else workflow.confirm(state.request)
        },
        running = running,
    ) {
        val winePrompt = wine != null && !failed && !storeUpdate && !running
        if (!state.standalone && !(winePrompt && !wineUpdate)) ManagementBody(state.appName)
        if (running) {
            InitializationProgressPanel(state.progress, expanded, { expanded = it })
            return@ManagementPrompt
        }
        if (failed) {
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
                { expanded = it }, failed = true)
        }
        if (winePrompt) {
            if (state.standalone || wineUpdate) ManagementBody(stringResource(R.string.management_wine_purpose))
            else ManagementBody(stringResource(R.string.management_wine_install_message, state.appName))
        }
        state.requirements.forEach { requirement ->
            val name = if (requirement.capability == "system") stringResource(R.string.management_requirement_system)
                else if (requirement.capability == "wine") "Wine" else requirement.capability
            val version = state.currentVersions[requirement.capability]
                ?: stringResource(R.string.management_requirement_absent)
            val target = state.wineTarget.takeIf { requirement.capability == "wine" && (state.standalone || wineUpdate) && !storeUpdate }
            val versions = if (target != null) R.string.management_wine_versions else R.string.management_requirement_versions
            ManagementBody(stringResource(versions, name, version, target ?: requirement.minVersion))
        }
        if (!failed && (!wineOnly || storeUpdate)) {
            ManagementBody(stringResource(when {
                storeUpdate -> R.string.management_requirement_store_message
                systemUpdate -> R.string.management_requirement_system_message
                else -> R.string.management_requirement_component_message
            }))
        }
        if (!storeUpdate && state.currentVersions["wine"] != null) {
            ManagementBody(stringResource(R.string.management_wine_update_message))
        }
        if (storeFailed) ManagementBody(stringResource(R.string.management_requirement_store_manual))
        if (!failed && !storeUpdate && !state.standalone) ManagementBody(stringResource(R.string.management_capability_keep_open))
    }
}
