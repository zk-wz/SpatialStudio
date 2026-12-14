package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.util.UUID

internal object ScreenshotStorage {
    /** Worker-only; PNG goes straight to a bounded file without an extra full byte-array copy. */
    fun encode(bitmap: Bitmap, file: File) {
        try {
            FileOutputStream(file).use { stream ->
                val limited = object : FilterOutputStream(stream) {
                    private var bytes = 0L
                    override fun write(data: ByteArray, offset: Int, length: Int) {
                        check(bytes + length <= WindowScreenshot.MAX_PNG_BYTES)
                        out.write(data,offset,length); bytes += length
                    }
                    override fun write(value: Int) {
                        check(bytes < WindowScreenshot.MAX_PNG_BYTES); out.write(value); bytes++
                    }
                }
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,limited))
            }
        } catch (failure: Throwable) { file.delete(); throw failure }
    }

    fun cacheFile(context: android.content.Context, pin: Boolean = false): File {
        val directory = File(context.cacheDir,if (pin) "screenshot-pins" else "screenshots")
            .apply { check(isDirectory || mkdirs()) }
        if (!pin) directory.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }
            ?.drop(7)?.forEach { it.delete() }
        return File(directory,"${UUID.randomUUID()}.png")
    }
}
