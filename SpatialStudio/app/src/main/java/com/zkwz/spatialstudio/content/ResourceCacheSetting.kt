package com.zkwz.spatialstudio.content

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog

@Composable
internal fun ResourceCacheSetting(graph: AppGraph) {
    val controller = graph.resourceCache
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    LaunchedEffect(controller) { controller.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.resource_cache_title))
        ManagementBody(stringResource(R.string.resource_cache_help))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(stringResource(R.string.resource_cache_usage, size(state.bytes)), Modifier.weight(1f))
            ManagementButton(enabled = !state.working && state.confirmation == null && state.clearable,
                onClick = controller::requestRelease) { Text(stringResource(R.string.resource_cache_release)) }
        }
        val error = when (state.message) {
            "busy" -> R.string.resource_cache_busy
            "release_failed" -> R.string.resource_cache_release_error
            "operation_failed" -> R.string.resource_cache_operation_error
            else -> null
        }
        error?.let { ManagementBody(stringResource(it)) }
    }
    state.confirmation?.let { confirmation ->
        WorkspaceAlertDialog(onDismissRequest = { controller.cancelRelease(confirmation) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(stringResource(R.string.resource_cache_release_title))
                ManagementBody(stringResource(R.string.resource_cache_release_warning, size(confirmation.bytes)))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick = { controller.confirmRelease(confirmation) }) { Text(stringResource(R.string.resource_cache_release_confirm)) }
                    ManagementButton(onClick = { controller.cancelRelease(confirmation) }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
        }
    }
}
