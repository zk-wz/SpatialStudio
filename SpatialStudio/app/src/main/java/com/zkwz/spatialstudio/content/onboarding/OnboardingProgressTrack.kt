package com.zkwz.spatialstudio.content.onboarding

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.CircularProgressDefaults
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.rootfs.InitializationStage
import kotlinx.coroutines.delay

/** Each ring gives equal space to acquiring the archive and applying it. Never advances on a timer. */
internal fun InitializationSnapshot.nodeFraction(): Float {
    if (stage == InitializationStage.IMAGE) {
        if (imageTotal > 0) return (1f + imageFraction) / 2f
        val source = transfer ?: return 0f
        return when {
            source.stage == "Assembling" || source.stage == "Caching" -> .5f
            source.total > 0 -> (source.bytes.toDouble() / source.total).toFloat() / 2f
            else -> 0f
        }
    }
    val done = completed
    if (done == 0 && current == null) {
        return (componentDownloadFraction + componentUnpackFraction / (segments.size + 1)) / 2f
    }
    val copying = if (totalBytes > 0) (bytes.toDouble() / totalBytes).toFloat() else 0f
    return .5f + .5f * (1 + done + copying) / (1 + segments.size)
}

@Composable
internal fun OnboardingProgressTrack(
    progress: InitializationSnapshot,
    awaitingAccount: Boolean,
    ready: Boolean,
    prominent: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale = if (prominent) 1.5f else 1f
    val textSize = 20.sp * scale
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    val image = progress.stage == InitializationStage.IMAGE
    val system = stringResource(R.string.environment_node_system)
    val components = stringResource(R.string.environment_node_components)
    val fraction = progress.nodeFraction().coerceAtMost(.999f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp * scale)) {
        Box(Modifier.width(480.dp * scale)) {
            Canvas(Modifier.matchParentSize()) {
                val y = NodeDiameter.toPx() * scale / 2
                val gap = y + 10.dp.toPx() * scale
                drawLine(ink.copy(alpha = if (image) .32f else .72f), Offset(size.width / 4 + gap, y),
                    Offset(size.width * .75f - gap, y), 2.dp.toPx() * scale, StrokeCap.Round)
            }
            Row(Modifier.fillMaxWidth()) {
                ProgressNode(system, done = !image || ready, active = image, fraction, scale, Modifier.weight(1f))
                ProgressNode(components, done = ready, active = !image, fraction, scale, Modifier.weight(1f))
            }
        }
        val transfer = progress.transfer
        // Component prefetch can report bytes while the base system is still being extracted.
        val prefetching = image && transfer != null && !progress.waitingForDownload
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp * scale)) {
            val message = when {
                ready -> stringResource(R.string.onboarding_ready)
                awaitingAccount && progress.imageTotal > 0 -> stringResource(R.string.environment_wait_account)
                prefetching -> stringResource(R.string.environment_image_stage)
                transfer?.stage == "Downloading" -> stringResource(R.string.environment_downloading,
                    if (image) system else components, transfer.bytes / MIB, transfer.total / MIB)
                else -> progressMessage(progress)
            }
            Text(message, fontSize = textSize, color = ink)
            if (!ready && transfer?.stage == "Downloading") {
                if (!prefetching && transfer.parts > 1) Text(stringResource(R.string.environment_volume, transfer.part, transfer.parts),
                    fontSize = textSize, color = ink.copy(alpha = .8f))
                DownloadSpeed(transfer.bytes, transfer.total, transfer.part, textSize, prefetching)
            } else if (prefetching && (transfer?.stage == "WaitingForNetwork" || transfer?.stage == "PausedBackground")) {
                Text(progressMessage(progress), fontSize = textSize, color = ink.copy(alpha = .8f))
            }
        }
    }
}

private val NodeDiameter = 46.dp
private const val MIB = 1024L * 1024

@Composable
private fun ProgressNode(title: String, done: Boolean, active: Boolean, fraction: Float, scale: Float, modifier: Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    val diameter = NodeDiameter * scale
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp * scale)) {
        Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
            when {
                done -> SuccessMark(diameter, animated = true)
                active -> {
                    val animated = animateFloatAsState(fraction, tween(180), label = "environment-step")
                    CircularProgressIndicator(
                        progress = { animated.value },
                        modifier = Modifier.semantics { contentDescription = title },
                        progressSize = CircularProgressDefaults.circleProgressSize(size = diameter),
                        strokeWidth = 3.dp * scale,
                        colors = CircularProgressDefaults.circleProgressColors(
                            indicatorColor = ink, backgroundColor = ink.copy(alpha = .25f)),
                    )
                    Text(stringResource(R.string.environment_image_percent, (fraction * 100).toInt()),
                        fontSize = 14.sp * scale, fontWeight = FontWeight.SemiBold, color = ink)
                }
                else -> Canvas(Modifier.size(12.dp * scale)) { drawCircle(ink.copy(alpha = .45f)) }
            }
        }
        Text(title, fontSize = 20.sp * scale, fontWeight = FontWeight.Medium,
            color = if (active || done) ink else ink.copy(alpha = .65f))
    }
}

@Composable
internal fun progressMessage(progress: InitializationSnapshot): String {
    val message = when (progress.transfer?.stage) {
        "PausedBackground" -> R.string.environment_paused_background
        "WaitingForNetwork" -> R.string.environment_waiting_network
        "WaitingForForeground" -> R.string.environment_paused_install
        "Importing" -> R.string.environment_importing
        "Unpacking" -> R.string.environment_unpacking
        "Verifying" -> R.string.environment_verifying
        "Assembling" -> R.string.environment_assembling
        "Caching" -> R.string.environment_caching
        else -> when {
            progress.stage == InitializationStage.IMAGE && progress.imageTotal > 0 -> R.string.environment_image_stage
            else -> return progress.current?.title ?: stringResource(R.string.environment_download_preparing)
        }
    }
    return stringResource(message)
}

/** Sample the live transfer only. Resumed bytes are the baseline, not newly received traffic. */
@Composable
private fun DownloadSpeed(bytes: Long, total: Long, part: Int, textSize: TextUnit, background: Boolean) {
    val received by rememberUpdatedState(bytes)
    var rate by remember(total, part) { mutableLongStateOf(DownloadRate.PENDING) }
    LaunchedEffect(total, part) {
        val window = DownloadRate(received, SystemClock.elapsedRealtime())
        while (true) {
            delay(DownloadRate.INTERVAL_MS)
            rate = window.sample(received, SystemClock.elapsedRealtime())
        }
    }
    val context = LocalContext.current
    val speed = if (rate == DownloadRate.PENDING) "—" else stringResource(R.string.environment_download_speed,
        remember(context, rate) { Formatter.formatShortFileSize(context, rate) })
    Text(if (background) stringResource(R.string.environment_background_download_speed, speed) else speed, fontSize = textSize,
        fontWeight = FontWeight.SemiBold, color = PicoTheme.colorScheme.labelPrimaryLight)
}
