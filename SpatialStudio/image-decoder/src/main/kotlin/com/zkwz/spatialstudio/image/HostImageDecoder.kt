package com.zkwz.spatialstudio.image

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.util.LruCache
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ImageDecodeException(val code: Int) : IllegalStateException("image decode rejected code=$code")

data class DecodedImage(val fd: ParcelFileDescriptor, val width: Int, val height: Int, val stride: Int) : AutoCloseable {
    override fun close() = fd.close()
}

/** Serial, bounded worker reuse. Kernel CPU/memory budgets apply to the entire worker lifetime. */
class HostImageDecoder(
    private val context: Context,
    private val service: Class<out IsolatedImageService>,
    private val validate: (Int, Int, Int, Int) -> Int,
    private val report: (String, Map<String, String>) -> Unit = { _, _ -> },
    private val onConnected: (IBinder) -> Unit = {}
) : AutoCloseable {
    companion object {
        const val MAX_REQUESTS = 128
        const val MAX_CPU_MS = 1000L
        const val IDLE_MS = 30000L
        private const val ARTWORK_PNG = 4
        private const val ARTWORK_RASTER = 5
        private val instances = AtomicLong()
        private val expiry = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "image-worker-expiry").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
    }
    private class Worker(val connection: ServiceConnection, val connected: CompletableFuture<IBinder>, val id: Long) {
        var requests = 0
        var cpuMs = 0L
    }
    private var worker: Worker? = null
    private var idle: ScheduledFuture<*>? = null
    private var closed = false
    private val rejections = ImageRejectionCache()
    private var executor = Executors.newSingleThreadExecutor()

    // Charge at least 16 KiB per sealed file, bounding both pixels and descriptors (512).
    private val pixels = object : LruCache<ImageRejectionCache.Key, DecodedImage>(8 * 1024 * 1024) {
        override fun sizeOf(key: ImageRejectionCache.Key, value: DecodedImage) =
            maxOf(16 * 1024, value.stride * value.height)

        override fun entryRemoved(evicted: Boolean, key: ImageRejectionCache.Key, oldValue: DecodedImage, newValue: DecodedImage?) {
            oldValue.close()
        }
    }

    private fun DecodedImage.duplicate() = try {
        copy(fd = ParcelFileDescriptor.dup(fd.fileDescriptor))
    } catch (_: IOException) {
        null // Optional reuse must not make a successful decode depend on an extra FD.
    }

    @Synchronized
    fun pixelCacheStats() = mapOf("hits" to pixels.hitCount(), "misses" to pixels.missCount(),
        "entries" to pixels.snapshot().size, "evictions" to pixels.evictionCount(), "chargedBytes" to pixels.size())


    /** Opaque digests only; the Debug shell provider may inspect these on demand. */
    @Synchronized
    fun rejectionSnapshot(): List<Map<String, String>> = rejections.snapshot().map {
        mapOf("sha256" to it.key.sha256, "kind" to it.key.kind.toString(),
            "width" to it.key.width.toString(), "height" to it.key.height.toString(),
            "code" to it.code.toString(), "hits" to it.hits.toString())
    }

    private fun requestKey(input: ParcelFileDescriptor, length: Int, kind: Int, width: Int, height: Int): ImageRejectionCache.Key {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(minOf(length, 64 * 1024))
        var offset = 0
        while (offset < length) {
            // pread preserves the borrowed FD's offset. Native validation has
            // already checked the input size and all four immutable seals.
            val count = Os.pread(input.fileDescriptor, buffer, 0, minOf(buffer.size, length - offset), offset.toLong())
            check(count > 0) { "decoder input shortened" }
            digest.update(buffer, 0, count)
            offset += count
        }
        val alphabet = "0123456789abcdef"
        val hex = CharArray(64)
        digest.digest().forEachIndexed { index, value ->
            hex[index * 2] = alphabet[(value.toInt() and 255) ushr 4]
            hex[index * 2 + 1] = alphabet[value.toInt() and 15]
        }
        return ImageRejectionCache.Key(String(hex), kind, width, height)
    }

    private fun release(reason: String) {
        idle?.cancel(false)
        idle = null
        worker?.let {
            // Unbinding destroys this isolated service; onDestroy kills its process.
            context.unbindService(it.connection)
            report("image_worker_released", mapOf("instance" to it.id.toString(), "requests" to it.requests.toString(), "cpuMs" to it.cpuMs.toString(), "reason" to reason))
        }
        worker = null
    }

    private fun acquire(): Worker {
        worker?.let { if (it.connected.getNow(null)?.isBinderAlive == true) return it; release("death") }
        val connected = CompletableFuture<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, endpoint: IBinder) { connected.complete(endpoint) }
            override fun onServiceDisconnected(name: ComponentName) { connected.completeExceptionally(IllegalStateException("decoder died")) }
            override fun onNullBinding(name: ComponentName) { connected.completeExceptionally(IllegalStateException("decoder binding rejected")) }
            override fun onBindingDied(name: ComponentName) { connected.completeExceptionally(IllegalStateException("decoder binding died")) }
        }
        val id = instances.incrementAndGet()
        check(context.bindIsolatedService(Intent(context, service), Context.BIND_AUTO_CREATE, "image_$id", context.mainExecutor, connection)) { "decoder binding unavailable" }
        return Worker(connection, connected, id).also { worker = it }
    }

    /** IO-thread call. Borrowed input is immutable; returned output belongs to the caller. */
    fun decode(input: ParcelFileDescriptor, kind: Int, width: Int = 0, height: Int = 0, reusePixels: Boolean = false): DecodedImage {
        check(kind == 1 || kind == 2) { "decoder format rejected" }
        return request(input, kind, width, height, reusePixels)
    }

    /** Host clipboard only. The guest socket cannot select platform raster codecs. */
    fun decodeClipboardRaster(input: ParcelFileDescriptor): DecodedImage = request(input, 3, 0, 0, false)

    /** The worker fits the oriented image to 192 px and returns straight RGBA. No pixel reuse. */
    fun decodeArtwork(input: ParcelFileDescriptor, png: Boolean): DecodedImage =
        request(input, if (png) ARTWORK_PNG else ARTWORK_RASTER, 0, 0, false)

    @Synchronized
    private fun request(input: ParcelFileDescriptor, kind: Int, width: Int, height: Int, reusePixels: Boolean): DecodedImage {
        check(!closed) { "decoder closed" }
        val inputLength = validate(input.fd, 0, 0, 0)
        check(inputLength in 1..(32 * 1024 * 1024)) { "decoder input rejected" }
        check((width == 0 && height == 0) || (width in 1..8192 && height in 1..8192)) { "decoder size rejected" }
        val key = requestKey(input, inputLength, kind, width, height)
        rejections.find(key)?.let {
            if (it.hits == 1L) report("image_rejection_cached", mapOf("kind" to kind.toString(), "code" to it.code.toString()))
            throw ImageDecodeException(it.code)
        }
        if (reusePixels) pixels.get(key)?.duplicate()?.let { return it }
        idle?.cancel(false)
        val abandoned = AtomicBoolean()
        val owned = AtomicReference<DecodedImage?>()
        val pendingInput = AtomicReference<ParcelFileDescriptor?>()
        var delivered = false
        val begin = SystemClock.elapsedRealtime()
        try {
            val lease = acquire()
            val endpoint = lease.connected.get(5, TimeUnit.SECONDS)
            if (lease.requests == 0) onConnected(endpoint)
            pendingInput.set(ParcelFileDescriptor.dup(input.fileDescriptor))
            val request = executor.submit<DecodedImage> {
                val transferInput = pendingInput.getAndSet(null) ?: error("decoder input abandoned")
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(ImageProtocol.DESCRIPTOR)
                    data.writeInt(ImageProtocol.BINDER_VERSION)
                    data.writeInt(kind)
                    data.writeInt(width)
                    data.writeInt(height)
                    data.writeTypedObject(transferInput, 0)
                    check(endpoint.transact(ImageProtocol.DECODE, data, reply, 0)) { "decoder transaction rejected" }
                    reply.readException()
                    check(reply.readInt() == ImageProtocol.BINDER_VERSION) { "decoder reply version rejected" }
                    val status = reply.readInt()
                    if (status != 0) {
                        check(reply.dataAvail() == 0 && !reply.hasFileDescriptors()) { "decoder failure framing rejected" }
                        throw ImageDecodeException(status)
                    }
                    val actualWidth = reply.readInt()
                    val actualHeight = reply.readInt()
                    val stride = reply.readInt()
                    val output = reply.readTypedObject(ParcelFileDescriptor.CREATOR) ?: error("decoder output missing")
                    try {
                        check(reply.dataAvail() == 0 && validate(output.fd, actualWidth, actualHeight, stride) > 0) { "decoder output rejected" }
                    } catch (failure: Throwable) { output.close(); throw failure }
                    // Publish before the next blocking transaction so a timeout
                    // can release the pixels even while the usage query hangs.
                    val image = DecodedImage(output, actualWidth, actualHeight, stride)
                    owned.set(image)
                    if (abandoned.get()) { owned.getAndSet(null)?.close(); error("decoder abandoned") }
                    // This is a recycle hint only; the native hard limits remain authoritative.
                    val usage = Parcel.obtain(); val usageReply = Parcel.obtain()
                    try {
                        usage.writeInterfaceToken(ImageProtocol.DESCRIPTOR); usage.writeInt(ImageProtocol.BINDER_VERSION)
                        check(endpoint.transact(ImageProtocol.USAGE, usage, usageReply, 0)) { "decoder usage rejected" }
                        usageReply.readException()
                        check(usageReply.readInt() == ImageProtocol.BINDER_VERSION && usageReply.readInt() > 0) { "decoder usage invalid" }
                        lease.cpuMs = usageReply.readLong()
                        check(lease.cpuMs >= 0 && usageReply.dataAvail() == 0) { "decoder usage invalid" }
                    } finally { usage.recycle(); usageReply.recycle() }
                    image
                } finally { data.recycle(); reply.recycle(); transferInput.close() }
            }
            val image = request.get(5, TimeUnit.SECONDS)
            lease.requests++
            if (lease.requests >= MAX_REQUESTS || lease.cpuMs >= MAX_CPU_MS) release("budget")
            else idle = expiry.schedule({ synchronized(this) { if (worker === lease) release("idle") } }, IDLE_MS, TimeUnit.MILLISECONDS)
            if (reusePixels && image.stride * image.height <= pixels.maxSize()) {
                image.duplicate()?.let { pixels.put(key, it) }
            }
            delivered = true
            owned.set(null)
            return image
        } catch (failure: Exception) {
            val cause = failure.cause ?: failure
            val code = (cause as? ImageDecodeException)?.code
            if (code != null) rejections.record(key, code)
            report("image_decode_failed", mapOf("kind" to kind.toString(), "elapsedMs" to (SystemClock.elapsedRealtime() - begin).toString(), "code" to (code?.toString() ?: ""), "error" to cause.javaClass.simpleName))
            release("failure")
            throw failure
        } finally {
            if (!delivered) { abandoned.set(true); owned.getAndSet(null)?.close() }
            pendingInput.getAndSet(null)?.close()
            // A timed-out Binder call may still occupy its thread until service death.
            if (!delivered) {
                executor.shutdownNow()
                executor = Executors.newSingleThreadExecutor()
            }
        }
    }

    @Synchronized
    override fun close() { if (!closed) { closed = true; rejections.clear(); pixels.evictAll(); executor.shutdownNow(); release("close") } }
}
