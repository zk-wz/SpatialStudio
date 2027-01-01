package com.zkwz.spatialstudio.content

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph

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
        SettingsActionRow(stringResource(R.string.resource_cache_usage, size(state.bytes))) {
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
        ManagementPrompt(
            title = stringResource(R.string.resource_cache_release_title),
            onDismiss = { controller.cancelRelease(confirmation) },
            confirmLabel = stringResource(R.string.resource_cache_release_confirm),
            onConfirm = { controller.confirmRelease(confirmation) },
        ) {
            ManagementBody(stringResource(R.string.resource_cache_release_warning, size(confirmation.bytes)))
        }
    }
}
