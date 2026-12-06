package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.GuestMediaPlayer
import com.zkwz.spatialstudio.runtime.api.GuestMediaSource
import com.zkwz.spatialstudio.runtime.api.GuestPlaybackMode
import org.junit.Assert.*
import org.junit.Test

class MprisSessionTest {
    private val sent = mutableListOf<MprisCommand>()
    private val session = MprisSession("a", null) { sent += it }
    private val first = GuestMediaPlayer(GuestMediaSource("org.mpris.MediaPlayer2.a", "A"), "/track/1", "First", "", "", null,
        2_000_000, 500_000, 100, 1.5, true, false, true, true, true, GuestPlaybackMode.LIST, setOf(GuestPlaybackMode.LIST, GuestPlaybackMode.SHUFFLE))

    @Test fun `same path on a replacement player cannot receive an outstanding slider gesture`() {
        session.update(MprisEvent.Update(12, first, 0)); val stale = session.snapshot().selected!!.trackId
        session.remove(12); assertNull(session.snapshot().selected)
        session.update(MprisEvent.Update(14, first, 0)); val current = session.snapshot().selected!!.trackId
        session.command(MprisAction.Seek, 12345, stale); assertTrue(sent.isEmpty())
        session.command(MprisAction.Seek, 12345, current)
        assertEquals(listOf(MprisCommand(MprisAction.Seek, 14, 12345, "/track/1")), sent)
        val restarted = MprisSession("b", null) { sent += it }
        restarted.update(MprisEvent.Update(14, first, 0)); restarted.snapshot(); restarted.command(MprisAction.Seek, 10, current)
        assertEquals(1, sent.size)
    }

    @Test fun `unsupported commands and commands without a player are not dispatched`() {
        session.command(MprisAction.PlayPause)
        session.update(MprisEvent.Update(5, first, 0)); session.snapshot()
        session.command(MprisAction.Previous); session.command(MprisAction.Mode, GuestPlaybackMode.TRACK.ordinal.toLong())
        session.command(MprisAction.Next); session.command(MprisAction.Mode, GuestPlaybackMode.SHUFFLE.ordinal.toLong())
        assertEquals(listOf(MprisAction.Next, MprisAction.Mode), sent.map { it.action })
        assertEquals(GuestPlaybackMode.LIST, session.snapshot().selected!!.mode) // No optimistic mode state.
    }

    @Test fun `explicit idle source beats playing source and art cannot cross tracks or players`() {
        val other = first.copy(source = GuestMediaSource("org.mpris.MediaPlayer2.b", "B"), playing = false)
        session.update(MprisEvent.Update(7, first, 2)); session.update(MprisEvent.Update(9, other, 3))
        assertEquals(first.source, session.snapshot().selected!!.source)
        session.preferred = other.source.id
        assertEquals(other.source, session.snapshot().selected!!.source)
        val image = GuestMediaArtwork(1, 1, intArrayOf(-1)); session.artwork(7, 2, image)
        assertNull(session.snapshot().selected!!.artwork)
        session.artwork(9, 3, image); assertSame(image, session.snapshot().selected!!.artwork)
        session.update(MprisEvent.Update(9, other.copy(trackId = "/track/2"), 4)); assertNull(session.snapshot().selected!!.artwork)
        session.artwork(9, 3, image); assertNull(session.snapshot().selected!!.artwork)
        assertEquals(listOf(7 to 2L, 9 to 3L, 9 to 4L), sent.map { it.token to it.number })
    }

    @Test fun `position projects at reported rate and freezes when paused or duration reached`() {
        assertEquals(650_000L, first.positionAt(200)); assertEquals(2_000_000L, first.positionAt(5000))
        assertEquals(500_000L, first.copy(playing = false).positionAt(5000))
        assertEquals(0L, first.copy(rate = -1.0).positionAt(1000)); assertNull(first.copy(positionUs = null).positionAt(1000))
    }
}
