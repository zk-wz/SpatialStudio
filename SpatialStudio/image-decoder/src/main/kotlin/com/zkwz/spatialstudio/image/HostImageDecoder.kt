package com.zkwz.spatialstudio.image

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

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
        const val MAX_REQUESTS = 32
        const val MAX_CPU_MS = 1000L
        const val IDLE_MS = 10000L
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
    @Synchronized
    fun decode(input: ParcelFileDescriptor, kind: Int, width: Int = 0, height: Int = 0): DecodedImage {
        check(!closed) { "decoder closed" }
        check(validate(input.fd, 0, 0, 0) > 0) { "decoder input rejected" }
        check(kind == 1 || kind == 2) { "decoder format rejected" }
        check((width == 0 && height == 0) || (width in 1..8192 && height in 1..8192)) { "decoder size rejected" }
        idle?.cancel(false)
        val executor = Executors.newSingleThreadExecutor()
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
                    data.writeInt(ImageProtocol.VERSION)
                    data.writeInt(kind)
                    data.writeInt(width)
                    data.writeInt(height)
                    data.writeTypedObject(transferInput, 0)
                    check(endpoint.transact(ImageProtocol.DECODE, data, reply, 0)) { "decoder transaction rejected" }
                    reply.readException()
                    check(reply.readInt() == ImageProtocol.VERSION) { "decoder reply version rejected" }
                    val actualWidth = reply.readInt()
                    val actualHeight = reply.readInt()
                    val stride = reply.readInt()
                    val output = reply.readTypedObject(ParcelFileDescriptor.CREATOR) ?: error("decoder output missing")
                    try {
                        check(reply.dataAvail() == 0 && validate(output.fd, actualWidth, actualHeight, stride) > 0) { "decoder output rejected" }
                        val image = DecodedImage(output, actualWidth, actualHeight, stride)
                        owned.set(image)
                        if (abandoned.get()) { owned.getAndSet(null)?.close(); error("decoder abandoned") }
                        // This is a recycle hint only; the native hard limits remain authoritative.
                        val usage = Parcel.obtain(); val usageReply = Parcel.obtain()
                        try {
                            usage.writeInterfaceToken(ImageProtocol.DESCRIPTOR); usage.writeInt(ImageProtocol.VERSION)
                            check(endpoint.transact(ImageProtocol.USAGE, usage, usageReply, 0)) { "decoder usage rejected" }
                            usageReply.readException()
                            check(usageReply.readInt() == ImageProtocol.VERSION && usageReply.readInt() > 0) { "decoder usage invalid" }
                            lease.cpuMs = usageReply.readLong()
                            check(lease.cpuMs >= 0 && usageReply.dataAvail() == 0) { "decoder usage invalid" }
                        } finally { usage.recycle(); usageReply.recycle() }
                        image
                    } catch (failure: Throwable) { output.close(); throw failure }
                } finally { data.recycle(); reply.recycle(); transferInput.close() }
            }
            val image = request.get(5, TimeUnit.SECONDS)
            lease.requests++
            if (lease.requests >= MAX_REQUESTS || lease.cpuMs >= MAX_CPU_MS) release("budget")
            else idle = expiry.schedule({ synchronized(this) { if (worker === lease) release("idle") } }, IDLE_MS, TimeUnit.MILLISECONDS)
            delivered = true
            owned.set(null)
            return image
        } catch (failure: Exception) {
            val cause = failure.cause ?: failure
            val code = Regex("decoder failed code=(-?[0-9]+)").find(cause.message.orEmpty())?.groupValues?.get(1).orEmpty()
            report("image_decode_failed", mapOf("kind" to kind.toString(), "elapsedMs" to (SystemClock.elapsedRealtime() - begin).toString(), "code" to code, "error" to cause.javaClass.simpleName))
            release("failure")
            throw failure
        } finally {
            if (!delivered) { abandoned.set(true); owned.getAndSet(null)?.close() }
            pendingInput.getAndSet(null)?.close()
            executor.shutdownNow()
        }
    }

    @Synchronized
    override fun close() { if (!closed) { closed = true; release("close") } }
}
