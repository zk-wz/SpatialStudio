package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.tracking.hmd.HMDPose
import kotlin.math.cos
import kotlin.math.sqrt

internal data class ShellNotificationKey(val id: Long)
internal object ShellNotificationLayout {
    val width = 300.dp
    val height = 68.dp
    const val widthM = .30f
}

/** Stable world-space slot until a sustained departure from its head-relative direction. */
internal object ShellNotificationMotion {
    const val driftDwellNanos = 750_000_000L
    private val driftCosine = cos(Math.toRadians(25.0)).toFloat()
    fun offset(slot: Int) = Vector3(0f, .56f - .11f * slot, -1.45f)

    // Both vectors are in the current head-local coordinate space. Comparing rays instead
    // of positions makes the threshold angular and includes head translation as well as rotation.
    fun outsideDirection(actual: Vector3, slot: Int): Boolean = outsideDirection(actual, offset(slot))

    fun outsideDirection(actual: Vector3, ideal: Vector3): Boolean {
        fun dot(a: Vector3, b: Vector3) = a.x*b.x + a.y*b.y + a.z*b.z
        return dot(actual, ideal) < driftCosine * sqrt(dot(actual, actual) * dot(ideal, ideal))
    }

    fun fade(from: Float, to: Float, elapsedNanos: Long, durationMillis: Long): Float {
        val t = (elapsedNanos / (durationMillis * 1_000_000f)).coerceIn(0f, 1f)
        return from + (to - from) * t*t*(3f - 2f*t)
    }
}

internal enum class ShellNotificationPhase { WAITING_FRAME, ENTERING, VISIBLE, RELOCATING, REPOSITION, EXITING }

/** The caller owns the lease; the Stage frame clock owns pose, lifetime and visual opacity. */
internal class ShellNotification(val key: ShellNotificationKey, val slot: Int, val title: String,
    val message: String?, val durationMillis: Long?, val sceneDownload: State<Float?>? = null) {
    var pose by mutableStateOf<ShellPose?>(null)
    var shownAt: Long? = null
    var outsideSince: Long? = null
    var dismissRequested = false
    var phase = ShellNotificationPhase.WAITING_FRAME
        private set
    var alpha = 0f
        private set
    private var phaseStarted = 0L
    private var phaseFrom = 0f

    fun begin(next: ShellNotificationPhase, time: Long) {
        phase = next
        phaseStarted = time
        phaseFrom = alpha
    }

    fun animate(time: Long, target: Float, durationMillis: Long): Boolean {
        alpha = ShellNotificationMotion.fade(phaseFrom, target, time - phaseStarted, durationMillis)
        return alpha == target
    }
}

internal class ShellNotifications(private val scene: ImmersiveScene) : AutoCloseable {
    val entries = mutableStateListOf<ShellNotification>()
    private var serial = 0L

    fun show(title: String, message: String? = null, durationMillis: Long? = null,
        sceneDownload: State<Float?>? = null): AutoCloseable {
        val slot = generateSequence(0) { it + 1 }.first { candidate -> entries.none { it.slot == candidate } }
        val item = ShellNotification(ShellNotificationKey(++serial), slot, title, message, durationMillis,sceneDownload)
        entries.add(item)
        return AutoCloseable { item.dismissRequested = true }
    }

    private fun poseFor(head: HMDPose, slot: Int): ShellPose {
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val position = scene.owner.convertPositionFrom(head.position +
            head.rotation.rotateVector(ShellNotificationMotion.offset(slot)), null)
        val rotation = scene.spatialFacing(position, eye, head) ?: scene.owner.convertRotationFrom(head.rotation, null)
        return ShellPose(position, rotation)
    }

    fun tick(timeNanos: Long) {
        if (entries.isEmpty()) return
        val head = scene.placementPose()
        val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val enterMillis = if (reducedMotion) 90L else 240L
        val exitMillis = if (reducedMotion) 90L else 180L
        for (item in entries.toList()) {
            val duration = item.durationMillis
            val expired = duration != null && item.shownAt?.let { timeNanos - it >= duration * 1_000_000L } == true
            if ((item.dismissRequested || expired) && item.phase != ShellNotificationPhase.EXITING) {
                if (item.alpha == 0f) {
                    remove(item)
                    continue
                }
                item.begin(ShellNotificationPhase.EXITING, timeNanos)
            }
            when (item.phase) {
                ShellNotificationPhase.WAITING_FRAME -> {
                    if (item.pose == null && head != null) item.pose = poseFor(head, item.slot)
                    // Never reveal a blank attachment; timed notices still start at the real commit.
                    if (scene.hostRasters[item.key]?.framePrepared == true) {
                        item.shownAt = timeNanos
                        item.begin(ShellNotificationPhase.ENTERING, timeNanos)
                    }
                }
                ShellNotificationPhase.ENTERING -> {
                    if (item.animate(timeNanos, 1f, enterMillis)) item.begin(ShellNotificationPhase.VISIBLE, timeNanos)
                }
                ShellNotificationPhase.VISIBLE -> {
                    val pose = item.pose
                    val outside = if (head != null && pose != null) {
                        val world = scene.owner.convertPositionTo(pose.position, null)
                        val local = head.rotation.conjugate().rotateVector(world - head.position)
                        ShellNotificationMotion.outsideDirection(local, item.slot)
                    } else false
                    if (!outside) item.outsideSince = null
                    else {
                        val since = item.outsideSince ?: timeNanos.also { item.outsideSince = it }
                        if (timeNanos - since >= ShellNotificationMotion.driftDwellNanos) {
                            item.outsideSince = null
                            item.begin(ShellNotificationPhase.RELOCATING, timeNanos)
                        }
                    }
                }
                ShellNotificationPhase.RELOCATING -> {
                    // Keep one frame fully transparent before changing the actual pose.
                    if (item.animate(timeNanos, 0f, exitMillis)) item.begin(ShellNotificationPhase.REPOSITION, timeNanos)
                }
                ShellNotificationPhase.REPOSITION -> {
                    if (head != null) {
                        item.pose = poseFor(head, item.slot)
                        item.begin(ShellNotificationPhase.ENTERING, timeNanos)
                    }
                }
                ShellNotificationPhase.EXITING -> {
                    if (item.animate(timeNanos, 0f, exitMillis)) remove(item)
                }
            }
        }
    }

    fun pauseTracking() { entries.forEach { it.outsideSince = null } }

    private fun remove(item: ShellNotification) {
        if (entries.remove(item)) scene.setPanelVisibility(item.key, false)
    }

    override fun close() {
        entries.toList().forEach(::remove)
    }
}

internal object ShellNotificationColors {
    val Accent = Color(0xFF8CD9FF) // design-style: fixed-figma-color system-notice-accent
    val Title = Color(0xFFF4F8FA) // design-style: fixed-figma-color system-notice-title
    val Message = Color(0xFFE1EDF4) // design-style: fixed-figma-color system-notice-message
}

@Composable
internal fun ShellNotificationSurface(scene: ImmersiveScene, notification: ShellNotification) {
    val raster = rememberModelHostRaster(scene, notification.key, null, inputEnabled = false)
    val visual = remember { ModelOcclusionVisual() }
    val download=notification.sceneDownload?.value
    ModelRasterScope(raster) {
        ModelPresentationFrame(download)
        Row(Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { notification.alpha }
            .workspaceClearGlassBackground(34.dp, style = WorkspaceGlassStyle.NOTICE)
            .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(ShellNotificationColors.Accent, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(if(download!=null)stringResource(R.string.system_scene_downloading,(download*100).toInt()) else notification.title, color = ShellNotificationColors.Title, fontSize = 16.sp,
                    style = PicoTheme.typography.titleSmall.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
                    lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                if(download!=null)LinearProgressIndicator(progress={download},modifier=Modifier.fillMaxWidth().padding(top=5.dp))
                else notification.message?.let {
                    Text(it, color = ShellNotificationColors.Message, fontSize = 13.sp, lineHeight = 17.sp,
                        style = PicoTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 2f)),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
