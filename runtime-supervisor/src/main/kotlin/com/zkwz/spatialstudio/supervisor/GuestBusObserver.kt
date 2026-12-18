package com.zkwz.spatialstudio.supervisor

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.util.UUID

internal enum class BusObserver(val magic: Int, val event: String) {
    MEDIA(0x534D5031, "guest_media_connection"), TRAY(0x53535431, "guest_tray_connection"),
}

/** Follow the supervised bus identity. An observer must never start or prolong a Linux session. */
internal suspend fun RuntimeSupervisor.observeSessionBus(
    observer: BusObserver,
    exchange: suspend (LocalSocket, DataInputStream, String) -> Unit,
) {
    val command = sessionBusCommand()
    combine(state, guests) { state, guests ->
        if (state == SessionState.RUNNING) guests.singleOrNull { it.argv == command } else null
    }.distinctUntilChanged().collectLatest { daemon ->
        if (daemon == null) return@collectLatest
        try {
            val endpoint = "spatial-bus-${UUID.randomUUID()}"
            val binary = stageBusObserver()
            var launch: GuestServiceLaunch? = null
            try {
                LocalServerSocket(endpoint).use { server ->
                    val argv = buildList {
                        add("/mnt/android${binary.path}"); add(endpoint); add(Process.myUid().toString())
                        if (observer == BusObserver.TRAY) add("--tray")
                    }
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        if (daemon in guests.value) launch = launchService(argv,
                            mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS), GuestIdentity.USER_UID, GuestIdentity.USER_GID)
                    }
                    if (launch == null) return@collectLatest
                    val poll = StructPollfd().apply { fd = server.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                    if (Os.poll(arrayOf(poll), 8000) != 1 || poll.revents.toInt() and OsConstants.POLLIN == 0)
                        throw IOException("Bus observer unavailable")
                    currentCoroutineContext().ensureActive()
                    server.accept().use { socket ->
                        if (socket.peerCredentials.uid != Process.myUid()) throw IOException("Bus observer peer rejected")
                        binary.delete() // No reusable executable in the cache after the ELF is mapped.
                        val input = DataInputStream(socket.inputStream.buffered())
                        socket.soTimeout = 8000
                        if (input.readInt() != observer.magic) throw IOException("Bus observer version mismatch")
                        socket.soTimeout = 0
                        exchange(socket, input, endpoint)
                    }
                }
            } finally {
                binary.delete()
                withContext(NonCancellable) { launch?.takeUnless { it.ended }?.let { stopLaunch(it.launchId) } }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, observer.event, result = "disconnected",
                fields = mapOf("failureType" to failure.javaClass.simpleName))
        }
    }
}
