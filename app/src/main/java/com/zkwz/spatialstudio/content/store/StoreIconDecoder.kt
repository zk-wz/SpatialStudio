package com.zkwz.spatialstudio.content.store

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.res.Resources
import kotlinx.coroutines.Dispatchers
import android.util.LruCache
import com.awxkee.jxlcoder.JxlCoder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Host-side store icon decode. Catalog only supplies a path; this class never
 * runs on the main thread (callers dispatch). JXL is the AppStream cached
 * format; PNG is the fallback for desktop theme icons.
 */
class StoreIconDecoder(
    maxMemoryBytes: Int = DEFAULT_MEMORY_BYTES,
) {
    private val memory = object : LruCache<String, Bitmap>(maxMemoryBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    // Visible lazy cells share the same bounded decode pool; no burst of full-source PNG
    // decoding on the Compose thread when a new group enters the viewport.
    internal val dispatcher = Dispatchers.IO.limitedParallelism(2)
    private val hits = AtomicInteger(0)
    private val misses = AtomicInteger(0)

    fun decodeFile(file: File, cacheKey: String, maxPx: Int = MAX_DECODE_PX): Bitmap? {
        val key = "$cacheKey@$maxPx"
        memory.get(key)?.let {
            hits.incrementAndGet()
            return it
        }
        misses.incrementAndGet()
        if (!file.isFile) return null
        val size = file.length()
        if (size <= 0L || size > MAX_FILE_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val bitmap = decodeBytes(bytes, maxPx) ?: return null
        bitmap.prepareToDraw()
        memory.put(key, bitmap)
        return bitmap
    }

    internal fun decodeDirectory(png: String, targetPx: Int): Bitmap? {
        val key = "ota:$targetPx:$png"
        memory.get(key)?.let { return it }
        val bytes = try { java.util.Base64.getDecoder().decode(png) }
            catch (_: IllegalArgumentException) { return null }
        return decodeBytes(bytes, targetPx)?.also {
            it.prepareToDraw()
            memory.put(key, it)
        }
    }

    private fun resourceKey(resourceId: Int, targetPx: Int) = "apk:$resourceId@$targetPx"

    // An already-decoded APK icon can be displayed on the first composition without I/O.
    internal fun cachedResource(resourceId: Int, targetPx: Int): Bitmap? =
        memory.get(resourceKey(resourceId, targetPx))

    internal fun decodeResource(resources: Resources, resourceId: Int, targetPx: Int): Bitmap? {
        val key = resourceKey(resourceId, targetPx)
        memory.get(key)?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
        BitmapFactory.decodeResource(resources, resourceId, bounds)
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, targetPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeResource(resources, resourceId, options)?.also {
            // Give RenderThread a chance to prepare the texture before the lazy cell draws it.
            it.prepareToDraw()
            memory.put(key, it)
        }
    }

    fun decodeBytes(bytes: ByteArray, maxPx: Int = MAX_DECODE_PX): Bitmap? {
        if (bytes.size > MAX_FILE_BYTES) return null
        val clamped = maxPx.coerceIn(16, MAX_DECODE_PX)
        return when {
            isPng(bytes) -> decodePng(bytes, clamped)
            isJxl(bytes) -> decodeJxl(bytes, clamped)
            else -> decodePng(bytes, clamped) ?: decodeJxl(bytes, clamped)
        }
    }

    fun evictAll() {
        memory.evictAll()
    }

    companion object {
        const val MAX_FILE_BYTES = 2 * 1024 * 1024
        const val MAX_SOURCE_EDGE_PX = 4096
        const val MAX_DECODE_PX = 256
        const val DEFAULT_MEMORY_BYTES = 32 * 1024 * 1024

        private val PNG_SIG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        // JPEG XL codestream and ISO BMFF container signatures.
        private val JXL_CODESTREAM = byteArrayOf(0xFF.toByte(), 0x0A)
        private val JXL_BOX = byteArrayOf(
            0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20,
            0x0D, 0x0A, 0x87.toByte(), 0x0A,
        )

        /** Stable power-of-two sizes absorb tiny density changes without redecoding an icon. */
        internal fun displaySizeBucket(displayPx: Int): Int {
            val requested = displayPx.coerceAtLeast(16)
            return Integer.highestOneBit(requested - 1) * 2
        }

        fun isPng(bytes: ByteArray): Boolean =
            bytes.size >= PNG_SIG.size && PNG_SIG.indices.all { bytes[it] == PNG_SIG[it] }

        fun isJxl(bytes: ByteArray): Boolean {
            if (bytes.size >= JXL_CODESTREAM.size &&
                bytes[0] == JXL_CODESTREAM[0] && bytes[1] == JXL_CODESTREAM[1]
            ) {
                return true
            }
            if (bytes.size < JXL_BOX.size) return false
            return JXL_BOX.indices.all { bytes[it] == JXL_BOX[it] }
        }

        private fun decodePng(bytes: ByteArray, maxPx: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            if (w > MAX_SOURCE_EDGE_PX || h > MAX_SOURCE_EDGE_PX) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(w, h, maxPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }

        private fun decodeJxl(bytes: ByteArray, maxPx: Int): Bitmap? = runCatching {
            JxlCoder.decodeSampled(bytes, maxPx, maxPx)
        }.getOrNull()

        internal fun sampleSize(width: Int, height: Int, maxPx: Int): Int {
            var sample = 1
            var w = width
            var h = height
            while (w / 2 >= maxPx && h / 2 >= maxPx) {
                w /= 2
                h /= 2
                sample *= 2
            }
            return sample
        }
    }
}
