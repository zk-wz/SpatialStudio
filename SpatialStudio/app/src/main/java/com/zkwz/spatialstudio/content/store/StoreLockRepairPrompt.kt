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
internal fun StoreLockRepairPrompt(state: StoreTxState, controller: StoreController) {
    if (state.phase !in setOf("LockRepairConfirmation", "RepairingLock", "LockRepairFailed")) return
    val running = state.phase == "RepairingLock"
    WorkspaceAlertDialog(onDismissRequest = { if (!running) controller.dismissLockRepair(state.requestToken) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.management_lock_repair_title))
            ManagementBody(stringResource(when (state.phase) {
                "RepairingLock" -> R.string.management_lock_repair_running
                "LockRepairFailed" -> when (state.lockRepairFailure) {
                    LockRepairFailure.IN_USE -> R.string.management_lock_repair_busy
                    LockRepairFailure.INSPECTION_UNAVAILABLE -> R.string.management_lock_repair_inspection
                    LockRepairFailure.LOCK_CHANGED -> R.string.management_lock_repair_changed
                    LockRepairFailure.PERMISSION_DENIED -> R.string.management_lock_repair_permission
                    LockRepairFailure.SERVICE_UNAVAILABLE -> R.string.management_lock_repair_service
                    LockRepairFailure.RECOVERY_REQUIRED -> R.string.management_lock_repair_recovery
                    else -> R.string.management_lock_repair_failed
                }
                else -> R.string.management_lock_repair_question
            }))
            if (running) CircularProgressIndicator()
            else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                WorkspaceButton(onClick = { controller.confirmLockRepair(state.requestToken) }) {
                    Text(stringResource(if (state.phase == "LockRepairFailed") R.string.management_capability_retry
                        else R.string.management_lock_repair_confirm))
                }
                WorkspaceButton(onClick = { controller.dismissLockRepair(state.requestToken) }) {
                    Text(stringResource(R.string.management_cancel))
                }
            }
        }
    }
}
