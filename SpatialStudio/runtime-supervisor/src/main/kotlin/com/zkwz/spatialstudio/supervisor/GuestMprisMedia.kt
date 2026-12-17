package com.zkwz.spatialstudio.supervisor

import android.graphics.Bitmap
import android.net.LocalSocket
import com.zkwz.spatialstudio.runtime.api.GuestMedia
import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.GuestMediaState
import com.zkwz.spatialstudio.runtime.api.GuestPlaybackMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.roundToInt

class GuestMprisMedia(
    private val supervisor: RuntimeSupervisor,
    scope: CoroutineScope,
    /** Same isolated decoder used for clipboard images. Returns an owned bitmap, never resolves a URL. */
    private val decodeArtwork: (ByteArray) -> Bitmap?,
) : GuestMedia {
    private val visible = MutableStateFlow(GuestMediaState())
    override val state = visible.asStateFlow()
    private val lock = Any()
    private var active: MprisSession? = null
    private var preferred: String? = null

    init {
        scope.launch(Dispatchers.IO) {
            visible.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { observed ->
                if (!observed) return@collectLatest
                supervisor.observeSessionBus(BusObserver.MEDIA, ::exchange)
            }
        }
    }

    override fun selectPlayer(id: String) = synchronized(lock) {
        active?.takeIf { visible.value.players.any { p -> p.id == id } }?.let {
            preferred = id; it.preferred = id; visible.value = it.snapshot()
        }
        Unit
    }
    private fun command(action: MprisAction, number: Long = 0L, track: String? = null) {
        synchronized(lock) { active?.command(action, number, track) }
    }
    override fun previous() = command(MprisAction.Previous)
    override fun next() = command(MprisAction.Next)
    override fun playPause() = command(MprisAction.PlayPause)
    override fun setMode(mode: GuestPlaybackMode) = command(MprisAction.Mode, mode.ordinal.toLong())
    override fun setPosition(trackId: String, positionUs: Long) = command(MprisAction.Seek, positionUs, trackId)

    private suspend fun exchange(socket: LocalSocket, input: DataInputStream, epoch: String) = coroutineScope {
        val outgoing = Channel<MprisCommand>(Channel.UNLIMITED)
        val covers = Channel<MprisEvent.Art>(Channel.CONFLATED)
        val book = synchronized(lock) { MprisSession(epoch, preferred) { outgoing.trySend(it) }.also { active = it } }
        val writer = launch {
            val output = DataOutputStream(socket.outputStream.buffered())
            for (command in outgoing) command.write(output)
        }
        val images = launch {
            for (event in covers) {
                if (!synchronized(lock) { book.acceptArt(event.token, event.revision) }) continue
                val thumbnail = thumbnail(event.bytes)
                synchronized(lock) {
                    if (active === book && book.acceptArt(event.token, event.revision)) {
                        book.artwork(event.token, event.revision, thumbnail); visible.value = book.snapshot()
                    }
                }
            }
        }
        val reader = launch {
            val events = MprisReader(input)
            while (true) {
                val event = events.readEvent()
                synchronized(lock) {
                    if (active === book) when (event) {
                        is MprisEvent.Update -> { book.update(event); visible.value = book.snapshot() }
                        is MprisEvent.Remove -> { book.remove(event.token); visible.value = book.snapshot() }
                        is MprisEvent.Seeked -> { book.seeked(event); visible.value = book.snapshot() }
                        is MprisEvent.Art -> if (book.acceptArt(event.token, event.revision) && event.bytes.isNotEmpty()) covers.trySend(event)
                    }
                    Unit
                }
            }
        }
        try { reader.join() } finally {
            synchronized(lock) { if (active === book) { active = null; visible.value = GuestMediaState() } }
            outgoing.cancel(); covers.cancel(); writer.cancel(); images.cancel(); reader.cancel()
            // LocalSocket reads do not observe coroutine cancellation. Wake both I/O workers before joining them.
            runCatching { socket.shutdownInput() }; runCatching { socket.shutdownOutput() }
        }
    }

    private fun thumbnail(bytes: ByteArray): GuestMediaArtwork? {
        val original = try { decodeArtwork(bytes) } catch (_: Exception) { null } ?: return null
        return try {
            val factor = minOf(1.0, 192.0 / maxOf(original.width, original.height))
            val w = (original.width * factor).roundToInt().coerceAtLeast(1); val h = (original.height * factor).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(original, w, h, true)
            try { GuestMediaArtwork(w, h, IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }) }
            finally { if (small !== original) small.recycle() }
        } finally { original.recycle() }
    }
}
