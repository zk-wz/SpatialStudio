package com.zkwz.spatialstudio.runtime.api

import kotlinx.coroutines.flow.StateFlow

/** Observing state leases one shared subscription to the current Guest session. */
interface GuestMedia {
    val state: StateFlow<GuestMediaState>
    fun selectPlayer(id: String)
    fun previous()
    fun next()
    fun playPause()
    fun setPosition(trackId: String, positionUs: Long)
    fun setMode(mode: GuestPlaybackMode)
}

data class GuestMediaState(val players: List<GuestMediaSource> = emptyList(), val selected: GuestMediaPlayer? = null)
data class GuestMediaSource(val id: String, val name: String)
enum class GuestPlaybackMode { LIST, TRACK, PLAYLIST, SHUFFLE }

/** Immutable, already decoded thumbnail. [argb] is packed 0xAARRGGBB in row-major order. */
class GuestMediaArtwork(val width: Int, val height: Int, val argb: IntArray)

data class GuestMediaPlayer(
    val source: GuestMediaSource, val trackId: String?, val title: String, val artist: String, val album: String,
    val artwork: GuestMediaArtwork?, val durationUs: Long?, val positionUs: Long?, val sampledAtElapsedMs: Long,
    val rate: Double, val playing: Boolean, val canPrevious: Boolean, val canNext: Boolean, val canPlayPause: Boolean,
    val canSeek: Boolean, val mode: GuestPlaybackMode, val supportedModes: Set<GuestPlaybackMode>,
) {
    fun positionAt(elapsedMs: Long): Long? = positionUs?.let { sampled ->
        val advance = if (playing) (elapsedMs - sampledAtElapsedMs).coerceAtLeast(0) * 1000.0 * rate else 0.0
        (sampled + advance).toLong().coerceIn(0L, durationUs ?: Long.MAX_VALUE)
    }
}
