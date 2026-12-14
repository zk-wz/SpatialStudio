package com.zkwz.spatialstudio.media

object MediaBridgeProtocol {
    const val VERSION = 3
}

enum class MediaBackend {
    LIBMPV_ANDROID,
    FRAMEWORK_MEDIAPLAYER,
}

enum class MediaDecodePath {
    UNKNOWN,
    // API selection alone does not prove the vendor codec is hardware accelerated.
    MEDIACODEC,
    FFMPEG_SOFTWARE,
}

enum class MediaOutputPath {
    ANDROID_OPENGL_SURFACE,
    FRAMEWORK_SURFACE,
}

enum class MediaQualityPreset {
    PERFORMANCE,
    BALANCED,
    QUALITY,
}

enum class MediaDecoderMode { AUTO, HARDWARE, SOFTWARE }

enum class MediaTrackType {
    AUDIO,
    SUBTITLE,
}

data class MediaCapabilities(
    val speed: Boolean = false,
    val quality: Boolean = false,
    val audioTracks: Boolean = false,
    val subtitles: Boolean = false,
    val decoderSelection: Boolean = false,
    val audioDelay: Boolean = false,
)

data class MediaTrack(
    val id: Int,
    val type: MediaTrackType,
    val title: String = "",
    val language: String = "",
    val selected: Boolean = false,
)

enum class MediaPlaybackState {
    IDLE,
    PREPARING,
    PLAYING,
    PAUSED,
    COMPLETED,
    ERROR,
    RELEASED,
}

sealed interface MediaCommand {
    data object Play : MediaCommand
    data object Pause : MediaCommand
    data class SeekTo(val positionMs: Long) : MediaCommand
    data class SetVolume(val volume: Float) : MediaCommand
    data class SetSpeed(val speed: Float) : MediaCommand
    data class SetQualityPreset(val preset: MediaQualityPreset) : MediaCommand
    data class SetDecoderMode(val mode: MediaDecoderMode) : MediaCommand
    data class SetAudioDelay(val offsetMs: Long) : MediaCommand
    data class SetSubtitlesEnabled(val enabled: Boolean) : MediaCommand
    data class SelectAudioTrack(val trackId: Int) : MediaCommand
    data class SelectSubtitleTrack(val trackId: Int?) : MediaCommand
    data class AddExternalSubtitle(val appFilesRelativePath: String) : MediaCommand
    data object Close : MediaCommand
}

data class MediaPlaybackSnapshot(
    val state: MediaPlaybackState,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val qualityPreset: MediaQualityPreset = MediaQualityPreset.BALANCED,
    val decoderMode: MediaDecoderMode = MediaDecoderMode.AUTO,
    val audioDelayMs: Long = 0,
    val subtitlesEnabled: Boolean = true,
    val tracks: List<MediaTrack> = emptyList(),
    val externalSubtitles: List<String> = emptyList(),
    val capabilities: MediaCapabilities = MediaCapabilities(),
    val backend: MediaBackend? = null,
    val fallbackReason: String = "",
    val commandError: String? = null,
    val error: String? = null,
)

enum class MediaBenchmarkDecode { HARDWARE, SOFTWARE }

data class MediaPlaybackMetrics(
    val decoderDrops: Long = -1,
    val outputDrops: Long = -1,
    val currentVo: String = "",
    val framesPlayed: Int = -1,
    val framesDropped: Int = -1,
    val playingMs: Long = -1,
    val errors: Int = -1,
    val videoMime: String = "",
    val videoCodec: String = "",
    val audioMime: String = "",
    val audioCodec: String = "",
    val backend: MediaBackend = MediaBackend.FRAMEWORK_MEDIAPLAYER,
    val decodePath: MediaDecodePath = MediaDecodePath.UNKNOWN,
    val outputPath: MediaOutputPath = MediaOutputPath.FRAMEWORK_SURFACE,
    val hwdecApi: String = "",
    // Event observation latency; not Surface presentation or optical first frame.
    val playbackRestartObservedMs: Long = -1,
    val avSyncDeltaMs: Double = Double.NaN,
    val fallbackReason: String = "",
)

interface HostMediaController : MediaControlEndpoint {
    val backend: MediaBackend
    val fallbackReason: String

    /** Completion runs on the caller Looper after the old producer has stopped. */
    fun attachSurface(surface: android.view.Surface?, onDetached: () -> Unit = {})
    fun snapshot(): MediaPlaybackSnapshot
    fun metrics(): MediaPlaybackMetrics
    fun release(onReleased: () -> Unit = {}): MediaPlaybackMetrics
}

fun interface MediaControlEndpoint {
    fun execute(command: MediaCommand): MediaPlaybackSnapshot
}
