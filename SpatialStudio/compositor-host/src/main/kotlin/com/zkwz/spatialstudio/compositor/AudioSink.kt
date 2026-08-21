package com.zkwz.spatialstudio.compositor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pulse pipe-sink (s16le/48kHz/stereo) → AudioTrack low-latency.
 * Never logs PCM. Microphone is out of scope.
 */
class AudioSink(private val fifo: File) {
    private val stopped = AtomicBoolean(false)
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
                while (!stopped.get()) {
                    if (!fifo.exists()) {
                        Thread.sleep(250)
                        continue
                    }
                    FileInputStream(fifo).use { ins ->
                        val buf = ByteArray(1920)
                        while (!stopped.get()) {
                            val n = ins.read(buf)
                            if (n > 0) track.write(buf, 0, n)
                            else if (n < 0) break
                        }
                    }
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
                runCatching { track?.stop() }
                runCatching { track?.release() }
            }
        }, "spatial-audio").also { it.start() }
    }

    fun stop() {
        stopped.set(true)
        thread?.interrupt()
        thread = null
    }
}
