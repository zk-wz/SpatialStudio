package com.zkwz.spatialstudio.compositor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Guest mix (s16le/48kHz/stereo) → AudioTrack low-latency.
 * Playback only. MicrophoneSource owns capture independently.
 */
internal class AudioSink(
    private val fifo: File,
    private val spectrum: OutputSpectrum,
    private val guestRecording: () -> Boolean,
) {
    private companion object {
        const val FRAME_BYTES = 4 // stereo S16LE
        const val BLOCK_BYTES = 512 * FRAME_BYTES // one minimum Pulse graph cycle
        const val MIX_BYTES = 1024 * FRAME_BYTES // one default PipeWire quantum
        const val SILENCE_FRAMES = 20 * 48
        const val LOW_FRAMES = 24 * 48
        const val RESERVE_FRAMES = 60 * 48
    }

    private val stopped = AtomicBoolean(false)
    // Closing the write end wakes poll even when no Guest ever opened the audio FIFO.
    private val cancel = ParcelFileDescriptor.createPipe()
    private var thread: Thread? = null

    fun start() {
        if (thread != null) return
        thread = Thread({
            var track: AudioTrack? = null
            try {
                // Keep the PCM pump schedulable during window/scene changes, not the FFT worker.
                val priority = try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                    "audio"
                } catch (_: SecurityException) {
                    "inherited"
                }
                val min = AudioTrack.getMinBufferSize(
                    48000,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(48000)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build(),
                    )
                    .setBufferSizeInBytes((min * 2).coerceAtLeast(BLOCK_BYTES))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
                track.play()
                val bufferFrames = track.bufferSizeInFrames
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                    result = "ok", fields = mapOf(
                        "audio" to "started", "priority" to priority,
                        "audioSessionId" to track.audioSessionId.toString(),
                        "bufferFrames" to bufferFrames.toString(),
                    ),
                )
                // Both Os.read and AudioTrack.write can use the same native storage.
                val buf = ByteBuffer.allocateDirect(MIX_BYTES)
                val wake = StructPollfd().apply { fd = cancel[0].fileDescriptor; events = OsConstants.POLLIN.toShort() }
                val audio = StructPollfd().apply { events = OsConstants.POLLIN.toShort() }
                val reserve = DuplexReserve(bufferFrames)
                var submitted = 0L
                var reportAt = 48000L * 10
                var batches = 0
                var maxFifoWaitNs = 0L
                var maxWriteNs = 0L
                val waitFifo = arrayOf(wake)
                val waitAudio = arrayOf(wake, audio)
                while (!stopped.get()) {
                    if (!fifo.exists()) { Os.poll(waitFifo, 250); continue }
                    val reader = Os.open(fifo.absolutePath, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
                    try {
                        audio.fd = reader
                        reserve.reset()
                        buf.clear()
                        while (!stopped.get()) {
                            val waitStart = System.nanoTime()
                            Os.poll(waitAudio, -1)
                            if (wake.revents.toInt() != 0 || audio.revents.toInt() and OsConstants.POLLIN == 0) break
                            // Drain available PCM before the non-blocking tunnel runs out of FIFO space.
                            // O_NONBLOCK never waits to fill the larger single-direction batch.
                            val duplex = guestRecording()
                            buf.limit(if (duplex) BLOCK_BYTES else MIX_BYTES)
                            if (Os.read(reader, buf) == 0) break
                            if (submitted != 0L) maxFifoWaitNs = maxOf(maxFifoWaitNs, System.nanoTime() - waitStart)
                            batches++
                            val end = buf.position()
                            buf.flip()
                            // A FIFO is a byte stream. Carry a split frame into the next read.
                            buf.limit(end - end % FRAME_BYTES)
                            if (duplex) reserve.observe(buf) else reserve.reset()
                            val writeStart = System.nanoTime()
                            while (buf.hasRemaining()) {
                                val written = track.write(buf, buf.remaining(), AudioTrack.WRITE_BLOCKING)
                                if (written <= 0) throw java.io.IOException("AudioTrack.write: $written")
                            }
                            maxWriteNs = maxOf(maxWriteNs, System.nanoTime() - writeStart)
                            submitted += buf.limit() / FRAME_BYTES
                            if (duplex) submitted += reserve.refill(track, submitted)
                            if (submitted >= reportAt) {
                                // Playback-head positions wrap at 32 bits. Count events separately from frames.
                                val queued = (submitted.toInt() - track.playbackHeadPosition).toUInt()
                                StructuredLog.event(LogLevel.DEBUG, Component.NATIVE_BRIDGE, Events.AUDIO_PLAYBACK,
                                    result = "playback_stats", fields = mapOf(
                                        "submittedFrames" to submitted.toString(),
                                        "queuedFrames" to queued.toString(),
                                        "reserveFrames" to reserve.added.toString(),
                                        "underrunCount" to track.underrunCount.toString(),
                                        "readBatches" to batches.toString(),
                                        "maxFifoWaitUs" to (maxFifoWaitNs / 1000).toString(),
                                        "maxWriteUs" to (maxWriteNs / 1000).toString(),
                                    ))
                                reportAt += 48000L * 10
                                batches = 0
                                maxFifoWaitNs = 0L
                                maxWriteNs = 0L
                            }
                            spectrum.offer(buf)
                            if (end == buf.limit()) {
                                buf.clear()
                            } else {
                                buf.limit(end)
                                buf.compact()
                            }
                        }
                    } finally { Os.close(reader) }
                }
            } catch (e: Exception) {
                if (!stopped.get()) {
                    StructuredLog.event(
                        LogLevel.WARN, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                        result = "error", errorCode = ErrorCode.AUDIO_START_FAILED,
                        fields = mapOf("detail" to (e.message ?: "")),
                    )
                }
            } finally {
                cancel[0].close(); cancel[1].close()
                runCatching { track?.stop() }
                runCatching { track?.release() }
            }
        }, "spatial-audio").also { it.start() }
    }

    // Both clocks keep running after a late graph cycle. Equal input and output rates
    // cannot restore the lost headroom. Only extend a digital pause during duplex use.
    private inner class DuplexReserve(capacity: Int) {
        private val target = minOf(capacity, RESERVE_FRAMES)
        private val zeros = ByteBuffer.allocateDirect(maxOf(BLOCK_BYTES, target * FRAME_BYTES))
        private var silent = 0
        var added = 0L
            private set

        fun reset() { silent = 0 }

        fun observe(pcm: ByteBuffer) {
            zeros.clear().limit(pcm.remaining())
            silent = if (guestRecording() && pcm == zeros) {
                minOf(SILENCE_FRAMES, silent + pcm.remaining() / FRAME_BYTES)
            } else 0
        }

        fun refill(track: AudioTrack, submitted: Long): Int {
            if (silent < SILENCE_FRAMES || !guestRecording()) return 0
            reset()
            val queued = (submitted.toInt() - track.playbackHeadPosition).toUInt()
            if (queued >= minOf(LOW_FRAMES, target).toUInt()) return 0
            zeros.clear().limit((target - queued.toInt()) * FRAME_BYTES)
            val bytes = track.write(zeros, zeros.remaining(), AudioTrack.WRITE_NON_BLOCKING)
            if (bytes < 0) throw java.io.IOException("AudioTrack reserve write: $bytes")
            val frames = bytes / FRAME_BYTES
            added += frames
            return frames
        }
    }

    fun stop() {
        stopped.set(true)
        cancel[1].close()
        thread = null
    }
}
