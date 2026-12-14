package com.zkwz.spatialstudio.content.store

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementSubheading
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceButton

@Composable
internal fun ChildProcessLimitPrompt(controller: StoreController, openAdvanced: () -> Unit) {
    val reminders by controller.childProcessLimitReminders.collectAsStateWithLifecycle()
    val reminder = reminders.firstOrNull() ?: return
    val dismiss = { controller.dismissChildProcessLimitReminder(reminder.desktopId) }
    key(reminder.desktopId) {
        WorkspaceAlertDialog(onDismissRequest = dismiss) {
            Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ManagementSubheading(stringResource(R.string.management_subprocess_limit_title))
                ManagementBody(stringResource(R.string.management_subprocess_limit_reminder, reminder.appName))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WorkspaceButton(onClick = {
                        dismiss()
                        openAdvanced()
                    }) {
                        Text(stringResource(R.string.management_subprocess_limit_view_advanced))
                    }
                    WorkspaceButton(onClick = dismiss) { Text(stringResource(R.string.management_close)) }
                }
            }
        }
    }
}

@Composable
internal fun StoreDownloadRepairPrompt(state: StoreTxState, controller: StoreController) {
    if (state.phase != "DownloadRepairConfirmation") return
    WorkspaceAlertDialog(onDismissRequest = { controller.dismissRedownload(state.requestToken) }) {
        Column(Modifier.widthIn(max = 620.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.management_redownload))
            ManagementBody(stringResource(R.string.management_redownload_question))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                WorkspaceButton(onClick = { controller.confirmRedownload(state.requestToken) }) {
                    Text(stringResource(R.string.management_redownload))
                }
                WorkspaceButton(onClick = { controller.dismissRedownload(state.requestToken) }) {
                    Text(stringResource(R.string.management_cancel))
                }
            }
        }
    }
}
