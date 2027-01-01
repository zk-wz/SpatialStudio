package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.content.tools.RootfsInstallState
import com.zkwz.spatialstudio.content.tools.RootfsInstallWorkflow

/** True while this window is showing a runtime dialog, so other prompts can wait. */
@Composable
internal fun EnvironmentUpdatePrompt(
    workflow: RootfsInstallWorkflow,
    state: RootfsInstallState,
    showProgress: Boolean = true,
): Boolean {
    val update = state.update ?: return false
    if (state.phase == RootfsInstallPhase.UPDATE_CONFIRMATION) {
        ManagementPrompt(
            title = stringResource(R.string.environment_update_available),
            onDismiss = { workflow.deferUpdate(state.request) },
            confirmLabel = stringResource(R.string.environment_update_accept),
            onConfirm = { workflow.confirmUpdate(state.request) },
            dismissLabel = stringResource(R.string.environment_update_later),
        ) {
            ManagementBody(stringResource(R.string.environment_update_question, update.source, update.target))
        }
    } else if (showProgress && state.issue != null) {
        var dismissed by remember(state.request) { mutableStateOf(false) }
        if (dismissed) return false
        ManagementPrompt(
            title = stringResource(R.string.environment_update_failed),
            onDismiss = { dismissed = true },
            confirmLabel = stringResource(R.string.onboarding_retry),
            onConfirm = {
                if (state.phase == RootfsInstallPhase.REFRESH_FAILED) workflow.retryRefresh()
                else workflow.prepareExisting()
            },
            dismissLabel = stringResource(R.string.environment_update_later),
        ) {
            ManagementBody(stringResource(requireNotNull(state.issue).messageResource))
        }
    } else if (showProgress && state.running && state.phase != RootfsInstallPhase.CONTINUING_EXISTING) {
        var expanded by remember(state.request) { mutableStateOf(false) }
        ManagementPrompt(title = stringResource(R.string.environment_update_title), onDismiss = {}, running = true) {
            InitializationProgressPanel(state.progress, expanded, { expanded = it })
        }
    } else return false
    return true
}
