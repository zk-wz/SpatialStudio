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
internal class AudioSink(private val fifo: File, private val spectrum: OutputSpectrum) {
    private companion object {
        const val FRAME_BYTES = 4 // stereo S16LE
        const val BLOCK_BYTES = 480 * FRAME_BYTES // at most 10 ms per read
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
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                    result = "ok", fields = mapOf("audio" to "started", "priority" to priority),
                )
                // Both Os.read and AudioTrack.write can use the same native storage.
                val buf = ByteBuffer.allocateDirect(BLOCK_BYTES)
                val wake = StructPollfd().apply { fd = cancel[0].fileDescriptor; events = OsConstants.POLLIN.toShort() }
                val audio = StructPollfd().apply { events = OsConstants.POLLIN.toShort() }
                val waitFifo = arrayOf(wake)
                val waitAudio = arrayOf(wake, audio)
                while (!stopped.get()) {
                    if (!fifo.exists()) { Os.poll(waitFifo, 250); continue }
                    val reader = Os.open(fifo.absolutePath, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
                    try {
                        audio.fd = reader
                        buf.clear()
                        while (!stopped.get()) {
                            Os.poll(waitAudio, -1)
                            if (wake.revents.toInt() != 0 || audio.revents.toInt() and OsConstants.POLLIN == 0) break
                            if (Os.read(reader, buf) == 0) break
                            val end = buf.position()
                            buf.flip()
                            // A FIFO is a byte stream. Carry a split frame into the next read.
                            buf.limit(end - end % FRAME_BYTES)
                            while (buf.hasRemaining()) {
                                val written = track.write(buf, buf.remaining(), AudioTrack.WRITE_BLOCKING)
                                if (written <= 0) throw java.io.IOException("AudioTrack.write: $written")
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

    fun stop() {
        stopped.set(true)
        cancel[1].close()
        thread = null
    }
}
