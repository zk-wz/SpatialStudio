package com.zkwz.spatialstudio.supervisor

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
}
