package com.zkwz.spatialstudio.compositor

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.FileObserver
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.Executors
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** Owned by the authorized foreground session. No PCM goes through the playback mixer. */
class MicrophoneSource(private val runtime: File, private val volumePercent: () -> Int) {
    private val input = Mutex()
    private val testSession = Mutex()
    private var recorder: AudioRecord? = null
    @Volatile var guestRecording = false
        private set
    private var testClip: ByteBuffer? = null
    private val pcm = ByteArray(960) // 10 ms at 48 kHz, mono signed 16-bit
    private val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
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
                    // POLLOUT accounts for socket packet overhead as well as PCM. A 4 KiB
                    // send buffer can stop reporting writable after just one 10 ms write.
                    socket.sendBufferSize = 64 * 1024
                    report("connected")
                    stage = "capture"
                    // Never change the priority of a shared coroutine worker.
                    Executors.newSingleThreadExecutor { task -> Thread(task, "spatial-mic") }
                        .asCoroutineDispatcher().use { dispatcher ->
                            withContext(dispatcher) { handleCapture(socket) }
                        }
                    report("disconnected")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                report("${stage}_${failure.javaClass.simpleName}")
            }
        }
    }

    // A test taps the same adjusted samples when Linux is recording. Otherwise
    // it drives the reader itself. Only one reader can advance the hardware.
    @SuppressLint("MissingPermission")
    private fun startInput() {
        if (recorder != null) return
        val active = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .build()
        recorder = active
        active.startRecording()
        report("recording")
    }

    private fun releaseIfIdle() {
        if (guestRecording || testClip != null) return
        recorder?.release() ?: return
        recorder = null
        pcm.fill(0)
        report("idle")
    }

    private fun readBatch(): Int {
        val count = recorder!!.read(pcm, 0, pcm.size)
        if (count > 0) {
            val volume = volumePercent()
            if (volume != 100) applyMicrophoneVolume(samples, count / 2, volume)
            testClip?.let { it.put(pcm, 0, minOf(count, it.remaining())) }
        }
        return count
    }

    private suspend fun handleCapture(socket: LocalSocket) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: SecurityException) {
            report("priority_inherited")
        }
        val control = DataInputStream(socket.inputStream)
        var droppedFrames = 0L
        val poll = StructPollfd().apply { fd = socket.fileDescriptor }
        val descriptors = arrayOf(poll)
        try {
            while (currentCoroutineContext().isActive) {
                // Poll after the hardware read so writability reflects the current batch.
                val count = if (guestRecording) input.withLock { readBatch() } else 0
                if (count < 0) {
                    report("read_error_$count")
                    break
                }
                poll.events = (OsConstants.POLLIN or if (guestRecording) OsConstants.POLLOUT else 0).toShort()
                Os.poll(descriptors, if (guestRecording) 0 else 250)
                val events = poll.revents.toInt()
                if (events and (OsConstants.POLLHUP or OsConstants.POLLERR or OsConstants.POLLNVAL) != 0) break
                if (events and OsConstants.POLLIN != 0) {
                    when (control.read()) {
                        -1 -> break
                        0 -> {
                            input.withLock {
                                guestRecording = false
                                releaseIfIdle()
                            }
                            // Stop carries five frame/event counters from microphone.c, never audio.
                            StructuredLog.event(LogLevel.DEBUG, Component.NATIVE_BRIDGE, Events.MICROPHONE,
                                result = "capture_stats", fields = mapOf(
                                    "startupFrames" to control.readInt().toUInt().toString(),
                                    "deliveredFrames" to control.readInt().toUInt().toString(),
                                    "silenceFrames" to control.readInt().toUInt().toString(),
                                    "trimmedFrames" to control.readInt().toUInt().toString(),
                                    "recoveries" to control.readInt().toUInt().toString(),
                                    "droppedFrames" to droppedFrames.toString()
                                ))
                            droppedFrames = 0
                        }
                        1 -> input.withLock {
                            startInput()
                            guestRecording = true
                        }
                    }
                    continue
                }
                // Drop late samples under backpressure instead of blocking foreground teardown.
                if (count > 0 && currentCoroutineContext().isActive) {
                    if (events and OsConstants.POLLOUT != 0) socket.outputStream.write(pcm, 0, count)
                    else droppedFrames += count / 2
                }
            }
        } finally {
            withContext(NonCancellable) {
                input.withLock {
                    guestRecording = false
                    releaseIfIdle()
                }
            }
        }
    }

    suspend fun test(
        stopRecording: Deferred<Unit>,
        progress: (playing: Boolean, frames: Int, total: Int) -> Unit,
    ) = testSession.withLock {
        recordAndPlay(stopRecording, progress)
    }

    private suspend fun recordAndPlay(
        stopRecording: Deferred<Unit>,
        progress: (Boolean, Int, Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val clip = ByteBuffer.allocate(48000 * 2 * 5)
        try {
            try {
                input.withLock {
                    testClip = clip
                    startInput()
                }
                while (!stopRecording.isCompleted) {
                    ensureActive()
                    val (size, tapping) = input.withLock {
                        if (!guestRecording && readBatch() < 0) throw java.io.IOException("Microphone read failed")
                        clip.position() to guestRecording
                    }
                    progress(false, size / 2, clip.capacity() / 2)
                    if (size == clip.capacity()) break
                    if (tapping) delay(20)
                }
            } finally {
                withContext(NonCancellable) {
                    input.withLock {
                        testClip = null
                        releaseIfIdle()
                    }
                }
            }
            ensureActive()
            val bytes = clip.position()
            if (bytes > 0) playClip(clip.array(), bytes, progress)
        } finally {
            clip.array().fill(0)
        }
    }

    private suspend fun playClip(data: ByteArray, bytes: Int, progress: (Boolean, Int, Int) -> Unit) {
        val track = AudioTrack.Builder()
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        try {
            val written = track.write(data, 0, bytes)
            if (written != bytes) throw java.io.IOException("Microphone playback write failed")
            currentCoroutineContext().ensureActive()
            track.play()
            val total = written / 2
            while (true) {
                val frames = track.playbackHeadPosition
                if (frames >= total || track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                progress(true, frames, total)
                delay(20)
            }
        } finally {
            track.release()
        }
    }

    private fun report(state: String) {
        StructuredLog.event(LogLevel.DEBUG, Component.NATIVE_BRIDGE, Events.MICROPHONE, result = state)
    }
}

/** In-place S16LE gain. The caller leaves unity samples untouched. */
private fun applyMicrophoneVolume(samples: ShortBuffer, count: Int, percent: Int) {
    for (index in 0 until count) {
        val scaled = samples.get(index).toInt() * percent / 100
        samples.put(index, scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
    }
}
