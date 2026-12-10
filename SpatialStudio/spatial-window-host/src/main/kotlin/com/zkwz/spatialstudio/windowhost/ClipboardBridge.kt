package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** System clipboard projection of Guest copies; the reverse path reads inline text only. */
object ClipboardBridge {
    const val ORIGIN_EXTRA = "com.zkwz.spatialstudio.clip.origin"
    const val MAX_TEXT_BYTES = 64 * 1024
    internal const val GUEST_COPY_TIME_EXTRA = "com.zkwz.spatialstudio.clip.guestCopyTime"

    /** Publish on main; reuse the existing bounded PNG cache and provider for image-only offers. */
    internal suspend fun publishGuestCopy(context: Context, bytes: ByteArray, mime: String, copiedAt: Long) {
        val manager = context.getSystemService(ClipboardManager::class.java)
        var imageFile: java.io.File? = null
        try {
            val clip = if (mime.startsWith("image/")) {
                val file = withContext(Dispatchers.IO) {
                    val bitmap = (context.applicationContext as SpatialWindowHostProvider).decodeNoteClipboardImage(bytes)
                        ?: return@withContext null
                    try { ScreenshotStorage.cacheFile(context).also { ScreenshotStorage.encode(bitmap, it) } }
                    finally { bitmap.recycle() }
                } ?: return
                imageFile = file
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
        } catch (failure: Exception) {
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.WARN, com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                com.zkwz.spatialstudio.diagnostics.Events.ACTIVITY_LIFECYCLE, result = "error",
                fields = mapOf("clipboard" to "guest_publish_failed", "type" to failure.javaClass.simpleName),
            )
        } finally { imageFile?.let { file -> withContext(Dispatchers.IO) { file.delete() } } }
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
