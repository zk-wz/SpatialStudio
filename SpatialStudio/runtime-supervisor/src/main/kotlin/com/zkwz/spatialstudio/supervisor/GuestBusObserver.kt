package com.zkwz.spatialstudio.supervisor

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID

internal enum class BusObserver(val magic: Int, val event: String) {
    MEDIA(0x534D5031, "guest_media_connection"), TRAY(0x53535431, "guest_tray_connection"),
}

private const val CONTROL = 0x53424331 // SBC1
private const val PING = 0x53425031 // SBP1

/** Only the small attach request is shared. Each client has its own credentials, epoch and I/O. */
private class BusWorker(val daemon: GuestProcess, val launch: GuestServiceLaunch, val control: LocalSocket) {
    var clients = 0

    suspend fun <T> exchange(magic: Int, block: suspend (LocalSocket, DataInputStream, String) -> T): T {
        val endpoint = "spatial-bus-${UUID.randomUUID()}"
        val name = endpoint.toByteArray(Charsets.US_ASCII)
        val request = ByteBuffer.allocate(5 + name.size).putInt(magic).put(name.size.toByte()).put(name).array()
        return LocalServerSocket(endpoint).use { server ->
            synchronized(control) { control.outputStream.write(request) }
            server.acceptPeer(magic, if (magic == PING) 500 else 8000).use { peer ->
                peer.soTimeout = if (magic == PING) 3000 else 0
                val input = if (magic == PING) peer.inputStream else peer.inputStream.buffered()
                block(peer, DataInputStream(input), endpoint)
            }
        }
    }
}

private suspend fun LocalServerSocket.acceptPeer(magic: Int, timeout: Int): LocalSocket {
    val poll = StructPollfd().apply { fd = fileDescriptor; events = OsConstants.POLLIN.toShort() }
    if (Os.poll(arrayOf(poll), timeout) != 1 || poll.revents.toInt() and OsConstants.POLLIN == 0)
        throw IOException("Bus observer unavailable")
    currentCoroutineContext().ensureActive()
    val peer = accept()
    try {
        if (peer.peerCredentials.uid != Process.myUid()) throw IOException("Bus observer peer rejected")
        peer.soTimeout = timeout
        if (DataInputStream(peer.inputStream).readInt() != magic) throw IOException("Bus observer version mismatch")
        return peer
    } catch (failure: Exception) {
        peer.close()
        throw failure
    }
}

/** One helper per supervised daemon. A probe never starts it or waits for its launch. */
internal class GuestBusObservers(private val supervisor: RuntimeSupervisor) {
    private val gate = Mutex()
    private var active: BusWorker? = null

    private suspend fun start(daemon: GuestProcess): BusWorker? {
        val endpoint = "spatial-bus-${UUID.randomUUID()}"
        val binary = supervisor.stageBusObserver()
        try {
            return LocalServerSocket(endpoint).use { server ->
                if (daemon !in supervisor.guests.value) return null
                val launch = supervisor.launchService(
                    listOf("/mnt/android${binary.path}", endpoint, Process.myUid().toString()),
                    mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS), GuestIdentity.USER_UID, GuestIdentity.USER_GID,
                ) ?: return null
                try {
                    val control = server.acceptPeer(CONTROL, 8000)
                    BusWorker(daemon, launch, control)
                } catch (failure: Exception) {
                    if (!launch.ended) supervisor.stopLaunch(launch.launchId)
                    throw failure
                }
            }
        } finally {
            binary.delete() // Unlink the mapped ELF, never overwrite a live binary.
        }
    }

    private suspend fun release(worker: BusWorker) = withContext(NonCancellable) {
        gate.withLock {
            if (--worker.clients != 0) return@withLock
            if (active === worker) active = null
            try { worker.control.close() } finally {
                if (!worker.launch.ended) supervisor.stopLaunch(worker.launch.launchId)
            }
        }
    }

    /** null means no transport. A negative Ping result is authoritative. */
    suspend fun ping(): Boolean? = withContext(Dispatchers.IO) {
        if (!gate.tryLock()) return@withContext null
        val worker = try {
            active?.takeIf { !it.launch.ended && it.daemon in supervisor.guests.value }?.also { it.clients++ }
        } finally { gate.unlock() } ?: return@withContext null
        try {
            worker.exchange(PING) { _, input, _ -> input.readUnsignedByte() == 1 }
        } catch (_: IOException) { null }
        catch (_: ErrnoException) { null }
        finally { release(worker) }
    }

    suspend fun observe(observer: BusObserver, exchange: suspend (LocalSocket, DataInputStream, String) -> Unit) {
        val command = sessionBusCommand()
        combine(supervisor.state, supervisor.guests) { state, guests ->
            if (state == SessionState.RUNNING) guests.singleOrNull { it.argv == command } else null
        }.distinctUntilChanged().collectLatest { daemon ->
            if (daemon == null) return@collectLatest
            try {
                val worker = gate.withLock {
                    currentCoroutineContext().ensureActive()
                    if (daemon !in supervisor.guests.value) return@collectLatest
                    val shared = active?.takeIf { it.daemon == daemon && !it.launch.ended }
                        ?: withContext(NonCancellable) { start(daemon) } ?: return@collectLatest
                    active = shared
                    shared.clients++
                    shared
                }
                try {
                    currentCoroutineContext().ensureActive()
                    worker.exchange(observer.magic, exchange)
                } finally { release(worker) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, observer.event, result = "disconnected",
                    fields = mapOf("failureType" to failure.javaClass.simpleName))
            }
        }
    }
}
