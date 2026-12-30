package com.zkwz.spatialstudio.image

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/** Fixed integers plus exactly one FD; no paths, commands or input contents in the protocol. */
class ImageSocketBroker(private val path: File, private val decoder: HostImageDecoder) : AutoCloseable {
    private val stopped = AtomicBoolean()
    private val socket = LocalSocket(LocalSocket.SOCKET_SEQPACKET)
    private val server: LocalServerSocket
    private val thread: Thread

    init {
        path.parentFile?.mkdirs()
        if (path.exists()) {
            val previous = Os.lstat(path.path)
            check(OsConstants.S_ISSOCK(previous.st_mode) && previous.st_uid == Process.myUid()) { "decoder socket path occupied" }
            check(path.delete()) { "decoder stale socket removal failed" }
        }
        socket.bind(LocalSocketAddress(path.path, LocalSocketAddress.Namespace.FILESYSTEM))
        Os.chmod(path.path, 0x180) // 0600, with real kernel ownership.
        server = LocalServerSocket(socket.fileDescriptor)
        thread = Thread({ serve() }, "image-broker").apply { isDaemon = true; start() }
    }

    private fun serve() {
        while (!stopped.get()) {
            val client = try { server.accept() } catch (_: Exception) { break }
            client.use {
                var image: DecodedImage? = null
                try {
                    check(client.peerCredentials.uid == Process.myUid()) { "decoder peer rejected" }
                    client.soTimeout = 5000
                    val header = ByteArray(21)
                    val count = client.inputStream.read(header)
                    val descriptors = client.ancillaryFileDescriptors ?: emptyArray()
                    try {
                        check(count == 20 && descriptors.size == 1) { "decoder packet rejected" }
                        val fields = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                        check(fields.int == ImageProtocol.MAGIC && fields.int == ImageProtocol.VERSION) { "decoder header rejected" }
                        val kind = fields.int
                        val width = fields.int
                        val height = fields.int
                        ParcelFileDescriptor.dup(descriptors.single()).use { encoded -> image = decoder.decode(encoded, kind, width, height, reusePixels = true) }
                    } finally {
                        for (fd in descriptors) runCatching { Os.close(fd) }
                    }
                    val decoded = checkNotNull(image)
                    client.setFileDescriptorsForSend(arrayOf(decoded.fd.fileDescriptor))
                    client.outputStream.write(ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
                        .putInt(ImageProtocol.MAGIC).putInt(ImageProtocol.VERSION).putInt(0)
                        .putInt(decoded.width).putInt(decoded.height).putInt(decoded.stride).array())
                    client.setFileDescriptorsForSend(null)
                } catch (failure: Exception) {
                    // The v1 status stays nonzero on failure and carries no FD.
                    // A cache hit throws directly; worker failures arrive via Future.get.
                    val status = when (((failure.cause ?: failure) as? ImageDecodeException)?.code) {
                        -14, -15, -16, -17 -> 2 // Rejected content or missing resource.
                        -11, -13, -18 -> 3 // Worker, input or output budget.
                        else -> 1 // Transport, framing or isolation failure.
                    }
                    runCatching {
                        client.setFileDescriptorsForSend(null)
                        client.outputStream.write(ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
                            .putInt(ImageProtocol.MAGIC).putInt(ImageProtocol.VERSION).putInt(status)
                            .putInt(0).putInt(0).putInt(0).array())
                    }
                } finally { image?.close() }
            }
        }
    }

    override fun close() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { server.close() }
        runCatching { socket.close() }
        decoder.close()
        runCatching { path.delete() }
    }
}
