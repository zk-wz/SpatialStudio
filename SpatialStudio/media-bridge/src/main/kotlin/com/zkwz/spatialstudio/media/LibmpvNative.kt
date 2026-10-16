package com.zkwz.spatialstudio.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Surface
import java.io.File
import kotlin.math.roundToLong

internal object LibmpvNative {
    init {
        System.loadLibrary("spatial_media")
    }

    external fun nativeCreate(): Long
    external fun nativeConfigureEnvironment(fontConfig: String, fontCache: String): Boolean
    external fun nativeSetOption(handle: Long, name: String, value: String): Int
    external fun nativeInitialize(handle: Long): Int
    external fun nativeAttachSurface(handle: Long, surface: Surface): Int
    external fun nativeCommand(handle: Long, arguments: Array<String>): Int
    external fun nativeSetFlag(handle: Long, name: String, value: Boolean): Int
    external fun nativeSetDouble(handle: Long, name: String, value: Double): Int
    external fun nativeSetString(handle: Long, name: String, value: String): Int
    external fun nativeGetLong(handle: Long, name: String): Long
    external fun nativeGetDouble(handle: Long, name: String): Double
    external fun nativeGetFlag(handle: Long, name: String): Int
    private external fun nativeGetUtf8(handle: Long, name: String): ByteArray?
    fun nativeGetString(handle: Long, name: String): String? = nativeGetUtf8(handle, name)?.toString(Charsets.UTF_8)
    external fun nativeWaitEvent(handle: Long, timeoutSeconds: Double): Int
    external fun nativeLastEventError(handle: Long): String?
    external fun nativeDestroy(handle: Long)
    external fun nativeErrorString(error: Int): String
}

internal class LibmpvMediaController(
    context: Context,
    private val source: File,
    surface: Surface,
    private val initial: MediaPlaybackSnapshot,
    private val onSnapshot: (MediaPlaybackSnapshot) -> Unit,
    private val benchmarkDecode: MediaBenchmarkDecode? = null,
) : HostMediaController {
    override val backend = MediaBackend.LIBMPV_ANDROID
    override val fallbackReason = ""

    private val ownerLooper = Looper.myLooper() ?: error("LibmpvMediaController requires a Looper thread")
    private val mainHandler = Handler(ownerLooper)
    private val appFilesRoot = context.filesDir.canonicalFile
    private val sourceDescriptor: ParcelFileDescriptor
    private val subtitleDescriptors = mutableListOf<ParcelFileDescriptor>()
    private val externalSubtitles = mutableListOf<String>()
    private val externalTrackIds = mutableMapOf<String, Int>()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setOnAudioFocusChangeListener(::onAudioFocusChanged, mainHandler)
        .setWillPauseWhenDucked(true)
        .build()

    private var handle = 0L
    private var released = false
    private var fileLoaded = false
    private var completed = false
    private var error: String? = null
    private var volume = initial.volume
    private var speed = initial.speed
    private var qualityPreset = initial.qualityPreset
    private var decoderMode = initial.decoderMode
    private var audioDelayMs = initial.audioDelayMs
    private var subtitlesEnabled = initial.subtitlesEnabled
    private var commandError: String? = null
    private var resumeAfterFocusGain = false
    private var loadStartedAtMs = SystemClock.elapsedRealtime()
    private var firstFrameMs = -1L
    private var playingStartedAtMs = -1L
    private var accumulatedPlayingMs = 0L
    private var configuredOutputSize = ""

    init {
        require(source.isFile) { "media source missing" }
        require(source.canonicalFile.toPath().startsWith(File(appFilesRoot, "linux/home").canonicalFile.toPath())) {
            "media source outside Linux home"
        }
        sourceDescriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val fontConfig = ensureFontConfig(context)
            check(LibmpvNative.nativeConfigureEnvironment(fontConfig.path, File(context.cacheDir, "fontconfig").apply {
                mkdirs()
            }.path)) { "libmpv environment setup failed" }
            handle = LibmpvNative.nativeCreate()
            if (handle == 0L) throw LibmpvInitializationException("libmpv-create-failed")
            LibmpvOptionPolicy.baseOptions.forEach { (name, value) -> requireOption(name, value) }
            requireOption("hwdec", if (decoderMode == MediaDecoderMode.SOFTWARE) "no" else "mediacodec")
            requireOption("vd-lavc-software-fallback", if (decoderMode == MediaDecoderMode.HARDWARE) "no" else "yes")
            requireOption("audio-delay", (audioDelayMs / 1000.0).toString())
            requireOption("sub-visibility", if (subtitlesEnabled) "yes" else "no")
            if (benchmarkDecode != null) {
                requireOption("hwdec", if (benchmarkDecode == MediaBenchmarkDecode.HARDWARE) "mediacodec" else "no")
                if (benchmarkDecode == MediaBenchmarkDecode.HARDWARE) requireOption("vd-lavc-software-fallback", "no")
                requireOption("start", "30")
            }
            LibmpvOptionPolicy.qualityOptions(qualityPreset).forEach { (name, value) -> requireOption(name, value) }
            requireOption("pause", "yes")
            requireOption("volume", (volume * 100.0).toString())
            requireOption("speed", speed.toString())
            if (initial.positionMs > 0) requireOption("start", (initial.positionMs / 1_000.0).toString())
            requireNative(LibmpvNative.nativeAttachSurface(handle, surface), "attach-surface")
            requireNative(LibmpvNative.nativeInitialize(handle), "initialize")
            if (initial.state !in setOf(MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED)) requestFocusAndPlay()
            requireNative(
                LibmpvNative.nativeCommand(
                    handle,
                    arrayOf("loadfile", "fd://${sourceDescriptor.fd}", "replace"),
                ),
                "loadfile",
            )
        } catch (throwable: Throwable) {
            if (handle != 0L) LibmpvNative.nativeDestroy(handle)
            handle = 0L
            audioManager.abandonAudioFocusRequest(focusRequest)
            sourceDescriptor.close()
            throw throwable
        }
        onSnapshot(snapshot())
    }

    override fun execute(command: MediaCommand): MediaPlaybackSnapshot {
        checkThread()
        if (released) return snapshot()
        commandError = null
        when (command) {
            MediaCommand.Play -> requestFocusAndPlay()
            MediaCommand.Pause -> pause(userInitiated = true)
            is MediaCommand.SeekTo -> command("seek", (command.positionMs.coerceAtLeast(0) / 1_000.0).toString(), "absolute+exact")
            is MediaCommand.SetVolume -> {
                require(command.volume.isFinite())
                volume = command.volume.coerceIn(0f, 1f)
                setDouble("volume", volume * 100.0)
            }
            is MediaCommand.SetSpeed -> {
                require(command.speed.isFinite())
                speed = command.speed.coerceIn(0.25f, 4f)
                setDouble("speed", speed.toDouble())
            }
            is MediaCommand.SetQualityPreset -> applyQuality(command.preset)
            // The owner restarts the session with its saved state for decoder changes.
            is MediaCommand.SetDecoderMode -> commandError = if (benchmarkDecode != null) "decode-mode-locked" else "decode-mode-requires-session-reload"
            is MediaCommand.SetAudioDelay -> {
                val value = command.offsetMs.coerceIn(-10_000, 10_000)
                setDouble("audio-delay", value / 1000.0)
                if (commandError == null) audioDelayMs = value
            }
            is MediaCommand.SetSubtitlesEnabled -> {
                setFlag("sub-visibility", command.enabled)
                if (commandError == null) subtitlesEnabled = command.enabled
            }
            is MediaCommand.SelectAudioTrack -> setString("aid", command.trackId.toString())
            is MediaCommand.SelectSubtitleTrack -> setString("sid", command.trackId?.toString() ?: "no")
            is MediaCommand.AddExternalSubtitle -> addExternalSubtitle(command.appFilesRelativePath)
            MediaCommand.Close -> Unit
        }
        return snapshot().also(onSnapshot)
    }

    override fun attachSurface(surface: Surface?, onDetached: () -> Unit) {
        error("Surface replacement is owned by the media session")
    }

    override fun snapshot(): MediaPlaybackSnapshot {
        checkThread()
        if (released) return MediaPlaybackSnapshot(MediaPlaybackState.RELEASED)
        drainEvents()
        val duration = getDouble("duration").takeIf { it.isFinite() }?.times(1_000)?.roundToLong() ?: 0L
        val position = getDouble("time-pos").takeIf { it.isFinite() }?.times(1_000)?.roundToLong() ?: 0L
        val paused = LibmpvNative.nativeGetFlag(handle, "pause") == 1
        val width = getLong("video-out-params/dw").validDimension()
        val height = getLong("video-out-params/dh").validDimension()
        if (width > 0 && height > 0) {
            val size = "${width}x$height"
            if (size != configuredOutputSize) {
                // TextureView's default size does not override explicit producer geometry.
                // Match the GL viewport to display dimensions, then let the host fit-center.
                setString("android-surface-size", size)
                if (commandError == null) configuredOutputSize = size
            }
        }
        val state = when {
            error != null -> MediaPlaybackState.ERROR
            completed || LibmpvNative.nativeGetFlag(handle, "eof-reached") == 1 -> MediaPlaybackState.COMPLETED
            !fileLoaded -> MediaPlaybackState.PREPARING
            paused -> MediaPlaybackState.PAUSED
            else -> MediaPlaybackState.PLAYING
        }
        updatePlayingClock(state == MediaPlaybackState.PLAYING)
        return MediaPlaybackSnapshot(
            state = state,
            positionMs = position.coerceAtLeast(0L),
            durationMs = duration.coerceAtLeast(0L),
            width = width,
            height = height,
            volume = volume,
            speed = speed,
            qualityPreset = qualityPreset,
            decoderMode = decoderMode,
            audioDelayMs = getDouble("audio-delay").takeIf { it.isFinite() }?.times(1000)?.roundToLong() ?: audioDelayMs,
            subtitlesEnabled = LibmpvNative.nativeGetFlag(handle, "sub-visibility") == 1,
            tracks = readTracks(),
            externalSubtitles = externalSubtitles.toList(),
            capabilities = MediaCapabilities(speed = true, quality = true, audioTracks = true, subtitles = true, decoderSelection = benchmarkDecode == null, audioDelay = true),
            backend = backend,
            commandError = commandError,
            error = error,
        )
    }

    override fun metrics(): MediaPlaybackMetrics {
        checkThread()
        val hwdec = LibmpvNative.nativeGetString(handle, "hwdec-current").orEmpty()
        val decoderDrops = LibmpvNative.nativeGetLong(handle, "decoder-frame-drop-count")
        val outputDrops = LibmpvNative.nativeGetLong(handle, "frame-drop-count")
        val avSyncSeconds = getDouble("avsync")
        return MediaPlaybackMetrics(
            decoderDrops = decoderDrops.takeIf { it >= 0 } ?: -1,
            outputDrops = outputDrops.takeIf { it >= 0 } ?: -1,
            currentVo = LibmpvNative.nativeGetString(handle, "current-vo").orEmpty(),
            framesDropped = knownDropCount(decoderDrops, outputDrops),
            playingMs = currentPlayingMs(),
            errors = if (error == null) 0 else 1,
            videoMime = LibmpvNative.nativeGetString(handle, "video-format").orEmpty(),
            videoCodec = LibmpvNative.nativeGetString(handle, "video-codec").orEmpty(),
            audioCodec = LibmpvNative.nativeGetString(handle, "audio-codec-name").orEmpty(),
            backend = backend,
            decodePath = decodePathFor(hwdec),
            outputPath = MediaOutputPath.ANDROID_OPENGL_SURFACE,
            hwdecApi = hwdec,
            playbackRestartObservedMs = firstFrameMs,
            avSyncDeltaMs = if (avSyncSeconds.isFinite()) avSyncSeconds * 1_000.0 else Double.NaN,
            fallbackReason = if (hwdec == "no" && benchmarkDecode == null && decoderMode == MediaDecoderMode.AUTO) "auto-selected-ffmpeg-software" else "",
        )
    }

    override fun release(onReleased: () -> Unit): MediaPlaybackMetrics {
        checkThread()
        if (released) {
            onReleased()
            return MediaPlaybackMetrics(backend = backend, outputPath = MediaOutputPath.ANDROID_OPENGL_SURFACE)
        }
        val finalMetrics = metrics()
        released = true
        updatePlayingClock(false)
        audioManager.abandonAudioFocusRequest(focusRequest)
        LibmpvNative.nativeDestroy(handle)
        handle = 0L
        subtitleDescriptors.forEach { runCatching { it.close() } }
        subtitleDescriptors.clear()
        sourceDescriptor.close()
        onReleased()
        return finalMetrics
    }

    private fun drainEvents() {
        repeat(64) {
            val event = LibmpvNative.nativeWaitEvent(handle, 0.0)
            if (event == 0) return
                when (event) {
                    MPV_EVENT_FILE_LOADED -> {
                        fileLoaded = true
                        completed = false
                        val restore = initial.externalSubtitles
                        if (restore.isEmpty() && initial.tracks.none { it.type == MediaTrackType.SUBTITLE }) {
                            MediaBrowser(appFilesRoot, File(appFilesRoot, "linux/home")).matchingSubtitle(source)
                                ?.let { addExternalSubtitle(it.relativePath) }
                        } else restore.forEach(::addExternalSubtitle)
                        initial.tracks.firstOrNull { it.type == MediaTrackType.AUDIO && it.selected }
                            ?.let { setString("aid", it.id.toString()) }
                        if (initial.tracks.any { it.type == MediaTrackType.SUBTITLE }) {
                            setString("sid", initial.tracks.firstOrNull {
                                it.type == MediaTrackType.SUBTITLE && it.selected
                            }?.id?.toString() ?: "no")
                        }
                    }
                    MPV_EVENT_END_FILE -> {
                        val nativeError = LibmpvNative.nativeLastEventError(handle)
                        if (nativeError.isNullOrBlank()) completed = true else setError("end-file-$nativeError")
                    }
                    MPV_EVENT_PLAYBACK_RESTART -> if (firstFrameMs < 0L) {
                        firstFrameMs = SystemClock.elapsedRealtime() - loadStartedAtMs
                    }
                    MPV_EVENT_SHUTDOWN -> setError("mpv-shutdown")
                }
        }
    }

    private fun requestFocusAndPlay() {
        if (audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            if (completed || LibmpvNative.nativeGetFlag(handle, "eof-reached") == 1) command("seek", "0", "absolute+exact")
            completed = false
            setFlag("pause", false)
            resumeAfterFocusGain = false
        } else {
            resumeAfterFocusGain = true
        }
    }

    private fun pause(userInitiated: Boolean) {
        setFlag("pause", true)
        if (userInitiated) resumeAfterFocusGain = false
    }

    private fun onAudioFocusChanged(change: Int) {
        if (released) return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterFocusGain = false
                pause(userInitiated = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                resumeAfterFocusGain = snapshot().state == MediaPlaybackState.PLAYING
                pause(userInitiated = false)
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterFocusGain) requestFocusAndPlay()
        }
        onSnapshot(snapshot())
    }

    private fun applyQuality(preset: MediaQualityPreset) {
        LibmpvOptionPolicy.qualityOptions(preset).forEach { (name, value) -> setString(name, value) }
        if (commandError == null) qualityPreset = preset
    }

    private fun addExternalSubtitle(relativePath: String) {
        externalTrackIds[relativePath]?.let { setString("sid", it.toString()); return }
        if (externalSubtitles.size >= 32) {
            commandError = "external-subtitle-limit"
            return
        }
        val candidate = runCatching { File(appFilesRoot, relativePath).canonicalFile }.getOrNull()
        if (candidate == null || !candidate.isFile || !candidate.toPath().startsWith(File(appFilesRoot, "linux/home").canonicalFile.toPath()) ||
            candidate.extension.lowercase() !in SUBTITLE_EXTENSIONS
        ) {
            commandError = "external-subtitle-rejected"
            return
        }
        val descriptor = ParcelFileDescriptor.open(candidate, ParcelFileDescriptor.MODE_READ_ONLY)
        val result = LibmpvNative.nativeCommand(
            handle,
            arrayOf("sub-add", "fd://${descriptor.fd}", "select", candidate.name),
        )
        if (result < 0) {
            descriptor.close()
            commandError = "external-subtitle-${LibmpvNative.nativeErrorString(result)}"
        } else {
            subtitleDescriptors += descriptor
            externalSubtitles += relativePath
            getLong("sid").takeIf { it in 0..Int.MAX_VALUE }?.let { externalTrackIds[relativePath] = it.toInt() }
        }
    }

    private fun readTracks(): List<MediaTrack> {
        val count = getLong("track-list/count").coerceIn(0, MAX_TRACKS.toLong()).toInt()
        return buildList {
            repeat(count) { index ->
                val type = when (LibmpvNative.nativeGetString(handle, "track-list/$index/type")) {
                    "audio" -> MediaTrackType.AUDIO
                    "sub" -> MediaTrackType.SUBTITLE
                    else -> null
                } ?: return@repeat
                val id = getLong("track-list/$index/id").takeIf { it in 0..Int.MAX_VALUE }?.toInt()
                    ?: return@repeat
                add(
                    MediaTrack(
                        id = id,
                        type = type,
                        title = LibmpvNative.nativeGetString(handle, "track-list/$index/title").orEmpty().take(512),
                        language = LibmpvNative.nativeGetString(handle, "track-list/$index/lang").orEmpty().take(16),
                        selected = LibmpvNative.nativeGetFlag(handle, "track-list/$index/selected") == 1,
                    ),
                )
            }
        }
    }

    private fun command(vararg arguments: String) {
        val result = LibmpvNative.nativeCommand(handle, arrayOf(*arguments))
        if (result < 0) commandError = "command-${LibmpvNative.nativeErrorString(result)}"
    }

    private fun setFlag(name: String, value: Boolean) {
        val result = LibmpvNative.nativeSetFlag(handle, name, value)
        if (result < 0) commandError = "property-$name-${LibmpvNative.nativeErrorString(result)}"
    }

    private fun setDouble(name: String, value: Double) {
        val result = LibmpvNative.nativeSetDouble(handle, name, value)
        if (result < 0) commandError = "property-$name-${LibmpvNative.nativeErrorString(result)}"
    }

    private fun setString(name: String, value: String) {
        val result = LibmpvNative.nativeSetString(handle, name, value)
        if (result < 0) commandError = "property-$name-${LibmpvNative.nativeErrorString(result)}"
    }

    private fun getLong(name: String): Long = LibmpvNative.nativeGetLong(handle, name)
        .takeUnless { it == Long.MIN_VALUE } ?: 0L

    private fun getDouble(name: String): Double = LibmpvNative.nativeGetDouble(handle, name)

    private fun requireOption(name: String, value: String) {
        requireNative(LibmpvNative.nativeSetOption(handle, name, value), "option-$name")
    }

    private fun requireNative(result: Int, operation: String) {
        if (result < 0) throw LibmpvInitializationException("$operation-${LibmpvNative.nativeErrorString(result)}")
    }

    private fun setError(detail: String) {
        error = detail.take(160)
    }

    private fun updatePlayingClock(playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (playing && playingStartedAtMs < 0L) {
            playingStartedAtMs = now
        } else if (!playing && playingStartedAtMs >= 0L) {
            accumulatedPlayingMs += now - playingStartedAtMs
            playingStartedAtMs = -1L
        }
    }

    private fun currentPlayingMs(): Long = accumulatedPlayingMs +
        if (playingStartedAtMs >= 0L) SystemClock.elapsedRealtime() - playingStartedAtMs else 0L

    private fun checkThread() {
        check(Looper.myLooper() == ownerLooper) { "libmpv accessed from a different thread" }
    }

    companion object {
        private const val MPV_EVENT_SHUTDOWN = 1
        private const val MPV_EVENT_END_FILE = 7
        private const val MPV_EVENT_FILE_LOADED = 8
        private const val MPV_EVENT_PLAYBACK_RESTART = 21
        private const val MAX_TRACKS = 64
        private val SUBTITLE_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt")

        private fun ensureFontConfig(context: Context): File {
            val config = File(context.filesDir, "media-fonts.conf")
            val cache = File(context.cacheDir, "fontconfig").apply { mkdirs() }
            val contents = """<?xml version="1.0"?>
                <fontconfig>
                  <dir>/system/fonts</dir>
                  <dir>/product/fonts</dir>
                  <dir>/system_ext/fonts</dir>
                  <cachedir>${cache.path}</cachedir>
                </fontconfig>
            """.trimIndent()
            if (!config.isFile || config.readText() != contents) config.writeText(contents)
            return config
        }

        private fun Long.validDimension(): Int = takeIf { it in 1..Int.MAX_VALUE }?.toInt() ?: 0
    }
}

internal class LibmpvInitializationException(val reason: String) : IllegalStateException(reason)

internal fun decodePathFor(hwdec: String?): MediaDecodePath = when (hwdec) {
    "no" -> MediaDecodePath.FFMPEG_SOFTWARE
    "mediacodec", "mediacodec-copy" -> MediaDecodePath.MEDIACODEC
    else -> MediaDecodePath.UNKNOWN
}

internal fun knownDropCount(decoder: Long, output: Long): Int =
    if (decoder < 0 || output < 0) -1 else (decoder.coerceAtMost(Int.MAX_VALUE.toLong()) +
        output.coerceAtMost(Int.MAX_VALUE.toLong())).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
