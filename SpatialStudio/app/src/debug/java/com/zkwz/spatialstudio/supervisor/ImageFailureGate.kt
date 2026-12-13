package com.zkwz.spatialstudio.supervisor

import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.image.HostImageDecoder
import com.zkwz.spatialstudio.image.ImageProtocol
import com.zkwz.spatialstudio.platform.SpatialApplication
import org.json.JSONArray
import org.json.JSONObject

/** Real isolated process death/timeout, with faults restricted to this Debug service. */
object ImageFailureGate {
    fun run(app: SpatialApplication): JSONObject {
        val checks = JSONArray()
        fun test(name: String, body: () -> Boolean) {
            val result = runCatching(body)
            checks.put(JSONObject().put("name", name).put("ok", result.getOrDefault(false)).put("reason", result.exceptionOrNull()?.javaClass?.simpleName))
        }
        val png = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAABCAYAAAD0In+KAAAAD0lEQVR4nGP4z8DwHwgbABB5A359Y87XAAAAAElFTkSuQmCC", Base64.DEFAULT)
        var parserPid = 0
        fun decoder(mode: Int = 0) = HostImageDecoder(app, DebugImageDecodeService::class.java, NativeBridge::nativeImageValidate) { endpoint ->
            if (mode != 0) {
                val request = Parcel.obtain(); val reply = Parcel.obtain()
                try {
                    request.writeInterfaceToken(ImageProtocol.DESCRIPTOR); request.writeInt(mode)
                    check(endpoint.transact(ImageProtocol.DECODE + 2, request, reply, 0)); reply.readException()
                    parserPid = reply.readInt(); check(parserPid > 0)
                } finally { request.recycle(); reply.recycle() }
            }
        }
        fun decode(bytes: ByteArray, kind: Int, decoder: HostImageDecoder): Boolean =
            decoder.use { instance ->
                ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(bytes)).use { input ->
                    instance.decode(input, kind).use { output -> output.width > 0 && output.height > 0 }
                }
            }
        fun exited(): Boolean {
            repeat(20) {
                val missing = try { Os.kill(parserPid, 0); false } catch (error: ErrnoException) { error.errno == OsConstants.ESRCH }
                if (missing) return true
                Thread.sleep(50)
            }
            return false
        }
        test("isolated-crash-rejected") { runCatching { decode(png, 1, decoder(1)) }.isFailure && exited() }
        var elapsed = 0L
        test("isolated-timeout-rejected-and-process-exits") {
            val begin = SystemClock.elapsedRealtime()
            val rejected = runCatching { decode(png, 1, decoder(2)) }.isFailure
            elapsed = SystemClock.elapsedRealtime() - begin
            rejected && elapsed in 4500..12000 && exited()
        }
        test("recovery-after-crash-and-timeout") { decode(png, 1, decoder()) }
        test("truncated-png-rejected") { runCatching { decode(png.copyOf(25), 1, decoder()) }.isFailure }
        val external = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><image href="https://example.invalid/image.png" width="2" height="2"/></svg>""".toByteArray()
        test("current-svg-external-resource-rejected") { runCatching { decode(external, 2, decoder()) }.isFailure }
        test("cached-pixels-independent-fds-and-scale") {
            decoder().use { instance ->
                ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(png)).use { input ->
                    instance.decode(input, 1, reusePixels = true).close()
                    instance.decode(input, 1, 4, 2, reusePixels = true).use { scaled ->
                        check(scaled.width == 4 && scaled.height == 2)
                    }
                    instance.decode(input, 1, reusePixels = true).use { output ->
                        instance.close()
                        val pixels = ByteArray(8)
                        output.width == 2 && output.height == 1 && instance.pixelCacheStats()["entries"] == 0 &&
                            instance.pixelCacheStats()["hits"] == 1 && Os.pread(output.fd.fileDescriptor, pixels, 0, 8, 0) == 8 &&
                            pixels.contentEquals(byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -128))
                    }
                }
            }
        }
        val reuseBegin = SystemClock.elapsedRealtime()
        var reuseElapsed = 0L
        val pids = mutableListOf<Int>()
        val released = mutableListOf<Map<String, String>>()
        val reused = HostImageDecoder(app, DebugImageDecodeService::class.java, NativeBridge::nativeImageValidate,
            report = { event, fields -> if (event == "image_worker_released") released.add(fields) }) { endpoint ->
            val request = Parcel.obtain(); val reply = Parcel.obtain()
            try {
                request.writeInterfaceToken(ImageProtocol.DESCRIPTOR); request.writeInt(ImageProtocol.BINDER_VERSION)
                check(endpoint.transact(ImageProtocol.USAGE, request, reply, 0)); reply.readException()
                check(reply.readInt() == ImageProtocol.BINDER_VERSION)
                pids.add(reply.readInt()); reply.readLong(); check(reply.dataAvail() == 0)
            } finally { request.recycle(); reply.recycle() }
        }
        fun reusedDecode() = ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(png)).use { input ->
            reused.decode(input, 1).use { output ->
                val pixels = ByteArray(8)
                Os.pread(output.fd.fileDescriptor, pixels, 0, 8, 0) == 8 && pixels.contentEquals(byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -128))
            }
        }
        try {
            test("worker-reuse-preserves-pixels") { (0 until 3).all { reusedDecode() } && pids.size == 1 }
            test("request-budget-recycles-isolated-process") {
                (3..HostImageDecoder.MAX_REQUESTS).all { reusedDecode() } && pids.size >= 2 && pids[0] != pids[1] &&
                    released.any { it["reason"] == "budget" && it["requests"]?.toIntOrNull()?.let { count -> count in 1..HostImageDecoder.MAX_REQUESTS } == true }
            }
            reuseElapsed = SystemClock.elapsedRealtime() - reuseBegin
            test("explicit-close-retires-worker") { parserPid = pids.last(); reused.close(); exited() }
            test("closed-decoder-rejects-input") { runCatching { reusedDecode() }.isFailure }
        } finally { reused.close() }
        test("idle-worker-retires-without-more-input") {
            var idlePid = 0
            val idleDecoder = HostImageDecoder(app, DebugImageDecodeService::class.java, NativeBridge::nativeImageValidate) { endpoint ->
                val request = Parcel.obtain(); val reply = Parcel.obtain()
                try {
                    request.writeInterfaceToken(ImageProtocol.DESCRIPTOR); request.writeInt(ImageProtocol.BINDER_VERSION)
                    check(endpoint.transact(ImageProtocol.USAGE, request, reply, 0)); reply.readException()
                    check(reply.readInt() == ImageProtocol.BINDER_VERSION); idlePid = reply.readInt()
                } finally { request.recycle(); reply.recycle() }
            }
            idleDecoder.use { instance ->
                ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(png)).use { input -> instance.decode(input, 1).close() }
                Thread.sleep(HostImageDecoder.IDLE_MS + 250)
                parserPid = idlePid; exited()
            }
        }
        val failed = (0 until checks.length()).count { !checks.getJSONObject(it).getBoolean("ok") }
        return JSONObject().put("checks", checks).put("failed", failed).put("timeoutElapsedMs", elapsed).put("reuseRequests", HostImageDecoder.MAX_REQUESTS + 1).put("reuseElapsedMs", reuseElapsed).put("releasedWorkers", JSONArray(released)).put("result", if (failed == 0) "ok" else "failed")
    }
}
