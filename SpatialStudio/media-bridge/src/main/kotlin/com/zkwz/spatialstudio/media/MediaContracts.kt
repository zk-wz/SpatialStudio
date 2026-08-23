package com.zkwz.spatialstudio.media

object MediaBridgeProtocol {
    const val VERSION = 1
}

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
    data object Close : MediaCommand
}

data class MediaPlaybackSnapshot(
    val state: MediaPlaybackState,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val volume: Float = 1f,
    val error: String? = null,
)

data class MediaPlaybackMetrics(
    val framesPlayed: Int = -1,
    val framesDropped: Int = -1,
    val playingMs: Long = -1,
    val errors: Int = -1,
    val videoMime: String = "",
    val videoCodec: String = "",
    val audioMime: String = "",
    val audioCodec: String = "",
)

fun interface MediaControlEndpoint {
    fun execute(command: MediaCommand): MediaPlaybackSnapshot
}
