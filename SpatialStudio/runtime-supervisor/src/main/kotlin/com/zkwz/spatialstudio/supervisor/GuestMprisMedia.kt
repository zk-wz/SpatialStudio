package com.zkwz.spatialstudio.supervisor

import android.graphics.Bitmap
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.GuestMedia
import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.GuestMediaState
import com.zkwz.spatialstudio.runtime.api.GuestPlaybackMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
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
                val command = sessionBusCommand()
                combine(supervisor.state, supervisor.guests) { state, guests ->
                    if (state == SessionState.RUNNING) guests.singleOrNull { it.argv == command } else null
                }.distinctUntilChanged().collectLatest { daemon ->
                    if (daemon != null) try {
                        observe(daemon)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) {
                        StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, "guest_media_connection", result = "disconnected",
                            fields = mapOf("failureType" to failure.javaClass.simpleName))
                    }
                }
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

    private suspend fun observe(daemon: GuestProcess) {
        val endpoint = "spatial-mpris-${UUID.randomUUID()}"
        val binary = supervisor.stageMprisObserver()
        var launch: GuestServiceLaunch? = null
        try {
            LocalServerSocket(endpoint).use { server ->
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    if (supervisor.guests.value.contains(daemon)) launch = supervisor.launchService(
                        listOf("/mnt/android${binary.path}", endpoint, Process.myUid().toString()), mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS),
                        GuestIdentity.USER_UID, GuestIdentity.USER_GID)
                }
                if (launch == null) return
                val poll = StructPollfd().apply { fd = server.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                if (Os.poll(arrayOf(poll), 8000) != 1 || poll.revents.toInt() and OsConstants.POLLIN == 0) throw IOException("MPRIS worker unavailable")
                currentCoroutineContext().ensureActive()
                server.accept().use { socket ->
                    if (socket.peerCredentials.uid != Process.myUid()) throw IOException("MPRIS worker peer rejected")
                    binary.delete() // Connected ELF is mapped; keep no reusable executable in the cache.
                    exchange(socket, endpoint)
                }
            }
        } finally {
            binary.delete()
            withContext(NonCancellable) { launch?.takeUnless { it.ended }?.let { supervisor.stopLaunch(it.launchId) } }
        }
    }

    private suspend fun exchange(socket: LocalSocket, epoch: String) = coroutineScope {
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
            val input = DataInputStream(socket.inputStream.buffered())
            if (input.readInt() != 0x534D5031) throw IOException("MPRIS worker version mismatch")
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
