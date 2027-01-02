package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.PersistableBundle
import android.view.KeyEvent
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.WindowId
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Owned by one copy event. Serial IO consumers borrow pixels, including across
 * dispatcher hops; a failed decode is not retried by the other consumer. */
internal class ClipboardImage(val bytes: ByteArray, decode: (ByteArray) -> Bitmap?) : AutoCloseable {
    private var load: ((ByteArray) -> Bitmap?)? = decode
    private var bitmap: Bitmap? = null

    fun pixels(): Bitmap? {
        val decode = load ?: return bitmap
        load = null
        return decode(bytes).also { bitmap = it }
    }

    override fun close() {
        load = null
        bitmap?.recycle()
        bitmap = null
    }
}

/** System clipboard projection of Guest copies; the reverse path reads inline text only. */
object ClipboardBridge {
    const val ORIGIN_EXTRA = "com.zkwz.spatialstudio.clip.origin"
    const val MAX_TEXT_BYTES = 64 * 1024
    internal const val GUEST_COPY_TIME_EXTRA = "com.zkwz.spatialstudio.clip.guestCopyTime"

    /** Publish on main; reuse the existing bounded PNG cache and provider for image-only offers. */
    internal suspend fun publishGuestCopy(context: Context, bytes: ByteArray, copiedAt: Long, image: ClipboardImage?) {
        val manager = context.getSystemService(ClipboardManager::class.java)
        var imageFile: java.io.File? = null
        try {
            val clip = if (image != null) {
                val file = withContext(Dispatchers.IO) {
                    val bitmap = image.pixels() ?: return@withContext null
                    ScreenshotStorage.cacheFile(context).also {
                        // Keep ownership even if dispatch back to main is cancelled.
                        imageFile = it
                        ScreenshotStorage.encode(bitmap, it)
                    }
                } ?: return
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.screenshots", file)
                ClipData("Linux", arrayOf("image/png"), ClipData.Item(uri))
            } else {
                val text = boundedText(bytes.toString(Charsets.UTF_8)) ?: return
                ClipData.newPlainText("Linux", text)
            }
            // Android timestamps a mirrored clip at delivery, not at the original copy.
            // Compare original copy times so a slow image cannot replace a later copy.
            val current = manager.primaryClipDescription
            val currentCopyTime = current?.extras?.takeIf { it.containsKey(GUEST_COPY_TIME_EXTRA) }
                ?.getLong(GUEST_COPY_TIME_EXTRA) ?: current?.timestamp
            if (currentCopyTime != null && currentCopyTime > copiedAt) return
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ORIGIN_EXTRA, true)
                putLong(GUEST_COPY_TIME_EXTRA, copiedAt)
            }
            manager.setPrimaryClip(clip)
            imageFile = null // The platform clipboard now references the cache file.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, result = "error",
                fields = mapOf("clipboard" to "guest_publish_failed", "type" to failure.javaClass.simpleName),
            )
        } finally {
            imageFile?.let { file -> withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
        }
    }

    /** Plain Ctrl+V continues through normal key delivery after synchronizing the selection. */
    internal inline fun handleKey(
        context: Context, sink: LinuxSurfaceSink, event: KeyEvent, pressed: Set<Int>,
        hasFocus: () -> Boolean, send: (Int, Boolean) -> Unit,
    ): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val paste = event.keyCode == LinuxKeycodes.KEYCODE_PASTE ||
            (event.isCtrlPressed && event.keyCode == LinuxKeycodes.KEYCODE_V)
        if (down && paste && hasFocus()) offerAndroidClipboard(context, sink)
        val key = when (event.keyCode) {
            LinuxKeycodes.KEYCODE_COPY -> LinuxEvdev.KEY_C
            LinuxKeycodes.KEYCODE_PASTE -> LinuxEvdev.KEY_V
            LinuxKeycodes.KEYCODE_CUT -> LinuxEvdev.KEY_X
            else -> return false
        }
        if (down) sendControlChord(key, pressed, send)
        return true
    }

    private inline fun sendControlChord(key: Int, pressed: Set<Int>, send: (Int, Boolean) -> Unit) {
        val ctrl = LinuxEvdev.KEY_LEFTCTRL
        val held = ctrl in pressed
        if (!held) send(ctrl, true)
        send(key, true)
        send(key, false)
        if (!held) send(ctrl, false)
    }

    /** Offer only to the Guest. A fast suffix can arrive before the prefix modifiers are released. */
    internal fun pasteText(sink: LinuxSurfaceSink, id: WindowId, text: String, pressed: Set<Int>, time: Long) {
        sink.clipboardSet(text, System.currentTimeMillis())
        val modifiers = pressed.filter {
            LinuxKeycodes.isModifier(it) && it != LinuxEvdev.KEY_CAPSLOCK &&
                it != LinuxEvdev.KEY_LEFTCTRL && it != LinuxEvdev.KEY_RIGHTCTRL
        }
        modifiers.asReversed().forEach { sink.onKey(id, it, false, time) }
        sendControlChord(LinuxEvdev.KEY_V, pressed) { code, down -> sink.onKey(id, code, down, time) }
        modifiers.forEach { sink.onKey(id, it, true, time) }
    }

    private fun offerAndroidClipboard(context: Context, sink: LinuxSurfaceSink) {
        runCatching {
            val clip = context.getSystemService(ClipboardManager::class.java) ?: return
            val data = clip.primaryClip ?: return
            val text = ClipboardBridge.textForGuest(data) ?: return
            sink.clipboardSet(text, data.description.timestamp)
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                fields = mapOf(
                    "clipboard" to "set",
                    "mime" to "text/plain",
                    "bytes" to text.toByteArray(Charsets.UTF_8).size.toString(),
                ),
            )
        }.onFailure {
            StructuredLog.event(
                LogLevel.WARN,
                Component.WINDOW_HOST,
                Events.ACTIVITY_LIFECYCLE,
                result = "error",
                errorCode = ErrorCode.CLIPBOARD_DENIED,
                fields = mapOf("clipboard" to "read_denied", "type" to it.javaClass.simpleName),
            )
        }
    }

    fun textForGuest(clip: ClipData?): String? {
        if (clip == null || clip.itemCount == 0) return null
        if (clip.description.extras?.getBoolean(ORIGIN_EXTRA, false) == true) return null
        // coerceToText may stream an entire file from a provider on the UI thread.
        // getText reads only the inline CharSequence; URI/Intent-only items are not text.
        return boundedText(clip.getItemAt(0).text)
    }

    fun boundedText(text: CharSequence?): String? {
        if (text == null || text.isEmpty() || text.length > MAX_TEXT_BYTES) return null
        val value = text.toString()
        return value.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES }
    }
}
