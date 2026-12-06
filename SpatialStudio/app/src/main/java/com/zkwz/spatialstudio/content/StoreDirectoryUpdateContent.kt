package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdate
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdateStage
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import kotlinx.coroutines.delay

@Composable
internal fun StoreDirectoryUpdateContent(update: StoreDirectoryUpdate) {
    val state by update.state.collectAsStateWithLifecycle()
    var cooldownComplete by remember(update, state.nextCheckAt) { mutableStateOf(update.remainingMillis() == 0L) }
    LaunchedEffect(update, state.nextCheckAt) {
        var remaining = update.remainingMillis()
        cooldownComplete = remaining == 0L
        while (remaining > 0) {
            delay(remaining)
            remaining = update.remainingMillis()
        }
        cooldownComplete = true
    }
    ManagementButton(onClick = update::request, enabled = cooldownComplete && state.stage == StoreDirectoryUpdateStage.IDLE) {
        ManagementControlText(stringResource(R.string.management_check_store_update))
    }

    val confirmation = state.stage == StoreDirectoryUpdateStage.AVAILABLE
    val message = when (state.stage) {
        StoreDirectoryUpdateStage.AVAILABLE -> stringResource(R.string.management_store_update_available)
        StoreDirectoryUpdateStage.CURRENT -> stringResource(R.string.management_store_update_current)
        StoreDirectoryUpdateStage.UPDATED -> stringResource(R.string.management_store_update_applied)
        StoreDirectoryUpdateStage.FAILED -> stringResource(R.string.management_store_update_failed)
        else -> return
    }
    val shown = state
    val dismiss = { update.dismiss(shown) }
    WorkspaceAlertDialog(onDismissRequest = dismiss) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.management_store_update_title))
            ManagementBody(message)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (confirmation) {
                    ManagementButton(onClick = { update.confirm(shown) }, tone = ManagementButtonTone.PRIMARY) {
                        ManagementControlText(stringResource(R.string.management_store_update_confirm))
                    }
                }
                ManagementButton(onClick = dismiss) {
                    ManagementControlText(stringResource(if (confirmation) R.string.management_cancel else R.string.management_close))
                }
            }
        }
    }
}
