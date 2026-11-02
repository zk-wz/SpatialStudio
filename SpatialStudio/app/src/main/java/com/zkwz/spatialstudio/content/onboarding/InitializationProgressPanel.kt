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
import com.pico.spatial.ui.design.Button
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
    val image = progress.stage == InitializationStage.IMAGE && !updating
    val ink = PicoTheme.colorScheme.labelPrimary
    val width by animateDpAsState(
        if (expanded) 740.dp else 660.dp,
        tween(INITIALIZATION_PANEL_MOTION_MS, easing = FastOutSlowInEasing), label = "initialization-panel-width",
    )
    val expandedDescription = stringResource(if (expanded) R.string.environment_panel_expanded else R.string.environment_panel_collapsed)
    // design-style: design-surface initialization-progress-panel
    Column(
        modifier = modifier.widthIn(max = 800.dp).width(width)
            .clip(RoundedCornerShape(20.dp))
            .background(PicoTheme.colorScheme.fillSecondary.copy(alpha = 0.88f))
            .padding(24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!expanded) InstallationActivity()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when {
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
                colors = ButtonDefaults.buttonColors(containerColor = PicoTheme.colorScheme.fillLight.copy(alpha = 0f), contentColor = ink),
            ) {
                Text(stringResource(if (expanded) R.string.environment_collapse else R.string.environment_expand))
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.environment_install_notice), fontSize = 20.sp,
                fontWeight = FontWeight.Bold, color = PicoTheme.colorScheme.error)
            Text(stringResource(R.string.environment_interruption_warning), fontSize = 18.sp,
                lineHeight = 26.sp, color = ink)
        }
        AnimatedVisibility(
            visible = expanded,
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
    val ink = PicoTheme.colorScheme.labelPrimary
    val animatedFraction by animateFloatAsState(progress.imageFraction, tween(300), label = "image-byte-progress")
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(if (image) R.string.environment_image_stage else R.string.environment_components_stage),
                modifier = Modifier.weight(1f),
                fontSize = if (compact) 22.sp else 24.sp,
                color = ink,
            )
            if (image) {
                Text(stringResource(R.string.environment_image_percent, (progress.imageFraction * 100).toInt()),
                    fontSize = if (compact) 24.sp else 28.sp, fontWeight = FontWeight.SemiBold, color = ink)
            } else {
                InstallationActivity()
                Text(stringResource(R.string.environment_components_count, progress.completed, progress.segments.size),
                    fontSize = if (compact) 28.sp else 32.sp, fontWeight = FontWeight.SemiBold, color = ink)
            }
        }
        if (image) {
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
