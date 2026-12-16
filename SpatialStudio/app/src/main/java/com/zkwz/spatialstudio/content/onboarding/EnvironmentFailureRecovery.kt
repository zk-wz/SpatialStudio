package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementButtonTone
import com.zkwz.spatialstudio.content.ManagementPrompt
import com.zkwz.spatialstudio.content.ManagementSubheading
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.tools.EnvironmentRecoveryPhase
import com.zkwz.spatialstudio.content.tools.EnvironmentIssue
import com.zkwz.spatialstudio.content.tools.canRecover
import com.zkwz.spatialstudio.platform.AppGraph

/** Shared by first-run onboarding and the existing environment's failure surface. */
@Composable
fun EnvironmentFailureRecovery(graph: AppGraph) {
    val install by graph.tools.rootfsInstall.snapshot.collectAsStateWithLifecycle()
    val recovery = graph.tools.environmentRecovery
    val state by recovery.snapshot.collectAsStateWithLifecycle()
    val failed = install.canRecover(install.request)
    LaunchedEffect(install.request, failed) {
        val current = recovery.snapshot.value
        if (current.phase != EnvironmentRecoveryPhase.CLEARING && (!failed || current.failureRequest != install.request))
            recovery.cancel(current.request)
        if (failed && recovery.snapshot.value.phase == EnvironmentRecoveryPhase.IDLE)
            recovery.request(install.request)
    }
    if (state.phase == EnvironmentRecoveryPhase.IDLE) return
    val clearing = state.phase == EnvironmentRecoveryPhase.CLEARING
    val verifying = state.phase == EnvironmentRecoveryPhase.VERIFICATION
    ManagementPrompt(
        title = stringResource(when (state.phase) {
            EnvironmentRecoveryPhase.VERIFICATION -> R.string.environment_reset_confirm_title
            EnvironmentRecoveryPhase.CLEARING -> R.string.environment_reset_clearing
            EnvironmentRecoveryPhase.FAILED -> R.string.environment_reset_failed
            else -> R.string.environment_recovery_title
        }),
        onDismiss = { recovery.cancel(state.request) },
        confirmLabel = when {
            !verifying -> stringResource(R.string.environment_reset_action)
            state.remainingSeconds > 0 -> stringResource(R.string.environment_reset_countdown, state.remainingSeconds)
            else -> stringResource(R.string.environment_reset_final_action)
        },
        confirmEnabled = !verifying || state.remainingSeconds == 0,
        confirmTone = if (verifying) ManagementButtonTone.DANGER else ManagementButtonTone.PRIMARY,
        onConfirm = {
            when (state.phase) {
                EnvironmentRecoveryPhase.VERIFICATION -> recovery.confirmDeletion(state.request)
                EnvironmentRecoveryPhase.FAILED -> recovery.request(install.request)
                else -> recovery.acknowledgeDeletion(state.request)
            }
        },
        dismissLabel = stringResource(R.string.environment_reset_cancel),
        running = clearing,
    ) {
        if (clearing) {
            CircularProgressIndicator()
        } else {
            if (state.phase == EnvironmentRecoveryPhase.EXPLANATION) {
                ManagementBody(stringResource(R.string.environment_recovery_reason))
                ManagementBody(stringResource(R.string.environment_reset_question))
            }
            ManagementSubheading(stringResource(R.string.environment_reset_impact))
        }
        ManagementBody(stringResource(R.string.environment_reset_reopen))
        if (state.phase == EnvironmentRecoveryPhase.FAILED) {
            ManagementBody(stringResource(R.string.environment_reset_request_rejected))
        }
    }
}

internal val EnvironmentIssue.messageResource: Int
    get() = when (this) {
        EnvironmentIssue.DOWNLOAD -> R.string.environment_issue_download
        EnvironmentIssue.INVALID_DOWNLOAD -> R.string.environment_issue_invalid
        EnvironmentIssue.SPACE -> R.string.environment_issue_space
        EnvironmentIssue.STOPPED -> R.string.environment_issue_stopped
        EnvironmentIssue.CACHE -> R.string.environment_cache_unavailable
        EnvironmentIssue.CATALOG -> R.string.environment_issue_catalog
    }
