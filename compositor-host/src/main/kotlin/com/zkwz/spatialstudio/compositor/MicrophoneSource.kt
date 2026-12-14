package com.zkwz.spatialstudio.compositor

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.FileObserver
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** Owned by the authorized foreground session. No PCM goes through the playback mixer. */
class MicrophoneSource(private val runtime: File) {
    private val endpoint = File(runtime, "microphone.sock")

    // The helper publishes its listening socket by rename, including after a sidecar restart.
    suspend fun serve() {
        callbackFlow {
            val watcher = object : FileObserver(runtime, MOVED_TO) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == endpoint.name) trySend(Unit)
                }
            }
            watcher.startWatching()
            if (endpoint.exists()) trySend(Unit)
            awaitClose { watcher.stopWatching() }
        }.collectLatest {
            var stage = "connect"
            try {
                LocalSocket().use { socket ->
                    // Android creates the underlying fd lazily in connect().
                    socket.connect(LocalSocketAddress(endpoint.path, LocalSocketAddress.Namespace.FILESYSTEM))
                    stage = "buffer"
                    socket.sendBufferSize = 4096
                    report("connected")
                    stage = "capture"
                    handleCapture(socket)
                    report("disconnected")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                report("${stage}_${failure.javaClass.simpleName}")
            }
        }
    }

    @SuppressLint("MissingPermission") // The application's foreground permission flow owns serve().
    private suspend fun handleCapture(socket: LocalSocket) {
        val poll = StructPollfd().apply { fd = socket.fileDescriptor }
        val descriptors = arrayOf(poll)
        val pcm = ByteArray(960) // 10 ms at 48 kHz, mono signed 16-bit
        var recorder: AudioRecord? = null
        try {
            while (currentCoroutineContext().isActive) {
                poll.events = (OsConstants.POLLIN or if (recorder == null) 0 else OsConstants.POLLOUT).toShort()
                Os.poll(descriptors, if (recorder == null) 250 else 0)
                val events = poll.revents.toInt()
                if (events and (OsConstants.POLLHUP or OsConstants.POLLERR or OsConstants.POLLNVAL) != 0) break
                if (events and OsConstants.POLLIN != 0) {
                    when (socket.inputStream.read()) {
                        -1 -> break
                        0 -> {
                            recorder?.release()
                            recorder = null
                            report("idle")
                        }
                        1 -> {
                            recorder = AudioRecord.Builder()
                                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                                .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                                .build()
                            recorder.startRecording()
                            report("recording")
                        }
                    }
                    continue
                }
                val active = recorder ?: continue
                val count = active.read(pcm, 0, pcm.size)
                if (count < 0) {
                    report("read_error_$count")
                    break
                }
                // Drop late samples under backpressure instead of blocking foreground teardown.
                if (events and OsConstants.POLLOUT != 0 && currentCoroutineContext().isActive)
                    socket.outputStream.write(pcm, 0, count)
            }
        } finally {
            recorder?.release()
        }
    }

    private fun report(state: String) {
        StructuredLog.event(LogLevel.DEBUG, Component.NATIVE_BRIDGE, Events.MICROPHONE, result = state)
    }
}
