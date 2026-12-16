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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.CircularProgressIndicator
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
) {
    val pause = when (progress.transfer?.stage) {
        "PausedBackground" -> R.string.environment_paused_background
        "WaitingForNetwork" -> R.string.environment_waiting_network
        "WaitingForForeground" -> R.string.environment_paused_install
        else -> null
    }
    val expandedDescription = stringResource(if (expanded) R.string.environment_panel_expanded else R.string.environment_panel_collapsed)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!expanded && pause == null) InstallationActivity()
            ManagementSubheading(stringResource(pause ?: if (expanded) R.string.environment_update_title
                else R.string.environment_installing), Modifier.weight(1f))
            ManagementButton(onClick = { onExpandedChange(!expanded) },
                modifier = Modifier.semantics { stateDescription = expandedDescription }) {
                ManagementControlText(stringResource(if (expanded) R.string.environment_collapse else R.string.environment_expand))
            }
        }
        ManagementBody(stringResource(R.string.environment_install_notice), Modifier.padding(top = 12.dp))
        AnimatedVisibility(
            visible = expanded && pause == null,
            enter = expandVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                fadeIn(tween(INITIALIZATION_PANEL_MOTION_MS)),
            exit = shrinkVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                fadeOut(tween(INITIALIZATION_PANEL_MOTION_MS)),
        ) {
            InitializationProgressContent(progress)
        }
    }
}

@Composable
private fun InitializationProgressContent(progress: InitializationSnapshot) {
    val transfer = progress.transfer.takeIf { progress.waitingForDownload }
    val preparing = transfer != null && transfer.stage != "Downloading"
    val showProgressBar = !preparing && transfer != null
    val shownFraction = transfer?.let { if (it.total > 0) (it.bytes.toDouble() / it.total).toFloat() else 0f } ?: progress.imageFraction
    val animatedFraction by animateFloatAsState(shownFraction, tween(300), label = "image-byte-progress")
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(
                text = when {
                    preparing -> stringResource(R.string.environment_download_preparing)
                    transfer != null -> stringResource(R.string.environment_download_stage,
                        transfer.bytes / (1024 * 1024), transfer.total / (1024 * 1024), transfer.part, transfer.parts)
                    else -> stringResource(R.string.environment_components_stage)
                },
                modifier = Modifier.weight(1f),
            )
            if (preparing) {
                InstallationActivity()
            } else if (showProgressBar) {
                ManagementSubheading(stringResource(R.string.environment_image_percent, (shownFraction * 100).toInt()))
            } else {
                InstallationActivity()
                ManagementSubheading(stringResource(R.string.environment_components_count, progress.completed, progress.segments.size))
            }
        }
        if (showProgressBar) {
            val motion = rememberInfiniteTransition(label = "image-active")
            val activityAlpha by motion.animateFloat(0.65f, 1f,
                infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "image-active-alpha")
            LinearProgressIndicator(
                progress = { animatedFraction },
                modifier = Modifier.fillMaxWidth().height(10.dp).graphicsLayer { alpha = activityAlpha },
            )
        }
    }
}

@Composable
private fun InstallationActivity() {
    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
}
