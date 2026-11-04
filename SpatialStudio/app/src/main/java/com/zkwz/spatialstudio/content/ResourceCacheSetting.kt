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
import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch

@Composable
internal fun ResourceCacheSetting(graph: AppGraph) {
    val access by graph.fileAccess.snapshot.collectAsStateWithLifecycle()
    if (!access.granted) return
    val controller = graph.resourceCache
    val state by controller.state.collectAsStateWithLifecycle()
    val preferences by graph.settings.snapshot.collectAsStateWithLifecycle()
    val saving by graph.settings.resourceCacheSaving.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    LaunchedEffect(controller) { controller.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(R.string.resource_cache_title))
        ManagementBody(stringResource(R.string.resource_cache_help))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementBody(stringResource(R.string.resource_cache_enabled))
            WorkspaceSwitch(checked = preferences.values.resourceCacheEnabled,
                enabled = preferences.ready && preferences.writable && !saving,
                onCheckedChange = { graph.settings.saveResourceCacheEnabled(it) })
        }
        if (preferences.values.resourceCacheEnabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementBody(stringResource(R.string.resource_cache_usage,
                    size(state.entries.sumOf { it.privateBytes + it.retainedBytes + it.sharedBytes })), Modifier.weight(1f))
                ManagementButton(enabled = !state.working && state.confirmation == null && state.entries.any { it.releasableBytes > 0 },
                    onClick = { controller.requestRelease() }) { Text(stringResource(R.string.resource_cache_release)) }
            }
            val error = when (state.message) {
                "busy" -> R.string.resource_cache_busy
                "folder_unavailable" -> R.string.resource_cache_unavailable
                "write_failed" -> R.string.resource_cache_write_error
                "release_failed" -> R.string.resource_cache_release_error
                "operation_failed" -> R.string.resource_cache_operation_error
                else -> null
            }
            error?.let { ManagementBody(stringResource(it)) }
        }
    }
    state.confirmation?.let { confirmation ->
        WorkspaceAlertDialog(onDismissRequest = { controller.cancelRelease(confirmation.request) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementSubheading(stringResource(R.string.resource_cache_release_title))
                ManagementBody(stringResource(R.string.resource_cache_release_warning, size(confirmation.bytes)))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick = { controller.confirmRelease(confirmation.request) }) { Text(stringResource(R.string.resource_cache_release_confirm)) }
                    ManagementButton(onClick = { controller.cancelRelease(confirmation.request) }) { Text(stringResource(R.string.management_cancel)) }
                }
            }
        }
    }
}
