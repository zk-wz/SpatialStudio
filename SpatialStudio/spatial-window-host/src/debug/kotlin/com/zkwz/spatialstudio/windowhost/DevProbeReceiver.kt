package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.media.MediaCommand

/**
 * Debug-only smoke driver: opens/closes the placeholder container via
 * `adb shell am broadcast`. Lives in the debug source set, so release builds
 * never contain this class or its manifest entry.
 */
class DevProbeReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_OPEN_TEST_WINDOW = "com.zkwz.spatialstudio.action.OPEN_TEST_WINDOW"
        const val ACTION_CLOSE_TEST_WINDOW = "com.zkwz.spatialstudio.action.CLOSE_TEST_WINDOW"
        const val ACTION_RESTORE_WINDOW = "com.zkwz.spatialstudio.action.RESTORE_WINDOW"
        const val ACTION_SET_VISIBILITY = "com.zkwz.spatialstudio.action.SET_VISIBILITY"
        const val ACTION_INPUT_INJECT = "com.zkwz.spatialstudio.action.INPUT_INJECT"
        const val ACTION_OPEN_MEDIA_CODEC_PROBE =
            "com.zkwz.spatialstudio.action.OPEN_MEDIA_CODEC_PROBE"
        const val ACTION_CLOSE_MEDIA_CODEC_PROBE =
            "com.zkwz.spatialstudio.action.CLOSE_MEDIA_CODEC_PROBE"
        const val ACTION_OPEN_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.OPEN_MEDIA_PLAYER"
        const val ACTION_CONTROL_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER"
        const val ACTION_CAPTURE_MEDIA_FRAME = "com.zkwz.spatialstudio.action.CAPTURE_MEDIA_FRAME"
        const val ACTION_RECREATE_MEDIA_SURFACE = "com.zkwz.spatialstudio.action.RECREATE_MEDIA_SURFACE"
        const val ACTION_CLOSE_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.CLOSE_MEDIA_PLAYER"

        // Linux evdev button codes (matches LinuxContainerActivity)
        private const val BTN_LEFT = 0x110

        @Volatile
        private var lastOpenedWindowId: WindowId? = null
        @Volatile
        private var lastMediaProbeWindowId: WindowId? = null
        @Volatile
        private var lastMediaPlayerWindowId: WindowId? = null
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SpatialWindowHostProvider ?: return
        val host = app.windowHost
        val sink = app.surfaceSink
        when (intent.action) {
            ACTION_OPEN_TEST_WINDOW -> {
                lastOpenedWindowId = host.openLinuxWindow()
            }
            ACTION_CLOSE_TEST_WINDOW -> {
                lastOpenedWindowId?.let { host.closeWindow(it) }
                lastOpenedWindowId = null
            }
            ACTION_RESTORE_WINDOW -> {
                val wid = intent.getStringExtra("window_id") ?: return
                host.restoreWindow(WindowId(wid))
            }
            ACTION_OPEN_MEDIA_CODEC_PROBE -> {
                val mediaPath = intent.getStringExtra("media_path") ?: return
                if (mediaPath.length > 160 ||
                    !mediaPath.startsWith("media-gate/") ||
                    mediaPath.contains("..") ||
                    mediaPath.any { !(it.isLetterOrDigit() || it in "/._-") }
                ) {
                    return
                }
                val runId = (intent.getStringExtra("run_id") ?: "media-probe")
                    .take(96)
                    .filter { it.isLetterOrDigit() || it in "._-" }
                val maxDurationUs = intent.getLongExtra("max_duration_us", 0L)
                    .coerceIn(0L, 3_600_000_000L)
                lastMediaProbeWindowId = host.openMediaCodecProbe(mediaPath, runId, maxDurationUs)
            }
            ACTION_CLOSE_MEDIA_CODEC_PROBE -> {
                lastMediaProbeWindowId?.let { host.closeWindow(it) }
                lastMediaProbeWindowId = null
            }
            ACTION_OPEN_MEDIA_PLAYER -> {
                val mediaPath = intent.getStringExtra("media_path") ?: return
                if (mediaPath.length > 512 ||
                    !mediaPath.startsWith("linux/home/") ||
                    mediaPath.contains("..") ||
                    mediaPath.any { !(it.isLetterOrDigit() || it in "/._- ") }
                ) {
                    return
                }
                val title = intent.getStringExtra("title")?.take(160) ?: mediaPath.substringAfterLast('/')
                lastMediaPlayerWindowId = host.openMediaPlayer(mediaPath, title)
            }
            ACTION_CONTROL_MEDIA_PLAYER -> {
                val id = lastMediaPlayerWindowId ?: return
                val command = when (intent.getStringExtra("command")) {
                    "play" -> MediaCommand.Play
                    "pause" -> MediaCommand.Pause
                    "seek" -> MediaCommand.SeekTo(intent.getLongExtra("position_ms", 0L))
                    "volume" -> MediaCommand.SetVolume(intent.getFloatExtra("volume", 1f))
                    "close" -> MediaCommand.Close
                    else -> return
                }
                host.controlMediaPlayer(id, command)
            }
            ACTION_CAPTURE_MEDIA_FRAME -> {
                val id = lastMediaPlayerWindowId ?: return
                val requestId = probeRequestId(intent) ?: return
                host.captureMediaFrame(id, requestId)
            }
            ACTION_RECREATE_MEDIA_SURFACE -> {
                val id = lastMediaPlayerWindowId ?: return
                val requestId = probeRequestId(intent) ?: return
                host.recreateMediaSurface(id, requestId)
            }
            ACTION_CLOSE_MEDIA_PLAYER -> {
                lastMediaPlayerWindowId?.let { host.closeWindow(it) }
                lastMediaPlayerWindowId = null
            }
            ACTION_INPUT_INJECT -> {
                // deterministic pointer injection for popup-grab tests:
                // kind 0 = motion, 1 = press, 2 = release, 3 = axis
                val wid = intent.getStringExtra("window_id") ?: return
                val id = WindowId(wid)
                val kind = intent.getIntExtra("kind", 0)
                val x = intent.getFloatExtra("x", 0f)
                val y = intent.getFloatExtra("y", 0f)
                val button = intent.getIntExtra("button", BTN_LEFT)
                val now = android.os.SystemClock.uptimeMillis()
                when (kind) {
                    0 -> sink?.onPointerMotion(id, x, y, now)
                    1 -> sink?.onPointerButton(id, button, true, now)
                    2 -> sink?.onPointerButton(id, button, false, now)
                    3 -> sink?.onPointerAxis(id, y, x, PointerAxisSource.WHEEL, now)
                }
                sink?.onPointerFrame(id, now)
            }
        }
    }

    private fun probeRequestId(intent: Intent): String? {
        val requestId = intent.getStringExtra("request_id") ?: return null
        return requestId.takeIf {
            it.length in 1..96 && it.all { character -> character.isLetterOrDigit() || character in "._-" }
        }
    }
}
