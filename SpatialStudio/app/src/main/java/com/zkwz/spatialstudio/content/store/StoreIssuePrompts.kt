package com.zkwz.spatialstudio.content.store

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt

@Composable
internal fun ChildProcessLimitPrompt(controller: StoreController, openAdvanced: () -> Unit) {
    val reminders by controller.childProcessLimitReminders.collectAsStateWithLifecycle()
    val reminder = reminders.firstOrNull() ?: return
    val dismiss = { controller.dismissChildProcessLimitReminder(reminder.desktopId) }
    key(reminder.desktopId) {
        ManagementPrompt(
            title = stringResource(R.string.management_subprocess_limit_title),
            onDismiss = dismiss,
            confirmLabel = stringResource(R.string.management_subprocess_limit_view_advanced),
            onConfirm = { dismiss(); openAdvanced() },
            dismissLabel = stringResource(R.string.management_close),
        ) {
            ManagementBody(stringResource(R.string.management_subprocess_limit_reminder, reminder.appName))
        }
    }
}

@Composable
internal fun StoreDownloadRepairPrompt(state: StoreTxState, controller: StoreController) {
    val label = stringResource(R.string.management_redownload)
    ManagementPrompt(
        title = label,
        onDismiss = { controller.dismissRedownload(state.requestToken) },
        confirmLabel = label,
        onConfirm = { controller.confirmRedownload(state.requestToken) },
    ) {
        ManagementBody(stringResource(R.string.management_redownload_question))
    }
}

@Composable
internal fun StoreInstallRepairPrompt(state: StoreTxState, controller: StoreController) {
    ManagementPrompt(
        title = stringResource(R.string.management_install_repair_title),
        onDismiss = { controller.dismissInstallRepair(state.requestToken) },
        confirmLabel = stringResource(R.string.management_lock_repair_confirm),
        onConfirm = { controller.confirmInstallRepair(state.requestToken) },
    ) {
        ManagementBody(stringResource(R.string.management_install_repair_question))
    }
}
