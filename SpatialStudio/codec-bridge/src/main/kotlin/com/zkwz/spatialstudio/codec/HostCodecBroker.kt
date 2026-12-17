package com.zkwz.spatialstudio.codec

import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Version 1/2: bounded compressed packets in, real hardware YUV420 frames out. */
class HostCodecBroker(
    private val uid: Int,
    private val event: (String, Map<String, Any>) -> Unit,
) : Closeable {
    private var listener: LocalServerSocket? = null
    private val sockets = mutableSetOf<LocalSocket>()
    private val workers = ThreadPoolExecutor(0, 2, 15, TimeUnit.SECONDS, SynchronousQueue<Runnable>()) { task ->
        Thread(task, "spatial-codec").apply { isDaemon = true }
    }

    @Synchronized
    fun environment(): Map<String, String> {
        // A replacement listener must not depend on the old endpoint being released.
        val server = listener ?: LocalServerSocket("spatialstudio.codec.$uid.${UUID.randomUUID()}").also { bound ->
            listener = bound
            Thread({ accept(bound) }, "spatial-codec-accept").apply { isDaemon = true; start() }
        }
        return mapOf("SPATIAL_CODEC_SOCKET" to server.localSocketAddress.name, "SPATIAL_CODEC_UID" to uid.toString())
    }

    private fun accept(server: LocalServerSocket) {
        while (true) {
            val socket = try { server.accept() } catch (_: IOException) { break }
            try {
                socket.soTimeout = 15_000
                if (socket.peerCredentials.uid != uid) throw IOException("peer_uid")
                val accepted = synchronized(this) {
                    if (listener !== server) false else {
                        sockets.add(socket)
                        workers.execute { serve(socket) }
                        true
                    }
                }
                if (!accepted) socket.close()
            } catch (_: Exception) {
                synchronized(this) { sockets.remove(socket) }
                try { socket.close() } catch (_: IOException) { }
            }
        }
    }

    private fun serve(socket: LocalSocket) {
        val id = UUID.randomUUID().toString()
        var codec: MediaCodec? = null
        var frames = 0L
        var codecName = ""
        var reason = "closed"
        try {
            val input = DataInputStream(BufferedInputStream(socket.inputStream, 64 * 1024))
            val output = DataOutputStream(BufferedOutputStream(socket.outputStream, 128 * 1024))
            if (input.readInt() != MAGIC) throw IOException("protocol")
            val clientVersion = input.readInt()
            if (clientVersion !in 1..VERSION) throw IOException("protocol")
            val kind = input.readInt()
            val width = input.readInt()
            val height = input.readInt()
            val bits = input.readInt()
            val fps = input.readInt()
            val csdSize = input.readInt()
            if (kind !in 1..2 || bits != 8 || width !in 64..4096 || height !in 64..2160 || width % 2 != 0 || height % 2 != 0 || fps !in 1..120 || csdSize !in 0..MAX_CSD) throw IOException("configuration")
            val csd = ByteArray(csdSize).also { input.readFully(it) }
            val mime = if (kind == 1) "video/avc" else "video/hevc"
            val format = MediaFormat.createVideoFormat(mime, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_PACKET)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                if (csd.isNotEmpty()) setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(csd))
            }
            val candidates = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter {
                !it.isEncoder && !it.isAlias && it.isHardwareAccelerated && it.supportedTypes.any { type -> type == mime } &&
                    !it.name.contains("secure", ignoreCase = true)
            }.sortedByDescending { it.name.endsWith(".low_latency") }
            val info = candidates.firstOrNull { it.getCapabilitiesForType(mime).isFormatSupported(format) }
                ?: throw IOException("hardware_unavailable")
            codecName = info.name
            val decoder = MediaCodec.createByCodecName(codecName)
            codec = decoder
            if (!decoder.codecInfo.isHardwareAccelerated) throw IOException("not_hardware")
            decoder.configure(format, null, null, 0)
            decoder.start()
            val name = codecName.toByteArray(Charsets.UTF_8)
            output.writeInt(0); output.writeInt(name.size); output.write(name); output.flush()
            event("guest_codec_open", mapOf("decoder_id" to id, "peer_pid" to socket.peerCredentials.pid, "protocol_version" to clientVersion, "codec" to codecName, "width" to width, "height" to height, "transport" to "cpu_yuv_copy", "hardware" to true))
            val bufferInfo = MediaCodec.BufferInfo()
            val layout = CodecPixels.Layout()
            var packet = ByteArray(0)
            var packed = ByteArray(0)
            var formatOut: MediaFormat? = null
            var ended = false
            while (true) {
                when (input.readInt()) {
                    OP_SUBMIT -> {
                        val n = input.readInt()
                        val pts = input.readLong()
                        if (n !in 0..MAX_PACKET) throw IOException("packet_length")
                        // Consume the entire packet even on AGAIN, without holding a codec slot during socket I/O.
                        if (packet.size < n) packet = ByteArray(n)
                        input.readFully(packet, 0, n)
                        val index = decoder.dequeueInputBuffer(0)
                        if (index < 0) output.writeInt(AGAIN)
                        else {
                            val buffer = decoder.getInputBuffer(index) ?: throw IOException("input_buffer")
                            if (buffer.capacity() < n) throw IOException("input_capacity")
                            buffer.clear(); buffer.put(packet, 0, n)
                            decoder.queueInputBuffer(index, 0, n, pts, if (n == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                            output.writeInt(OK)
                        }
                        output.flush()
                    }
                    OP_RECEIVE -> {
                        val wait = input.readInt()
                        if (wait !in 0..20_000) throw IOException("wait_budget")
                        if (ended) { output.writeInt(EOF); output.flush(); continue }
                        var index = decoder.dequeueOutputBuffer(bufferInfo, wait.toLong())
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            formatOut = decoder.outputFormat
                            index = decoder.dequeueOutputBuffer(bufferInfo, 0)
                        }
                        if (index < 0) { output.writeInt(AGAIN); output.flush(); continue }
                        ended = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (bufferInfo.size == 0 && ended) {
                            decoder.releaseOutputBuffer(index, false)
                            output.writeInt(EOF); output.flush(); continue
                        }
                        val pts = bufferInfo.presentationTimeUs
                        val w: Int
                        val h: Int
                        val formatForFrame: MediaFormat
                        try {
                            val image = decoder.getOutputImage(index) ?: throw IOException("output_image")
                            image.use {
                                val crop = image.cropRect
                                w = crop.width(); h = crop.height()
                                if (image.format != ImageFormat.YUV_420_888 || w !in 64..4096 || h !in 64..2160 || w % 2 != 0 || h % 2 != 0 || crop.left % 2 != 0 || crop.top % 2 != 0) throw IOException("output_format")
                                val planes = image.planes
                                if (planes.size != 3) throw IOException("output_format")
                                val size = w * h * 3 / 2
                                if (packed.size != size) packed = ByteArray(size)
                                layout.pack(crop, planes, packed)
                            }
                            formatForFrame = formatOut ?: decoder.outputFormat
                        } finally { decoder.releaseOutputBuffer(index, false) }
                        // Only the connection's private I420 copy and frame metadata survive backpressure.
                        output.writeInt(FRAME)
                        output.writeInt(w); output.writeInt(h); output.writeLong(pts)
                        output.writeInt(formatForFrame.integerOrZero(MediaFormat.KEY_COLOR_RANGE))
                        output.writeInt(formatForFrame.integerOrZero(MediaFormat.KEY_COLOR_STANDARD))
                        output.writeInt(formatForFrame.integerOrZero(MediaFormat.KEY_COLOR_TRANSFER))
                        output.writeInt(packed.size); output.write(packed); output.flush()
                        frames++
                    }
                    OP_FLUSH -> { decoder.flush(); ended = false; formatOut = null; output.writeInt(OK); output.flush() }
                    OP_CLOSE -> { output.writeInt(OK); output.flush(); return }
                    OP_KEEPALIVE -> {
                        if (clientVersion < 2) throw IOException("protocol")
                        // An authenticated live consumer renews its connection lease.
                        // No codec queue, timestamp or frame state is changed.
                        output.writeInt(OK); output.flush()
                    }
                    else -> throw IOException("operation")
                }
            }
        } catch (error: Exception) {
            // Do not log payloads, full platform error strings, or paths.
            reason = when (error) {
                is java.io.EOFException -> "peer_closed"
                is java.net.SocketTimeoutException -> "idle_timeout"
                is IOException -> error.message?.takeIf { it in setOf("protocol", "configuration", "hardware_unavailable", "not_hardware", "input_buffer", "input_capacity", "packet_length", "wait_budget", "output_image", "output_format", "plane_bounds", "operation") } ?: "transport_error"
                is MediaCodec.CodecException -> "codec_error_${error.errorCode}"
                else -> error.javaClass.simpleName
            }
            try { DataOutputStream(socket.outputStream).apply { writeInt(ERROR); flush() } } catch (_: Exception) { }
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            try { socket.close() } catch (_: IOException) { }
            synchronized(this) { sockets.remove(socket) }
            event("guest_codec_close", mapOf("decoder_id" to id, "codec" to codecName, "frames" to frames, "reason" to reason, "transport" to "cpu_yuv_copy"))
        }
    }

    @Synchronized
    override fun close() {
        val server = listener
        listener = null
        if (server != null) {
            // Wake an accept already blocked on the old listener before closing its descriptor.
            try { Os.shutdown(server.fileDescriptor, OsConstants.SHUT_RDWR) } catch (_: ErrnoException) { }
            try { server.close() } catch (_: IOException) { }
        }
        sockets.toList().forEach { try { it.close() } catch (_: IOException) { } }
        sockets.clear()
    }

    companion object {
        const val MAGIC = 0x53434431
        const val VERSION = 2
        const val MAX_PACKET = 4 * 1024 * 1024
        const val MAX_CSD = 256 * 1024
        const val OP_SUBMIT = 1
        const val OP_RECEIVE = 2
        const val OP_FLUSH = 3
        const val OP_CLOSE = 4
        const val OP_KEEPALIVE = 5
        const val OK = 0
        const val ERROR = -1
        const val AGAIN = 2
        const val FRAME = 3
        const val EOF = 4

        private fun MediaFormat.integerOrZero(key: String) = if (containsKey(key)) getInteger(key) else 0

    }
}
