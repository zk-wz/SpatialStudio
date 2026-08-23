package com.zkwz.spatialstudio.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Surface
import java.io.File

/**
 * Looper-confined framework player. Android MediaPlayer owns demux, QTI codec selection,
 * audio decode/output and A/V sync; compressed input is provided by a private read-only FD.
 */
class FrameworkMediaController(
    context: Context,
    private val source: File,
    surface: Surface,
    private val onSnapshot: (MediaPlaybackSnapshot) -> Unit,
) {
    private val ownerLooper = Looper.myLooper()
        ?: error("FrameworkMediaController requires a Looper thread")
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
        .build()
    private var resumeAfterFocusGain = false
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setOnAudioFocusChangeListener(::onAudioFocusChanged)
        .setWillPauseWhenDucked(true)
        .build()

    private var player: MediaPlayer? = null
    private var state = MediaPlaybackState.IDLE
    private var volume = 1f
    private var width = 0
    private var height = 0
    private var error: String? = null

    init {
        require(source.isFile) { "media source missing" }
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        mediaPlayer.setAudioAttributes(audioAttributes)
        mediaPlayer.setSurface(surface)
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            mediaPlayer.setDataSource(descriptor.fileDescriptor)
        }
        mediaPlayer.setOnVideoSizeChangedListener { _, w, h ->
            width = w
            height = h
            emit()
        }
        mediaPlayer.setOnPreparedListener {
            state = MediaPlaybackState.PAUSED
            emit()
            play()
        }
        mediaPlayer.setOnCompletionListener {
            state = MediaPlaybackState.COMPLETED
            emit()
        }
        mediaPlayer.setOnSeekCompleteListener { emit() }
        mediaPlayer.setOnErrorListener { _, what, extra ->
            error = "media-player-$what-$extra"
            state = MediaPlaybackState.ERROR
            emit()
            true
        }
        state = MediaPlaybackState.PREPARING
        emit()
        mediaPlayer.prepareAsync()
    }

    fun execute(command: MediaCommand): MediaPlaybackSnapshot {
        checkThread()
        when (command) {
            MediaCommand.Play -> play()
            MediaCommand.Pause -> pause(userInitiated = true)
            is MediaCommand.SeekTo -> seekTo(command.positionMs)
            is MediaCommand.SetVolume -> setVolume(command.volume)
            MediaCommand.Close -> Unit
        }
        return snapshot()
    }

    fun attachSurface(surface: Surface?) {
        checkThread()
        if (state != MediaPlaybackState.RELEASED) {
            runCatching { player?.setSurface(surface) }
        }
    }

    fun snapshot(): MediaPlaybackSnapshot {
        checkThread()
        val mediaPlayer = player
        val prepared = state in PREPARED_STATES
        val position = if (prepared) runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L) else 0L
        val duration = if (prepared) runCatching { mediaPlayer?.duration?.toLong() ?: 0L }.getOrDefault(0L) else 0L
        return MediaPlaybackSnapshot(state, position, duration, width, height, volume, error)
    }

    fun metrics(): MediaPlaybackMetrics {
        checkThread()
        val bundle = runCatching { player?.metrics }.getOrNull() ?: return MediaPlaybackMetrics()
        return MediaPlaybackMetrics(
            framesPlayed = bundle.numberMetric(MediaPlayer.MetricsConstants.FRAMES)?.toInt() ?: -1,
            framesDropped = bundle.numberMetric(MediaPlayer.MetricsConstants.FRAMES_DROPPED)?.toInt() ?: -1,
            playingMs = bundle.numberMetric(MediaPlayer.MetricsConstants.PLAYING)?.toLong() ?: -1L,
            errors = bundle.numberMetric(MediaPlayer.MetricsConstants.ERRORS)?.toInt() ?: -1,
            videoMime = bundle.getString(MediaPlayer.MetricsConstants.MIME_TYPE_VIDEO, ""),
            videoCodec = bundle.getString(MediaPlayer.MetricsConstants.CODEC_VIDEO, ""),
            audioMime = bundle.getString(MediaPlayer.MetricsConstants.MIME_TYPE_AUDIO, ""),
            audioCodec = bundle.getString(MediaPlayer.MetricsConstants.CODEC_AUDIO, ""),
        )
    }

    fun release(): MediaPlaybackMetrics {
        checkThread()
        if (state == MediaPlaybackState.RELEASED) return MediaPlaybackMetrics()
        val finalMetrics = metrics()
        audioManager.abandonAudioFocusRequest(focusRequest)
        runCatching { player?.setSurface(null) }
        runCatching { player?.release() }
        player = null
        state = MediaPlaybackState.RELEASED
        emit()
        return finalMetrics
    }

    private fun play() {
        if (state !in setOf(MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED)) return
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            resumeAfterFocusGain = true
            return
        }
        val mediaPlayer = player ?: return
        if (state == MediaPlaybackState.COMPLETED) mediaPlayer.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
        mediaPlayer.start()
        state = MediaPlaybackState.PLAYING
        resumeAfterFocusGain = false
        emit()
    }

    private fun pause(userInitiated: Boolean) {
        if (state != MediaPlaybackState.PLAYING) return
        player?.pause()
        state = MediaPlaybackState.PAUSED
        if (userInitiated) resumeAfterFocusGain = false
        emit()
    }

    private fun seekTo(positionMs: Long) {
        if (state !in PREPARED_STATES) return
        val duration = runCatching { player?.duration?.toLong() ?: 0L }.getOrDefault(0L)
        val target = positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
        player?.seekTo(target, MediaPlayer.SEEK_CLOSEST)
        emit()
    }

    private fun setVolume(requested: Float) {
        volume = requested.coerceIn(0f, 1f)
        player?.setVolume(volume, volume)
        emit()
    }

    private fun onAudioFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                resumeAfterFocusGain = state == MediaPlaybackState.PLAYING
                pause(userInitiated = false)
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterFocusGain) play()
        }
    }

    private fun emit() = onSnapshot(snapshot())

    private fun checkThread() {
        check(Looper.myLooper() == ownerLooper) { "MediaPlayer accessed from a different thread" }
    }

    companion object {
        private val PREPARED_STATES = setOf(
            MediaPlaybackState.PLAYING,
            MediaPlaybackState.PAUSED,
            MediaPlaybackState.COMPLETED,
        )
    }
}

@Suppress("DEPRECATION")
private fun android.os.PersistableBundle.numberMetric(key: String): Number? = get(key) as? Number
