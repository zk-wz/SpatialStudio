package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.tools.EnvironmentRecoveryPhase
import com.zkwz.spatialstudio.content.tools.EnvironmentIssue
import com.zkwz.spatialstudio.content.tools.canRecover
import com.zkwz.spatialstudio.platform.AppGraph

/** Shared by first-run onboarding and the existing environment's failure surface. */
@Composable
fun EnvironmentFailureRecovery(
    graph: AppGraph,
    dialog: @Composable (onDismissRequest: () -> Unit, content: @Composable () -> Unit) -> Unit = { dismiss, content ->
        BasicAlertDialog(onDismissRequest = dismiss, dialogContent = content)
    },
) {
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
    dialog({ if (!clearing) recovery.cancel(state.request) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(when (state.phase) {
                EnvironmentRecoveryPhase.VERIFICATION -> R.string.environment_reset_confirm_title
                EnvironmentRecoveryPhase.CLEARING -> R.string.environment_reset_clearing
                EnvironmentRecoveryPhase.FAILED -> R.string.environment_reset_failed
                else -> R.string.environment_recovery_title
            }), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
            if (clearing) {
                CircularProgressIndicator()
                Text(stringResource(R.string.environment_reset_reopen), color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelSecondary)
            } else {
                if (state.phase == EnvironmentRecoveryPhase.EXPLANATION) {
                    Text(stringResource(R.string.environment_recovery_reason), fontSize = 20.sp,
                        color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
                    Text(stringResource(R.string.environment_reset_question), fontSize = 20.sp,
                        color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
                }
                Text(stringResource(R.string.environment_reset_impact), fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)
                Text(stringResource(R.string.environment_reset_reopen), fontSize = 18.sp,
                    color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelSecondary)
                when (state.phase) {
                    EnvironmentRecoveryPhase.VERIFICATION -> {
                        Button(onClick = { recovery.confirmDeletion(state.request) },
                            enabled = state.remainingSeconds == 0,
                            colors = ButtonDefaults.buttonColors(containerColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().error,
                                contentColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary)) {
                            Text(if (state.remainingSeconds > 0)
                                stringResource(R.string.environment_reset_countdown, state.remainingSeconds)
                                else stringResource(R.string.environment_reset_final_action))
                        }
                    }
                    EnvironmentRecoveryPhase.FAILED -> {
                        Text(stringResource(R.string.environment_reset_request_rejected), color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelSecondary)
                        Button(onClick = { recovery.request(install.request) }) {
                            Text(stringResource(R.string.environment_reset_action))
                        }
                    }
                    else -> Button(onClick = { recovery.acknowledgeDeletion(state.request) }) {
                        Text(stringResource(R.string.environment_reset_action))
                    }
                }
                Button(onClick = { recovery.cancel(state.request) }) { Text(stringResource(R.string.environment_reset_cancel)) }
            }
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
