package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

/** Keep actions visible while long version lists and recovery details scroll independently. */
@Composable
internal fun ManagementPrompt(
    title: String?,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    dismissLabel: String = stringResource(R.string.management_cancel),
    confirmEnabled: Boolean = true,
    confirmTone: ManagementButtonTone = ManagementButtonTone.PRIMARY,
    running: Boolean = false,
    dismissFirst: Boolean = false,
    body: @Composable () -> Unit,
) {
    WorkspaceAlertDialog(onDismissRequest = { if (!running) onDismiss() }) {
        ModelPresentationFrame(title, confirmLabel, dismissLabel, confirmEnabled, running, dismissFirst)
        Column(Modifier.width(520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (title != null) ManagementSubheading(title)
            key(title, running) {
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).workspaceScrollMotion(scroll)
                    .managementScrollbar(scroll).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    body()
                }
            }
            if (!running) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val dismissButton: @Composable () -> Unit = {
                    ManagementButton(onClick = onDismiss) { ManagementControlText(dismissLabel) }
                }
                if (dismissFirst) dismissButton()
                if (confirmLabel != null && onConfirm != null) {
                    ManagementButton(onClick = onConfirm, enabled = confirmEnabled, tone = confirmTone) {
                        ManagementControlText(confirmLabel)
                    }
                }
                if (!dismissFirst) dismissButton()
            }
        }
    }
}
