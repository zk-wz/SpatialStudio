package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.GuestMediaPlayer
import com.zkwz.spatialstudio.runtime.api.GuestMediaSource
import com.zkwz.spatialstudio.runtime.api.GuestMediaState
import com.zkwz.spatialstudio.runtime.api.GuestPlaybackMode
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

internal enum class MprisAction(val wire: Int) { Previous(1), Next(2), PlayPause(3), Seek(4), Mode(5), ReadArt(6) }
internal data class MprisCommand(val action: MprisAction, val token: Int, val number: Long = 0, val track: String = "") {
    fun write(out: DataOutputStream) {
        out.writeByte(action.wire); out.writeInt(token); out.writeLong(number)
        val bytes = track.toByteArray(); out.writeInt(bytes.size); out.write(bytes); out.flush()
    }
}
internal sealed interface MprisEvent {
    data class Update(val token: Int, val player: GuestMediaPlayer, val artRevision: Int) : MprisEvent
    data class Remove(val token: Int) : MprisEvent
    data class Art(val token: Int, val revision: Int, val bytes: ByteArray) : MprisEvent
    data class Seeked(val token: Int, val positionUs: Long, val sampledAt: Long) : MprisEvent
}
internal class MprisReader(private val input: DataInputStream) {
    private var textBytes = ByteArray(0)

    private fun readSize(limit: Int): Int {
        val size = input.readInt()
        if (size !in 0..limit) throw IOException("Invalid MPRIS field size")
        return size
    }

    private fun readText(): String {
        val limit = 64 * 1024
        val size = readSize(limit)
        if (size == 0) return ""
        if (size > textBytes.size) {
            textBytes = ByteArray(maxOf(size, 256, textBytes.size * 2).coerceAtMost(limit))
        }
        input.readFully(textBytes, 0, size)
        return String(textBytes, 0, size, Charsets.UTF_8)
    }

    fun readEvent(): MprisEvent = with(input) {
        val kind = readUnsignedByte(); val token = readInt()
        when (kind) {
            1 -> {
                val source = GuestMediaSource(readText(), readText()); val track = readText().ifEmpty { null }
                val title = readText(); val artist = readText(); val album = readText()
                val duration = readLong().takeIf { it >= 0 }; val position = readLong().takeIf { it >= 0 }
                val time = readLong(); val rate = readDouble(); val caps = readInt()
                val mode = GuestPlaybackMode.entries.getOrNull(readInt()) ?: throw IOException("Invalid MPRIS mode")
                val mask = readInt(); val modes = GuestPlaybackMode.entries.filterTo(mutableSetOf()) { mask and (1 shl it.ordinal) != 0 }
                MprisEvent.Update(token, GuestMediaPlayer(source, track, title, artist, album, null, duration, position, time,
                    rate, caps and 16 != 0, caps and 1 != 0, caps and 2 != 0, caps and 4 != 0, caps and 8 != 0, mode, modes), readInt())
            }
            2 -> MprisEvent.Remove(token)
            // The image worker can outlive the current read; artwork owns its bytes.
            3 -> MprisEvent.Art(token, readInt(), ByteArray(readSize(16 * 1024 * 1024)).also { readFully(it) })
            4 -> MprisEvent.Seeked(token, readLong(), readLong())
            else -> throw IOException("Invalid MPRIS frame")
        }
    }
}

/** All mutations belong to one live helper. Commands are never buffered across its lifetime. */
internal class MprisSession(private val epoch: String, var preferred: String?, private val send: (MprisCommand) -> Unit) {
    private val players = mutableMapOf<Int, MprisEvent.Update>()
    private var selected: MprisEvent.Update? = null
    private var coverKey: Pair<Int, Int>? = null
    private var cover: GuestMediaArtwork? = null
    fun update(event: MprisEvent.Update) { players[event.token] = event }
    fun remove(token: Int) { players.remove(token) }
    fun seeked(event: MprisEvent.Seeked) {
        val previous = players[event.token] ?: return
        players[event.token] = previous.copy(player = previous.player.copy(positionUs = event.positionUs, sampledAtElapsedMs = event.sampledAt))
    }
    fun acceptArt(token: Int, revision: Int) = coverKey == (token to revision)
    fun artwork(token: Int, revision: Int, image: GuestMediaArtwork?) { if (acceptArt(token, revision)) cover = image }
    fun snapshot(): GuestMediaState {
        val slate = players.values.sortedBy { it.player.source.id }
        val pick = slate.firstOrNull { it.player.source.id == preferred } ?: slate.firstOrNull { it.player.playing } ?: slate.firstOrNull()
        selected = pick
        val art = pick?.takeIf { it.artRevision != 0 }?.let { it.token to it.artRevision }
        if (art != coverKey) {
            coverKey = art; cover = null
            send(MprisCommand(MprisAction.ReadArt, art?.first ?: 0, art?.second?.toLong() ?: 0))
        }
        return GuestMediaState(slate.map { it.player.source }, pick?.let {
            // The view's seek key pins this owner and session even if a restarted player reuses a track path.
            it.player.copy(trackId = it.player.trackId?.let { path -> "$epoch:${it.token}:$path" }, artwork = cover)
        })
    }
    fun command(action: MprisAction, number: Long = 0, track: String? = null) {
        val e = selected ?: return; val p = e.player
        val enabled = when (action) {
            MprisAction.Previous -> p.canPrevious
            MprisAction.Next -> p.canNext
            MprisAction.PlayPause -> p.canPlayPause
            MprisAction.Seek -> p.canSeek && p.trackId != null && track == "$epoch:${e.token}:${p.trackId}" && number in 0L..(p.durationUs ?: Long.MAX_VALUE)
            MprisAction.Mode -> GuestPlaybackMode.entries.getOrNull(number.toInt()) in p.supportedModes
            MprisAction.ReadArt -> false
        }
        if (enabled) send(MprisCommand(action, e.token, number, if (action == MprisAction.Seek) p.trackId!! else ""))
    }
}
