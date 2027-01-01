package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zkwz.spatialstudio.content.ManagementActivity
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementButton
import com.zkwz.spatialstudio.content.ManagementControlText
import com.zkwz.spatialstudio.content.ManagementSubheading

internal const val INITIALIZATION_PANEL_MOTION_MS = 260

/** Visibility is presentation state only; installation remains owned by the workflow. */
@Composable
fun InitializationProgressPanel(
    progress: InitializationSnapshot,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    failed: Boolean = progress.failed,
) {
    val transfer = progress.transfer
    val paused = transfer?.stage in setOf("PausedBackground", "WaitingForNetwork", "WaitingForForeground")
    val downloading = !failed && progress.waitingForDownload && transfer?.stage == "Downloading"
    val details = !paused && (downloading || progress.segments.isNotEmpty())
    val stage = when {
        failed -> progress.current?.title ?: stringResource(R.string.environment_progress)
        downloading -> stringResource(R.string.environment_download_title)
        else -> progressMessage(progress)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!failed && !paused) ManagementActivity()
            ManagementSubheading(stage, Modifier.weight(1f))
            if (details) {
                val description = stringResource(if (expanded) R.string.environment_panel_expanded else R.string.environment_panel_collapsed)
                ManagementButton(onClick = { onExpandedChange(!expanded) },
                    modifier = Modifier.semantics { stateDescription = description }) {
                    ManagementControlText(stringResource(if (expanded) R.string.environment_collapse else R.string.environment_expand))
                }
            }
        }
        AnimatedVisibility(
            visible = expanded && details,
            enter = expandVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                fadeIn(tween(INITIALIZATION_PANEL_MOTION_MS)),
            exit = shrinkVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                fadeOut(tween(INITIALIZATION_PANEL_MOTION_MS)),
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (downloading) {
                    val fraction = if (transfer.total > 0) (transfer.bytes.toDouble() / transfer.total).toFloat() else 0f
                    ProgressDetail(stringResource(R.string.environment_download_stage,
                        transfer.bytes / (1024 * 1024), transfer.total / (1024 * 1024), transfer.part, transfer.parts),
                        stringResource(R.string.environment_image_percent, (fraction * 100).toInt()))
                    DownloadProgress(fraction)
                } else if (progress.segments.isNotEmpty()) {
                    ProgressDetail(stringResource(R.string.environment_components_completed),
                        stringResource(R.string.environment_components_count, progress.completed, progress.segments.size))
                }
            }
        }
        if (!failed && !paused) ManagementBody(stringResource(R.string.environment_install_notice), Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun ProgressDetail(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementBody(label, Modifier.weight(1f))
        ManagementBody(value)
    }
}

@Composable
private fun DownloadProgress(fraction: Float) {
    val animatedFraction by animateFloatAsState(fraction, tween(300), label = "image-byte-progress")
    val motion = rememberInfiniteTransition(label = "image-active")
    val activityAlpha by motion.animateFloat(0.65f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "image-active-alpha")
    LinearProgressIndicator(
        progress = { animatedFraction },
        modifier = Modifier.fillMaxWidth().height(10.dp).graphicsLayer { alpha = activityAlpha },
    )
}
