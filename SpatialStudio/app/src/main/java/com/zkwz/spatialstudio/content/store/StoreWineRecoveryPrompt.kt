package com.zkwz.spatialstudio.content.store

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementSubheading
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceButton

@Composable
internal fun StoreWineRecoveryPrompt(recovery: StoreWineRecovery?, controller: StoreController) {
    if (recovery == null) return
    val running = recovery.phase == StoreWineRecovery.Phase.RUNNING
    WorkspaceAlertDialog(onDismissRequest = { if (!running) controller.dismissWineRecovery(recovery.request) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.management_wine_recovery_title))
            ManagementBody(stringResource(when (recovery.phase) {
                StoreWineRecovery.Phase.CONFIRMATION -> R.string.management_wine_recovery_question
                StoreWineRecovery.Phase.RUNNING -> R.string.management_wine_recovery_running
                StoreWineRecovery.Phase.FAILED -> R.string.management_wine_recovery_failed
            }))
            if (running) CircularProgressIndicator()
            else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                WorkspaceButton(onClick = { controller.confirmWineRecovery(recovery.request) }) {
                    Text(stringResource(R.string.management_confirm))
                }
                WorkspaceButton(onClick = { controller.dismissWineRecovery(recovery.request) }) {
                    Text(stringResource(R.string.management_cancel))
                }
            }
        }
    }
}
