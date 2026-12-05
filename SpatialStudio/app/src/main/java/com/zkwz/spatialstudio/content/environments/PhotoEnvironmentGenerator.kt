package com.zkwz.spatialstudio.content.environments

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.zkwz.spatialstudio.windowhost.PhotoPanorama
import android.graphics.ImageDecoder
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Single-photo local inference; no source image is sent to any service. Color and depth stay independent. */
internal class PhotoEnvironmentGenerator(private val context: Context) {
    private val inference = Mutex()
    private fun decodeSource(input: File): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        val scale = minOf(1f, 4096f / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    }

    suspend fun findCached(input: File, key: PhotoConversionKey, directories: List<File>): File? = inference.withLock {
        // First use the exact original-byte identity for all new records.
        val manifests = directories.mapNotNull { directory ->
            val manifest = File(directory, "scene.json")
            if (manifest.isFile) directory to JSONObject(manifest.readText()) else null
        }
        manifests.firstOrNull { key.matches(it.second) }?.let { return@withLock it.first }
        // Legacy records were made by the same preprocessing/DA3 version, but did not retain a
        // source digest. Backfill only when the saved original color pixels and depth tier match.
        val legacy = manifests.filter { (directory, row) -> !row.has("sourceSha256") && photoDepthLongEdge(directory) == key.longEdge }
        if (legacy.isEmpty()) return@withLock null
        val image = decodeSource(input)
        val pixels = try { photoPixelSha256(image) } finally { image.recycle() }
        for ((directory, row) in legacy) {
            currentCoroutineContext().ensureActive()
            val saved = decodeSource(File(directory, "photo.png"))
            val previous = try { photoPixelSha256(saved) } finally { saved.recycle() }
            if (previous == pixels) {
                writePhotoManifest(directory, key.record(row).put("legacyPixelMatch", true))
                return@withLock directory
            }
        }
        null
    }

    suspend fun generate(input: File, target: File, name: String, key: PhotoConversionKey) = inference.withLock {
        val source = decodeSource(input)
        val longEdge = key.longEdge
        try {
            val scale = longEdge.toFloat() / maxOf(source.width, source.height)
            val width = ((source.width * scale / 14).roundToInt().coerceAtLeast(1)) * 14
            val height = ((source.height * scale / 14).roundToInt().coerceAtLeast(1)) * 14
            val resized = Bitmap.createScaledBitmap(source, width, height, true)
            val values = try { planarInput(resized) } finally { if (resized !== source) resized.recycle() }
            val env = OrtEnvironment.getEnvironment()
            val model = modelFile()
            val depth = OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(4)
                options.setInterOpNumThreads(1)
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                env.createSession(model.absolutePath, options).use { session ->
                    OnnxTensor.createTensor(env, values, longArrayOf(1, 1, 3, height.toLong(), width.toLong())).use { tensor ->
                        runDepth(session, tensor)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            target.mkdirs()
            File(target, "photo.png").outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val thumbScale = minOf(1f, 320f / maxOf(source.width, source.height))
            val thumb = Bitmap.createScaledBitmap(source, (source.width * thumbScale).roundToInt().coerceAtLeast(1), (source.height * thumbScale).roundToInt().coerceAtLeast(1), true)
            try { File(target, "thumb.jpg").outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            finally { if (thumb !== source) thumb.recycle() }
            // DA3 predicts depth (near = smaller); normalize robustly while retaining depth discontinuities.
            val sorted = depth.copyOf().apply { sort() }
            val low = sorted[(sorted.lastIndex * .02f).toInt()]
            val high = sorted[(sorted.lastIndex * .98f).toInt()]
            DataOutputStream(File(target, "depth.bin").outputStream().buffered()).use { out ->
                out.writeInt(width); out.writeInt(height)
                for (d in depth) out.writeFloat(if (d.isFinite() && high > low) ((d - low) / (high - low)).coerceIn(0f, 1f) else .5f)
            }
            writePanorama(source, target)
            writePhotoManifest(target, key.record(JSONObject().put("name", name).put("version", 1)).put("panoramaFile", PhotoPanorama.FILE_NAME))
        } finally { source.recycle() }
    }

    /** ORT borrows native-order direct input; keep only one scanline of temporary channel data. */
    private fun planarInput(bitmap: Bitmap): FloatBuffer {
        val width = bitmap.width
        val plane = width * bitmap.height
        val data = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val pixels = IntArray(width)
        val channels = FloatArray(3 * width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            for (x in pixels.indices) {
                val pixel = pixels[x]
                channels[x] = (((pixel shr 16) and 255) / 255f - .485f) / .229f
                channels[width + x] = (((pixel shr 8) and 255) / 255f - .456f) / .224f
                channels[2 * width + x] = ((pixel and 255) / 255f - .406f) / .225f
            }
            for (channel in 0..2) {
                data.position(channel * plane + y * width)
                data.put(channels, channel * width, width)
            }
        }
        data.rewind()
        return data
    }

    /** Cancel the native ORT run as soon as the pending scene card is cancelled. */
    private suspend fun runDepth(session: OrtSession, tensor: OnnxTensor): FloatArray = suspendCancellableCoroutine { continuation ->
        val options = OrtSession.RunOptions()
        val lifecycle = Any()
        var closed = false
        continuation.invokeOnCancellation {
            synchronized(lifecycle) {
                if (!closed) try { options.setTerminate(true) } catch (_: ai.onnxruntime.OrtException) { /* The ticket still prevents publication. */ }
            }
        }
        val result = runCatching {
            session.run(mapOf("pixel_values" to tensor), setOf("predicted_depth"), options).use { values ->
                (values[0] as OnnxTensor).floatBuffer.let { buffer -> FloatArray(buffer.remaining()).also { buffer.get(it) } }
            }
        }
        synchronized(lifecycle) { closed = true; options.close() }
        continuation.resumeWith(result)
    }

    /** Already angular imagery needs neither DA3 nor a generated color projection. */
    suspend fun findImportedPanorama(sha: String, directories: List<File>): File? = inference.withLock {
        directories.firstOrNull { directory ->
            val row = JSONObject(File(directory, "scene.json").readText())
            row.optString("panoramaFile") == PhotoPanorama.IMPORTED_FILE_NAME && row.optString("sourceSha256") == sha
        }
    }

    suspend fun importPanorama(input: File, target: File, name: String, sha: String) = inference.withLock {
        target.mkdirs()
        val thumb = ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            val scale = minOf(1f, 320f / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        try { File(target, "thumb.jpg").outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        finally { thumb.recycle() }
        File(target, PhotoPanorama.IMPORTED_FILE_NAME).outputStream().buffered().use { output ->
            input.inputStream().buffered().use { source ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        writePhotoManifest(target, JSONObject().put("name", name).put("version", 1)
            .put("sourceSha256", sha).put("panoramaFile", PhotoPanorama.IMPORTED_FILE_NAME))
    }

    /** Old color/depth archives only need their newly derived color asset, not a second AI inference. */
    suspend fun preparePanorama(directory: File) = inference.withLock {
        val manifest = JSONObject(File(directory, "scene.json").readText())
        if (manifest.optString("panoramaFile") == PhotoPanorama.IMPORTED_FILE_NAME) return@withLock
        if (!File(directory, PhotoPanorama.FILE_NAME).isFile) {
            val source = BitmapFactory.decodeFile(File(directory, "photo.png").absolutePath)
            try { writePanorama(source, directory) } finally { source.recycle() }
        }
        if (manifest.optString("panoramaFile") != PhotoPanorama.FILE_NAME)
            writePhotoManifest(directory, manifest.put("panoramaFile", PhotoPanorama.FILE_NAME))
    }

    private suspend fun writePanorama(source: Bitmap, directory: File) {
        val target = File(directory, PhotoPanorama.FILE_NAME)
        val partial = File(directory, PhotoPanorama.FILE_NAME + ".part")
        val panorama = PhotoPanorama.create(source)
        try {
            partial.outputStream().buffered().use { panorama.compress(Bitmap.CompressFormat.PNG, 100, it) }
            currentCoroutineContext().ensureActive()
            java.nio.file.Files.move(partial.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { panorama.recycle(); partial.delete() }
    }

    /** ORT opens external weights relative to the graph. Extract once, outside the Java heap. */
    private fun modelFile(): File {
        val dir = File(context.filesDir, "photo-depth-da3-0b6a7f3").apply { mkdirs() }
        for (name in listOf("model.onnx", "model.onnx_data")) {
            val file = File(dir, name)
            if (!file.exists()) {
                val partial = File(dir, "$name.part")
                context.assets.open(name).use { input -> partial.outputStream().use { input.copyTo(it) } }
                java.nio.file.Files.move(partial.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
        return File(dir, "model.onnx")
    }
}
