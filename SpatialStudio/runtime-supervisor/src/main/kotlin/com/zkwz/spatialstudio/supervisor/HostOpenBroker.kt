package com.zkwz.spatialstudio.supervisor

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.concurrent.atomic.AtomicBoolean

/** Same-UID Unix socket; fixed application capabilities, never arbitrary shell commands/Intents. */
class HostOpenBroker(
    private val path: File,
    private val open: (HostOpenProtocol.Request) -> String?,
    private val report: (String, Map<String, String>) -> Unit,
) : AutoCloseable {
    private val stopped = AtomicBoolean()
    private val socket = LocalSocket()
    private val server: LocalServerSocket

    init {
        path.parentFile?.mkdirs()
        if (Files.exists(path.toPath(), NOFOLLOW_LINKS)) {
            val previous = Os.lstat(path.path)
            check(OsConstants.S_ISSOCK(previous.st_mode) && previous.st_uid == Process.myUid()) { "host open socket occupied" }
            check(path.delete())
        }
        socket.bind(LocalSocketAddress(path.path, LocalSocketAddress.Namespace.FILESYSTEM))
        Os.chmod(path.path, 0x180)
        server = LocalServerSocket(socket.fileDescriptor)
        Thread({ serve() }, "host-open-broker").apply { isDaemon = true; start() }
    }

    private fun serve() {
        while (!stopped.get()) {
            val client = try { server.accept() } catch (_: Exception) { break }
            client.use {
                var request: HostOpenProtocol.Request? = null
                try {
                    require(client.peerCredentials.uid == Process.myUid())
                    val deadline = SystemClock.elapsedRealtime() + 5000
                    client.soTimeout = 5000
                    request = HostOpenProtocol.read(client.inputStream) {
                        val descriptors = client.ancillaryFileDescriptors.orEmpty()
                        for (fd in descriptors) runCatching { Os.close(fd) }
                        require(descriptors.isEmpty()) { "unexpected descriptors" }
                        val remaining = deadline - SystemClock.elapsedRealtime()
                        require(remaining > 0) { "host open timeout" }
                        client.soTimeout = remaining.toInt()
                    }
                    val windowId = open(request)
                    HostOpenProtocol.reply(client.outputStream, request.requestId, windowId)
                    report("host_application_open", mapOf("requestId" to request.requestId, "application" to request.application,
                        "result" to if (windowId != null) "accepted" else "rejected", "windowId" to windowId.orEmpty()))
                } catch (failure: Exception) {
                    runCatching { HostOpenProtocol.reply(client.outputStream, request?.requestId.orEmpty(), null) }
                    report("host_application_open", mapOf("result" to "rejected", "reason" to failure.javaClass.simpleName))
                }
            }
        }
    }

    override fun close() {
        if (!stopped.compareAndSet(false, true)) return
        runCatching { server.close() }; runCatching { socket.close() }; runCatching { path.delete() }
    }
}
