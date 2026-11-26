package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Text

internal data class ShellNotificationKey(val id: Long)
internal object ShellNotificationLayout {
    val width = 300.dp
    val height = 68.dp
    const val widthM = .30f
}

/** Fixed Stage pose and lifetime; the caller owns the lease, never a business window. */
internal class ShellNotification(val key: ShellNotificationKey, val slot: Int, val title: String,
    val message: String?, val durationMillis: Long?) {
    var pose by mutableStateOf<ShellPose?>(null)
    var shownAt: Long? = null
}

internal class ShellNotifications(private val scene: ImmersiveScene) : AutoCloseable {
    val entries = mutableStateListOf<ShellNotification>()
    private var serial = 0L

    fun show(title: String, message: String? = null, durationMillis: Long? = null): AutoCloseable {
        val slot = generateSequence(0) { it + 1 }.first { candidate -> entries.none { it.slot == candidate } }
        val item = ShellNotification(ShellNotificationKey(++serial), slot, title, message, durationMillis)
        entries.add(item)
        return AutoCloseable { dismiss(item) }
    }

    fun tick(timeNanos: Long) {
        for (item in entries.toList()) {
            if (item.pose == null) {
                val head = scene.placementPose() ?: continue
                val eye = scene.owner.convertPositionFrom(head.position, null)
                val position = scene.owner.convertPositionFrom(head.position +
                    head.rotation.rotateVector(Vector3(0f, .56f - .11f * item.slot, -1.45f)), null)
                val rotation = scene.spatialFacing(position, eye, head) ?: scene.owner.convertRotationFrom(head.rotation, null)
                item.pose = ShellPose(position, rotation)
            }
            // A timed notice gets its full duration after its real texture has been committed.
            val duration = item.durationMillis ?: continue
            val shown = item.shownAt ?: if (scene.hostRasters[item.key]?.framePrepared == true)
                timeNanos.also { item.shownAt = it } else continue
            if (timeNanos - shown >= duration * 1_000_000L) dismiss(item)
        }
    }

    private fun dismiss(item: ShellNotification) {
        if (entries.remove(item)) scene.setPanelVisibility(item.key, false)
    }

    override fun close() {
        entries.toList().forEach(::dismiss)
    }
}

private object ShellNotificationColors {
    val Background = Color(0xF21D2A38) // design-style: fixed-figma-color system-notice-dark
    val Accent = Color(0xFF8CD9FF) // design-style: fixed-figma-color system-notice-accent
    val Title = Color(0xFFF4F8FA) // design-style: fixed-figma-color system-notice-title
    val Message = Color(0xFFBFD5E3) // design-style: fixed-figma-color system-notice-message
}

@Composable
internal fun ShellNotificationSurface(scene: ImmersiveScene, notification: ShellNotification) {
    val raster = rememberModelHostRaster(scene, notification.key, null, inputEnabled = false)
    val visual = remember { ModelOcclusionVisual() }
    ModelRasterScope(raster) {
        Row(Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { 1f }
            .background(ShellNotificationColors.Background, RoundedCornerShape(34.dp))
            .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(ShellNotificationColors.Accent, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(notification.title, color = ShellNotificationColors.Title, fontSize = 16.sp,
                    lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                notification.message?.let {
                    Text(it, color = ShellNotificationColors.Message, fontSize = 13.sp, lineHeight = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
