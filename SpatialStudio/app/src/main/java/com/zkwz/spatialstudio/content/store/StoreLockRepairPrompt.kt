package com.zkwz.spatialstudio.content.store

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt

@Composable
internal fun StoreLockRepairPrompt(state: StoreTxState, controller: StoreController) {
    val running = state.phase == "RepairingLock"
    ManagementPrompt(
        title = stringResource(R.string.management_lock_repair_title),
        onDismiss = { controller.dismissLockRepair(state.requestToken) },
        confirmLabel = stringResource(if (state.phase == "LockRepairFailed") R.string.management_capability_retry
            else R.string.management_lock_repair_confirm),
        onConfirm = { controller.confirmLockRepair(state.requestToken) },
        running = running,
    ) {
        ManagementBody(stringResource(when (state.phase) {
            "RepairingLock" -> R.string.management_lock_repair_running
            "LockRepairFailed" -> state.lockRepairFailure.messageResource()
            else -> R.string.management_lock_repair_question
        }))
        if (running) CircularProgressIndicator()
    }
}

internal fun LockRepairFailure?.messageResource(): Int = when (this) {
    LockRepairFailure.IN_USE -> R.string.management_lock_repair_busy
    LockRepairFailure.INSPECTION_UNAVAILABLE -> R.string.management_lock_repair_inspection
    LockRepairFailure.LOCK_CHANGED -> R.string.management_lock_repair_changed
    LockRepairFailure.PERMISSION_DENIED -> R.string.management_lock_repair_permission
    LockRepairFailure.SERVICE_UNAVAILABLE -> R.string.management_lock_repair_service
    LockRepairFailure.RECOVERY_REQUIRED -> R.string.management_lock_repair_recovery
    else -> R.string.management_lock_repair_failed
}
