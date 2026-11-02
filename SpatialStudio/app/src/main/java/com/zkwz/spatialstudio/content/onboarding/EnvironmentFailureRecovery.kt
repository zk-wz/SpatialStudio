package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.tools.EnvironmentRecoveryPhase
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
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
    val phrase = stringResource(R.string.environment_reset_phrase)
    val failed = install.phase in setOf(RootfsInstallPhase.FAILED, RootfsInstallPhase.PREPARE_FAILED,
        RootfsInstallPhase.REFRESH_FAILED, RootfsInstallPhase.CANCELLED)
    LaunchedEffect(install.request, failed) {
        val current = recovery.snapshot.value
        if (current.phase != EnvironmentRecoveryPhase.CLEARING && (!failed || current.failureRequest != install.request))
            recovery.cancel(current.request)
        if (failed && recovery.snapshot.value.phase == EnvironmentRecoveryPhase.IDLE)
            recovery.request(install.request, phrase)
    }
    if (state.phase == EnvironmentRecoveryPhase.IDLE) return
    var typed by remember(state.request, state.phase) { mutableStateOf(TextFieldValue()) }
    val clearing = state.phase == EnvironmentRecoveryPhase.CLEARING
    dialog({ if (!clearing) recovery.cancel(state.request) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(when (state.phase) {
                EnvironmentRecoveryPhase.VERIFICATION -> R.string.environment_reset_confirm_title
                EnvironmentRecoveryPhase.CLEARING -> R.string.environment_reset_clearing
                EnvironmentRecoveryPhase.FAILED -> R.string.environment_reset_failed
                else -> R.string.environment_recovery_title
            }), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = PicoTheme.colorScheme.labelPrimary)
            if (clearing) {
                CircularProgressIndicator()
                Text(stringResource(R.string.environment_reset_reopen), color = PicoTheme.colorScheme.labelSecondary)
            } else {
                Text(stringResource(R.string.environment_reset_impact), fontSize = 20.sp,
                    color = PicoTheme.colorScheme.labelPrimary)
                Text(stringResource(R.string.environment_reset_reopen), fontSize = 18.sp,
                    color = PicoTheme.colorScheme.labelSecondary)
                when (state.phase) {
                    EnvironmentRecoveryPhase.VERIFICATION -> {
                        Text(stringResource(R.string.environment_reset_challenge, state.confirmationPhrase),
                            fontSize = 20.sp, color = PicoTheme.colorScheme.labelPrimary)
                        TextField(value = typed, onValueChange = { if (it.text.length <= 64) typed = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true, clearable = false)
                        Button(onClick = { recovery.confirmDeletion(state.request, typed.text) },
                            enabled = typed.text.trim() == state.confirmationPhrase,
                            colors = ButtonDefaults.buttonColors(containerColor = PicoTheme.colorScheme.error,
                                contentColor = PicoTheme.colorScheme.labelPrimary)) {
                            Text(stringResource(R.string.environment_reset_final_action))
                        }
                    }
                    EnvironmentRecoveryPhase.FAILED -> {
                        Text(stringResource(R.string.environment_reset_request_rejected), color = PicoTheme.colorScheme.labelSecondary)
                        Button(onClick = { recovery.request(install.request, phrase) }) {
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
