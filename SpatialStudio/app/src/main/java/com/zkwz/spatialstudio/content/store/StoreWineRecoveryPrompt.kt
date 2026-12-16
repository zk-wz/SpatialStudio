package com.zkwz.spatialstudio.content.store

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt

@Composable
internal fun StoreWineRecoveryPrompt(recovery: StoreWineRecovery?, controller: StoreController) {
    if (recovery == null) return
    val running = recovery.phase == StoreWineRecovery.Phase.RUNNING
    ManagementPrompt(
        title = stringResource(R.string.management_wine_recovery_title),
        onDismiss = { controller.dismissWineRecovery(recovery.request) },
        confirmLabel = stringResource(R.string.management_confirm),
        onConfirm = { controller.confirmWineRecovery(recovery.request) },
        running = running,
    ) {
        ManagementBody(stringResource(when (recovery.phase) {
            StoreWineRecovery.Phase.CONFIRMATION -> R.string.management_wine_recovery_question
            StoreWineRecovery.Phase.RUNNING -> R.string.management_wine_recovery_running
            StoreWineRecovery.Phase.FAILED -> R.string.management_wine_recovery_failed
        }))
        if (running) CircularProgressIndicator()
    }
}
