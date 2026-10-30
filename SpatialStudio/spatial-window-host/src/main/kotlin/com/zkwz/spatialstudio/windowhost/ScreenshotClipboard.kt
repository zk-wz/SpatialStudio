package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Called only for an explicit paste shortcut. No focus/clipboard observer reads URI data. */
internal suspend fun readScreenshotClipboard(activity: Activity): Bitmap? {
    val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
    if (clip.itemCount != 1) return null
    val item = clip.getItemAt(0)
    val uri = item.uri
    if (uri != null && uri.scheme == "content" && clip.description.hasMimeType("image/png")) {
        return withContext(Dispatchers.IO) {
            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readNBytes(WindowScreenshot.MAX_PNG_BYTES + 1) } ?: return@withContext null
            if (bytes.size > WindowScreenshot.MAX_PNG_BYTES) return@withContext null
            (activity.applicationContext as SpatialWindowHostProvider).decodeScreenshotClipboardImage(bytes)
        }
    }
    val text = item.text?.takeIf { it.isNotBlank() && it.length <= 4096 }?.toString() ?: return null
    return withContext(Dispatchers.Default) {
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xff243548.toInt(); textSize = 32f }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 836).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        if (layout.height > 4032) return@withContext null
        Bitmap.createBitmap(900, layout.height + 64, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it); canvas.drawColor(0xffeff4f9.toInt()); canvas.translate(32f, 32f); layout.draw(canvas)
        }
    }
}

internal suspend fun writeScreenshotPinFile(context: android.content.Context, bitmap: Bitmap): File = withContext(Dispatchers.IO) {
    val directory = File(context.cacheDir, "screenshot-pins").apply { check(isDirectory || mkdirs()) }
    val file = File(directory, "${UUID.randomUUID()}.png")
    try {
        file.outputStream().use { stream ->
            val limited = object : java.io.FilterOutputStream(stream) {
                var bytes = 0L
                override fun write(b: ByteArray, off: Int, len: Int) { check(bytes + len <= WindowScreenshot.MAX_PNG_BYTES); out.write(b, off, len); bytes += len }
                override fun write(b: Int) { check(bytes < WindowScreenshot.MAX_PNG_BYTES); out.write(b); bytes++ }
            }
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, limited))
        }
        file
    } catch (e: Exception) { file.delete(); throw e }
}
