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
    override val fallbackReason: String = "",
    private var initial: MediaPlaybackSnapshot = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING),
    private val onSnapshot: (MediaPlaybackSnapshot) -> Unit,
) : HostMediaController {
    override val backend = MediaBackend.FRAMEWORK_MEDIAPLAYER
    private val appFilesRoot = context.filesDir.canonicalFile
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
    private var volume = initial.volume
    private var speed = initial.speed
    private var qualityPreset = MediaQualityPreset.BALANCED
    private var tracks = emptyList<MediaTrack>()
    private var width = 0
    private var height = 0
    private var error: String? = null
    private var commandError: String? = null

    init {
        require(source.isFile) { "media source missing" }
        require(source.canonicalFile.toPath().startsWith(File(appFilesRoot, "linux/home").canonicalFile.toPath())) {
            "media source outside Linux home"
        }
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        try {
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
            refreshTracks()
            state = MediaPlaybackState.PAUSED
            setVolume(volume)
            setSpeed(speed)
            if (initial.positionMs > 0) seekTo(initial.positionMs)
            initial.tracks.firstOrNull { it.type == MediaTrackType.AUDIO && it.selected }
                ?.let { selectTrack(it.id, MediaTrackType.AUDIO) }
            if (initial.state !in setOf(MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED)) play()
            else emit()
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
        } catch (failure: Exception) {
            mediaPlayer.release()
            player = null
            throw failure
        }
    }

    override fun execute(command: MediaCommand): MediaPlaybackSnapshot {
        checkThread()
        commandError = null
        if (state == MediaPlaybackState.PREPARING) initial = initial.withDeferred(command)
        when (command) {
            MediaCommand.Play -> play()
            MediaCommand.Pause -> pause(userInitiated = true)
            is MediaCommand.SeekTo -> seekTo(command.positionMs)
            is MediaCommand.SetVolume -> setVolume(command.volume)
            is MediaCommand.SetSpeed -> setSpeed(command.speed)
            is MediaCommand.SetQualityPreset -> commandError = "quality-unsupported-by-framework"
            is MediaCommand.SelectAudioTrack -> selectTrack(command.trackId, MediaTrackType.AUDIO)
            is MediaCommand.SetDecoderMode -> commandError = "decoder-selection-unsupported-by-framework"
            is MediaCommand.SetAudioDelay -> commandError = "audio-delay-unsupported-by-framework"
            is MediaCommand.SetSubtitlesEnabled,
            is MediaCommand.SelectSubtitleTrack,
            is MediaCommand.AddExternalSubtitle -> commandError = "subtitles-unsupported-by-framework"
            MediaCommand.Close -> Unit
        }
        return snapshot()
    }

    override fun attachSurface(surface: Surface?, onDetached: () -> Unit) {
        checkThread()
        if (state != MediaPlaybackState.RELEASED) {
            runCatching { player?.setSurface(surface) }
        }
        onDetached()
    }

    override fun snapshot(): MediaPlaybackSnapshot {
        checkThread()
        val mediaPlayer = player
        val prepared = state in PREPARED_STATES
        val position = if (prepared) runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L) else 0L
        val duration = if (prepared) runCatching { mediaPlayer?.duration?.toLong() ?: 0L }.getOrDefault(0L) else 0L
        return MediaPlaybackSnapshot(
            state = state,
            positionMs = position,
            durationMs = duration,
            width = width,
            height = height,
            volume = volume,
            speed = speed,
            qualityPreset = qualityPreset,
            tracks = tracks,
            capabilities = MediaCapabilities(speed = true, audioTracks = true),
            backend = backend,
            fallbackReason = fallbackReason,
            commandError = commandError,
            error = error,
        )
    }

    override fun metrics(): MediaPlaybackMetrics {
        checkThread()
        val bundle = runCatching { player?.metrics }.getOrNull() ?: return baseMetrics()
        return MediaPlaybackMetrics(
            framesPlayed = bundle.numberMetric(MediaPlayer.MetricsConstants.FRAMES)?.toInt() ?: -1,
            framesDropped = bundle.numberMetric(MediaPlayer.MetricsConstants.FRAMES_DROPPED)?.toInt() ?: -1,
            playingMs = bundle.numberMetric(MediaPlayer.MetricsConstants.PLAYING)?.toLong() ?: -1L,
            errors = bundle.numberMetric(MediaPlayer.MetricsConstants.ERRORS)?.toInt() ?: -1,
            videoMime = bundle.getString(MediaPlayer.MetricsConstants.MIME_TYPE_VIDEO, ""),
            videoCodec = bundle.getString(MediaPlayer.MetricsConstants.CODEC_VIDEO, ""),
            audioMime = bundle.getString(MediaPlayer.MetricsConstants.MIME_TYPE_AUDIO, ""),
            audioCodec = bundle.getString(MediaPlayer.MetricsConstants.CODEC_AUDIO, ""),
            backend = backend,
            outputPath = MediaOutputPath.FRAMEWORK_SURFACE,
            fallbackReason = fallbackReason,
        )
    }

    override fun release(onReleased: () -> Unit): MediaPlaybackMetrics {
        checkThread()
        if (state == MediaPlaybackState.RELEASED) {
            onReleased()
            return baseMetrics()
        }
        val finalMetrics = metrics()
        audioManager.abandonAudioFocusRequest(focusRequest)
        runCatching { player?.setSurface(null) }
        runCatching { player?.release() }
        player = null
        state = MediaPlaybackState.RELEASED
        emit()
        onReleased()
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
        if (userInitiated) resumeAfterFocusGain = false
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
        require(requested.isFinite())
        volume = requested.coerceIn(0f, 1f)
        player?.setVolume(volume, volume)
        emit()
    }

    private fun setSpeed(requested: Float) {
        require(requested.isFinite())
        speed = requested.coerceIn(0.25f, 4f)
        if (state in PREPARED_STATES) {
            runCatching {
                player?.let { local ->
                    val wasPlaying = local.isPlaying
                    local.playbackParams = local.playbackParams.setSpeed(speed)
                    if (!wasPlaying) local.pause()
                }
            }.onFailure { commandError = "playback-speed-${it.javaClass.simpleName}" }
        }
        emit()
    }

    private fun selectTrack(trackId: Int, type: MediaTrackType) {
        val track = tracks.firstOrNull { it.id == trackId && it.type == type } ?: return
        runCatching { player?.selectTrack(track.id) }
            .onSuccess { refreshTracks() }
            .onFailure { commandError = "select-track-${it.javaClass.simpleName}" }
        emit()
    }

    private fun refreshTracks() {
        tracks = runCatching {
            player?.trackInfo.orEmpty().mapIndexedNotNull { index, info ->
                val type = when (info.trackType) {
                    MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO -> MediaTrackType.AUDIO
                    MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE,
                    MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT,
                    -> MediaTrackType.SUBTITLE
                    else -> return@mapIndexedNotNull null
                }
                val selectedIndex = runCatching {
                    player?.getSelectedTrack(info.trackType)
                }.getOrNull()
                MediaTrack(
                    id = index,
                    type = type,
                    language = info.language.orEmpty(),
                    selected = selectedIndex == index,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun baseMetrics() = MediaPlaybackMetrics(
        backend = backend,
        outputPath = MediaOutputPath.FRAMEWORK_SURFACE,
        fallbackReason = fallbackReason,
    )

    private fun onAudioFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> pause(userInitiated = true)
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
