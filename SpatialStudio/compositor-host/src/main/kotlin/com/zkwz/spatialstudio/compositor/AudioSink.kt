package com.zkwz.spatialstudio.compositor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Guest mix (s16le/48kHz/stereo) → AudioTrack low-latency.
 * Playback only. MicrophoneSource owns capture independently.
 */
internal class AudioSink(private val fifo: File, private val spectrum: OutputSpectrum) {
    private val stopped = AtomicBoolean(false)
    // Closing the write end wakes poll even when no Guest ever opened the audio FIFO.
    private val cancel = ParcelFileDescriptor.createPipe()
    private var thread: Thread? = null

    fun start() {
        if (thread != null) return
        thread = Thread({
            var track: AudioTrack? = null
            try {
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
                    .setBufferSizeInBytes((min * 2).coerceAtLeast(1920))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
                track.play()
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                    result = "ok", fields = mapOf("audio" to "started"),
                )
                val buf = ByteArray(1920)
                val wake = StructPollfd().apply { fd = cancel[0].fileDescriptor; events = OsConstants.POLLIN.toShort() }
                val audio = StructPollfd().apply { events = OsConstants.POLLIN.toShort() }
                val waitFifo = arrayOf(wake)
                val waitAudio = arrayOf(wake, audio)
                while (!stopped.get()) {
                    if (!fifo.exists()) { Os.poll(waitFifo, 250); continue }
                    val reader = Os.open(fifo.absolutePath, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
                    try {
                        audio.fd = reader
                        while (!stopped.get()) {
                            Os.poll(waitAudio, -1)
                            if (wake.revents.toInt() != 0 || audio.revents.toInt() and OsConstants.POLLIN == 0) break
                            val n = Os.read(reader, buf, 0, buf.size)
                            if (n == 0) break
                            var offset = 0
                            while (offset < n) {
                                val written = track.write(buf, offset, n - offset)
                                if (written <= 0) throw java.io.IOException("AudioTrack.write: $written")
                                offset += written
                            }
                            spectrum.offer(buf, n)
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
