package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.rootfs.InitializationStage

internal const val INITIALIZATION_PANEL_MOTION_MS = 260

/** Visibility is presentation state only; installation remains owned by the workflow. */
@Composable
fun InitializationProgressPanel(
    progress: InitializationSnapshot,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    updating: Boolean = false,
) {
    val pause = when (progress.transfer?.stage) {
        "PausedBackground" -> R.string.environment_paused_background
        "WaitingForNetwork" -> R.string.environment_waiting_network
        "WaitingForForeground" -> R.string.environment_paused_install
        else -> null
    }
    val image = progress.stage == InitializationStage.IMAGE && !updating
    val ink = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary
    val width by animateDpAsState(
        if (expanded) 740.dp else 660.dp,
        tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), label = "initialization-panel-width",
    )
    val expandedDescription = stringResource(if (expanded) R.string.environment_panel_expanded else R.string.environment_panel_collapsed)
    // design-style: design-surface initialization-progress-panel
    Column(
        modifier = modifier.widthIn(max = 800.dp).width(width)
            .clip(RoundedCornerShape(20.dp))
            .background(com.zkwz.spatialstudio.windowhost.workspaceComponentColors().fillSecondary.copy(alpha = 0.88f))
            .padding(24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!expanded && pause == null) InstallationActivity()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when {
                        pause != null -> stringResource(pause)
                        !expanded -> stringResource(R.string.environment_installing)
                        updating -> stringResource(R.string.environment_update_title)
                        else -> stringResource(R.string.environment_prepare_title, if (image) 1 else 2)
                    },
                    fontSize = if (compact || !expanded) 24.sp else 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                )
            }
            Button(
                onClick = { onExpandedChange(!expanded) },
                modifier = Modifier.height(48.dp).widthIn(min = 84.dp).semantics { stateDescription = expandedDescription },
                size = ButtonDefaults.Small,
                colors = ButtonDefaults.buttonColors(containerColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().fillLight.copy(alpha = 0f), contentColor = ink),
            ) {
                Text(stringResource(if (expanded) R.string.environment_collapse else R.string.environment_expand))
            }
        }
        Text(
            stringResource(R.string.environment_install_notice),
            modifier = Modifier.padding(top = 12.dp),
            fontSize = 16.sp,
            color = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelSecondary,
        )
        AnimatedVisibility(
            visible = expanded && pause == null,
            enter = expandVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                fadeIn(tween(INITIALIZATION_PANEL_MOTION_MS)),
            exit = shrinkVertically(tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                fadeOut(tween(INITIALIZATION_PANEL_MOTION_MS)),
        ) {
            InitializationProgressContent(progress, image, compact)
        }
    }
}

@Composable
private fun InitializationProgressContent(progress: InitializationSnapshot, image: Boolean, compact: Boolean) {
    val ink = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary
    val transfer = progress.transfer.takeIf { progress.waitingForDownload }
    val preparing = transfer != null && transfer.stage != "Downloading"
    val showProgressBar = !preparing && (image || transfer != null)
    val shownFraction = transfer?.let { if (it.total > 0) (it.bytes.toDouble() / it.total).toFloat() else 0f } ?: progress.imageFraction
    val animatedFraction by animateFloatAsState(shownFraction, tween(300), label = "image-byte-progress")
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = when {
                    preparing -> stringResource(R.string.environment_download_preparing)
                    transfer != null -> stringResource(R.string.environment_download_stage,
                        transfer.bytes / (1024 * 1024), transfer.total / (1024 * 1024), transfer.part, transfer.parts)
                    else -> stringResource(if (image) R.string.environment_image_stage else R.string.environment_components_stage)
                },
                modifier = Modifier.weight(1f),
                fontSize = if (compact) 22.sp else 24.sp,
                color = ink,
            )
            if (preparing) {
                InstallationActivity()
            } else if (showProgressBar) {
                Text(stringResource(R.string.environment_image_percent, (shownFraction * 100).toInt()),
                    fontSize = if (compact) 24.sp else 28.sp, fontWeight = FontWeight.SemiBold, color = ink)
            } else {
                InstallationActivity()
                Text(stringResource(R.string.environment_components_count, progress.completed, progress.segments.size),
                    fontSize = if (compact) 28.sp else 32.sp, fontWeight = FontWeight.SemiBold, color = ink)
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
