package com.zkwz.spatialstudio.supervisor

import android.graphics.Bitmap
import android.net.LocalServerSocket
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.image.HostImageDecoder
import com.zkwz.spatialstudio.image.ImageProtocol
import com.zkwz.spatialstudio.platform.SpatialApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** One bounded no-window gate for the actual product parser and isolation contract. */
object ImageDecoderGate {
    fun run(app: SpatialApplication): JSONObject {
        val checks = JSONArray()
        fun checkCase(name: String, test: () -> Boolean) {
            val ok = runCatching(test).getOrDefault(false)
            checks.put(JSONObject().put("name", name).put("ok", ok))
        }
        val fixture = File(app.cacheDir, "image-isolation-private-fixture")
        check(!fixture.exists()) { "gate fixture occupied" }
        fixture.writeBytes(byteArrayOf(1, 2, 3, 4))
        val socketName = "image_gate_${Process.myPid()}"
        var protection: JSONObject? = null
        var reusedProtection: JSONObject? = null
        var currentEndpoint: android.os.IBinder? = null
        val png = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAABCAYAAAD0In+KAAAAD0lEQVR4nGP4z8DwHwgbABB5A359Y87XAAAAAElFTkSuQmCC", Base64.DEFAULT)
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><rect width="2" height="2" fill="red"/></svg>""".toByteArray()
        try {
            LocalServerSocket(socketName).use {
                ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY).use { privateFd ->
                    val decoder = HostImageDecoder(app, DebugImageDecodeService::class.java, NativeBridge::nativeImageValidate) { endpoint ->
                        currentEndpoint = endpoint
                        if (protection == null) {
                            val request = Parcel.obtain()
                            val reply = Parcel.obtain()
                            try {
                                request.writeInterfaceToken(ImageProtocol.DESCRIPTOR)
                                request.writeString(fixture.absolutePath)
                                request.writeInt(Process.myPid())
                                request.writeString(socketName)
                                check(endpoint.transact(ImageProtocol.DECODE + 1, request, reply, 0))
                                reply.readException()
                                protection = JSONObject(checkNotNull(reply.readString()))
                            } finally { request.recycle(); reply.recycle() }
                        }
                    }
                    try {
                    fun input(bytes: ByteArray) = ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(bytes))
                    fun pixels(bytes: ByteArray, kind: Int, width: Int, height: Int): ByteArray = input(bytes).use { encoded ->
                        decoder.decode(encoded, kind, width, height).use { image ->
                            val result = ByteArray(image.stride * image.height)
                            check(Os.pread(image.fd.fileDescriptor, result, 0, result.size, 0) == result.size)
                            result
                        }
                    }
                    checkCase("main-process-parser-rejected") {
                        input(png).use { encoded -> NativeBridge.nativeImageDecode(encoded.fd, 1, 0, 0)?.firstOrNull() != 0L }
                    }
                    checkCase("png-pixels-and-sealed-output") {
                        pixels(png, 1, 0, 0).contentEquals(byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -128))
                    }
                    checkCase("clipboard-bitmap-preserves-raw-rgba") {
                        val bitmap = app.decodeScreenshotClipboardImage(png) ?: return@checkCase false
                        try {
                            val pixels = java.nio.ByteBuffer.allocate(bitmap.byteCount)
                            bitmap.copyPixelsToBuffer(pixels)
                            bitmap.width == 2 && bitmap.height == 1 &&
                                pixels.array().contentEquals(byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -128))
                        } finally { bitmap.recycle() }
                    }
                    checkCase("artwork-png-oriented-no-upscale-straight-alpha") {
                        input(pngWithExif(png, 6)).use { encoded ->
                            decoder.decodeArtwork(encoded, png = true).use { image ->
                                image.width == 1 && image.height == 2 && image.fd.statSize == 8L &&
                                    NativeBridge.nativeImageReadArtwork(image.fd.fd)
                                        ?.contentEquals(intArrayOf(0xffff0000.toInt(), 0x8000ff00.toInt())) == true
                            }
                        }
                    }
                    checkCase("artwork-raster-fits-before-sealing-clipboard-keeps-source-size") {
                        val bitmap = Bitmap.createBitmap(384, 200, Bitmap.Config.ARGB_8888)
                        val green = 0x8000ff00.toInt()
                        val webp = try {
                            bitmap.eraseColor(green)
                            ByteArrayOutputStream().use { stream ->
                                check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, stream))
                                stream.toByteArray()
                            }
                        } finally { bitmap.recycle() }
                        input(webp).use { encoded ->
                            decoder.decodeArtwork(encoded, png = false).use { image ->
                                check(image.width == 192 && image.height == 100 && image.fd.statSize == 192L * 100 * 4)
                                val pixels = checkNotNull(NativeBridge.nativeImageReadArtwork(image.fd.fd))
                                check(pixels.size == 192 * 100 && pixels.all { it == green })
                            }
                            decoder.decodeClipboardRaster(encoded).use { image ->
                                image.width == 384 && image.height == 200 && image.fd.statSize == 384L * 200 * 4
                            }
                        }
                    }
                    checkCase("png-exif-eight-orientations-real-isolated-pixels") {
                        (1..8).all { orientation ->
                            input(pngWithExif(png, orientation)).use { encoded ->
                                decoder.decode(encoded, 1).use { image ->
                                    val result = ByteArray(8)
                                    check(Os.pread(image.fd.fileDescriptor, result, 0, 8, 0) == 8)
                                    val reversed = orientation in listOf(2, 3, 7, 8)
                                    val expected = if (reversed) byteArrayOf(0,-1,0,-128,-1,0,0,-1) else byteArrayOf(-1,0,0,-1,0,-1,0,-128)
                                    image.width == (if (orientation >= 5) 1 else 2) &&
                                        image.height == (if (orientation >= 5) 2 else 1) && result.contentEquals(expected)
                                }
                            }
                        }
                    }
                    checkCase("cached-parser-rejection-keeps-code-seals-offset-and-request-key") {
                        var connections = 0
                        HostImageDecoder(app, DebugImageDecodeService::class.java, NativeBridge::nativeImageValidate,
                            onConnected = { connections++ }).use { instance ->
                            input(pngWithExif(png, 9)).use { encoded ->
                                Os.lseek(encoded.fileDescriptor, 7, OsConstants.SEEK_SET)
                                fun rejected(width: Int = 0, height: Int = 0): Int? {
                                    val error = runCatching { instance.decode(encoded, 1, width, height).close() }.exceptionOrNull()
                                    return ((error?.cause ?: error) as? com.zkwz.spatialstudio.image.ImageDecodeException)?.code
                                }
                                val first = rejected()
                                val second = rejected()
                                val oneWorker = connections == 1
                                val cacheHit = instance.rejectionSnapshot().single()["hits"] == "1"
                                val offset = Os.lseek(encoded.fileDescriptor, 0, OsConstants.SEEK_CUR) == 7L
                                val third = rejected(3, 3)
                                val differentOutput = connections == 2 && instance.rejectionSnapshot().size == 2
                                val unsealedRejected = runCatching { instance.decode(privateFd, 1).close() }.isFailure
                                input(png).use { valid -> instance.decode(valid, 1).use { check(it.width == 2 && it.height == 1) } }
                                first == -14 && second == -14 && third == -14 && oneWorker && cacheHit && offset && differentOutput && unsealedRejected
                            }
                        }
                    }
                    checkCase("svg-pixels-and-scaling") {
                        val result = pixels(svg, 2, 4, 4)
                        result.size == 64 && result.toList().chunked(4).all { it == listOf<Byte>(-1, 0, 0, -1) }
                    }
                    checkCase("private-metadata-content-and-FD-denied") {
                        val proof = checkNotNull(protection)
                        proof.getBoolean("isolated") && proof.getInt("metadataErrno") in listOf(OsConstants.EACCES, OsConstants.ENOENT) &&
                            proof.getInt("contentErrno") in listOf(OsConstants.EACCES, OsConstants.ENOENT) && !proof.getBoolean("privateFdInherited")
                    }
                    checkCase("network-unix-and-signal-denied") {
                        val proof = checkNotNull(protection)
                        proof.getInt("networkErrno") == OsConstants.EACCES && proof.getBoolean("unixDenied") && proof.getInt("signalErrno") == OsConstants.EPERM
                    }
                    checkCase("reused-worker-keeps-isolation-boundaries") {
                        val request = Parcel.obtain(); val reply = Parcel.obtain()
                        try {
                            request.writeInterfaceToken(ImageProtocol.DESCRIPTOR)
                            request.writeString(fixture.absolutePath); request.writeInt(Process.myPid()); request.writeString(socketName)
                            check(checkNotNull(currentEndpoint).transact(ImageProtocol.DECODE + 1, request, reply, 0)); reply.readException()
                            val proof = JSONObject(checkNotNull(reply.readString()))
                            reusedProtection = proof
                            proof.getBoolean("isolated") && proof.getInt("metadataErrno") in listOf(OsConstants.EACCES, OsConstants.ENOENT) &&
                                proof.getInt("contentErrno") in listOf(OsConstants.EACCES, OsConstants.ENOENT) && !proof.getBoolean("privateFdInherited") &&
                                proof.getInt("networkErrno") == OsConstants.EACCES && proof.getBoolean("unixDenied") && proof.getInt("signalErrno") == OsConstants.EPERM &&
                                proof.getLong("cpuSoft") == 3L && proof.getLong("cpuHard") == 4L &&
                                proof.getLong("memorySoft") > 0 && proof.getLong("memorySoft") == proof.getLong("memoryHard")
                        } finally { request.recycle(); reply.recycle() }
                    }
                    checkCase("unsealed-input-rejected") { runCatching { decoder.decode(privateFd, 1).close() }.isFailure }
                    val external = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><image href="file:///private/image.png" width="2" height="2"/></svg>""".toByteArray()
                    checkCase("svg-external-resource-rejected") { runCatching { pixels(external, 2, 0, 0) }.isFailure }
                    checkCase("oversize-svg-rejected") { runCatching { pixels(svg, 2, 8192, 8192) }.isFailure }
                    checkCase("recovery-after-rejection") { pixels(png, 1, 0, 0).size == 8 }
                    } finally { decoder.close() }
                }
            }
        } finally { fixture.delete() }
        val failed = (0 until checks.length()).count { !checks.getJSONObject(it).getBoolean("ok") }
        return JSONObject().put("checks", checks).put("failed", failed).put("protection", protection).put("reusedProtection", reusedProtection).put("result", if (failed == 0) "ok" else "failed")
    }
    /** Owned 2x1 fixture; no external image body is embedded in diagnostics. */
    private fun pngWithExif(png: ByteArray, orientation: Int): ByteArray {
        val exif = java.nio.ByteBuffer.allocate(26).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put('I'.code.toByte()).put('I'.code.toByte()).putShort(42.toShort()).putInt(8)
            .putShort(1.toShort()).putShort(0x112.toShort()).putShort(3.toShort()).putInt(1)
            .putShort(orientation.toShort()).putShort(0.toShort()).putInt(0).array()
        val type = byteArrayOf(101, 88, 73, 102)
        val crc = java.util.zip.CRC32().apply { update(type); update(exif) }.value.toInt()
        val chunk = java.nio.ByteBuffer.allocate(12 + exif.size).order(java.nio.ByteOrder.BIG_ENDIAN)
            .putInt(exif.size).put(type).put(exif).putInt(crc).array()
        return png.copyOfRange(0, 33) + chunk + png.copyOfRange(33, png.size)
    }

}
