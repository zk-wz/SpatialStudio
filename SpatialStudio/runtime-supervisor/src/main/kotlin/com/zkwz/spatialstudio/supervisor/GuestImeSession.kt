package com.zkwz.spatialstudio.supervisor

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import com.zkwz.spatialstudio.runtime.api.LaunchId
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** One supervised Fcitx sidecar in the existing SRT. The private prefix never changes guest libraries. */
class GuestImeSession(
    private val runtime: File,
    private val assets: (String) -> InputStream,
    private val supervisor: RuntimeSupervisor,
    private val helperAsset: () -> InputStream,
) {
    private val mutex = Mutex()
    private var socket: LocalSocket? = null
    private var reader: BufferedInputStream? = null
    private var launchId: LaunchId? = null
    private val command get() = listOf(HELPER, Process.myUid().toString())

    private fun stageHelper() {
        // Both services may be live: never truncate the inode mapped by the other process.
        stageGuestExecutable(File(runtime, HELPER_NAME), helperAsset().use { it.readBytes() })
    }

    suspend fun exchange(request: JSONObject): JSONObject = mutex.withLock {
        val stopping = request.optString("op") == "stop"
        if (stopping) {
            stopLocked()
            return@withLock JSONObject().put("v", 1).put("stopped", true)
        }
        val client = socket ?: (if (request.optString("op") == "reset") open() else connect())?.also { socket = it; reader = bufferedReader(it) }
            ?: return@withLock JSONObject().put("v", 1).put("stopped", true)
        try {
            val bytes = (request.toString() + "\n").toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_FRAME)
            client.outputStream.write(bytes)
            client.outputStream.flush()
            val body = ByteArrayOutputStream()
            while (body.size() < MAX_FRAME) {
                val byte = checkNotNull(reader).read()
                check(byte >= 0) { "input method disconnected" }
                if (byte == 10) return@withLock JSONObject(body.toString("UTF-8")).also { require(it.getInt("v") == 1) }
                body.write(byte)
            }
            error("input method frame limit")
        } catch (failure: Exception) {
            runCatching { client.close() }
            socket = null
            reader = null
            throw failure
        }
    }

    private var qt: LocalSocket? = null
    @Volatile private var replies: Channel<JSONObject>? = null

    fun deleteQt(epoch: Long, before: Int, after: Int) {
        replies?.trySend(JSONObject().put("v", 1).put("epoch", epoch).put("op", "delete")
            .put("before", before).put("after", after))
    }

    fun sendQt(epoch: Long, text: String, cursor: Int?) {
        replies?.trySend(JSONObject().put("v", 1).put("epoch", epoch)
            .put("op", if (cursor == null) "commit" else "preedit").put("text", text).put("cursor", cursor))
    }

    suspend fun prepareQt(scope: CoroutineScope, update: (JSONObject?) -> Unit) = mutex.withLock {
        if (qt != null) return@withLock
        stageHelper()
        val command = listOf(HELPER, "--qt", Process.myUid().toString())
        val service = supervisor.launchService(command, mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS),
            uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID) ?: return@withLock
        val client = withTimeoutOrNull(4000) {
            service.awaitStarted(4000)
            var peer = open("qt-ime.sock")
            while (peer == null && !service.ended) {
                delay(50)
                peer = open("qt-ime.sock")
            }
            peer
        }
        if (client == null) {
            supervisor.stopLaunch(service.launchId)
            return@withLock
        }
        client.soTimeout = 0
        qt = client
        val output = Channel<JSONObject>(Channel.UNLIMITED)
        replies = output
        scope.launch(Dispatchers.IO) {
            try {
                for (event in output) {
                    val bytes = (event.toString() + "\n").toByteArray()
                    require(bytes.size <= MAX_FRAME)
                    client.outputStream.write(bytes)
                }
            } catch (_: java.io.IOException) {
                client.closeQt()
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                val input = bufferedReader(client)
                val line = ByteArrayOutputStream()
                while (line.size() < MAX_FRAME) {
                    val byte = input.read()
                    if (byte < 0) break
                    if (byte != 10) { line.write(byte); continue }
                    val event = JSONObject(line.toString("UTF-8"))
                    line.reset()
                    withContext(Dispatchers.Main.immediate) { update(event) }
                }
            } catch (_: java.io.IOException) {
                // Closing the session interrupts the blocking reader.
            } finally {
                output.close()
                client.closeQt()
                mutex.withLock {
                    if (qt === client) {
                        replies = null
                        qt = null
                        withContext(Dispatchers.Main.immediate) { update(null) }
                    }
                }
            }
        }
    }

    // On Linux, close alone leaves a blocking read holding the live socket.
    private fun LocalSocket.closeQt() = synchronized(this) {
        try {
            shutdownOutput()
            shutdownInput()
        } catch (_: java.io.IOException) {
            // The peer or the other I/O worker already disconnected.
        }
        close()
    }

    suspend fun disconnect() = mutex.withLock {
        qt?.closeQt()
        qt = null
        replies?.close()
        replies = null
        runCatching { socket?.close() }
        socket = null
        reader = null
    }

    private suspend fun stopLocked() {
        runCatching { socket?.close() }
        socket = null
        reader = null
        // Own the sidecar through the supervisor's stable launch IDs, including a reconnected session.
        val launches = supervisor.guests.value.filter { it.argv == command }.map { it.launchId }.toSet() + listOfNotNull(launchId)
        launches.forEach { supervisor.stopLaunch(it) }
        withTimeout(5000) { supervisor.guests.first { guests -> guests.none { it.launchId in launches } } }
        open()?.use { error("input method shutdown incomplete") }
        launchId = null
        File(runtime, "chinese-ime.sock").delete()
    }

    // Inspect ancillary descriptors on every actual socket read, not every byte of JSON.
    private fun bufferedReader(client: LocalSocket) = BufferedInputStream(object : InputStream() {
        override fun read(): Int {
            val byte = ByteArray(1)
            return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 0xff
        }
        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            val count = client.inputStream.read(bytes, offset, length)
            val descriptors = client.ancillaryFileDescriptors.orEmpty()
            descriptors.forEach { runCatching { android.system.Os.close(it) } }
            require(descriptors.isEmpty()) { "input method descriptors" }
            return count
        }
    })

    private fun open(name: String = "chinese-ime.sock"): LocalSocket? = runCatching {
        LocalSocket().also { client ->
            try {
                client.connect(LocalSocketAddress(File(runtime, name).path, LocalSocketAddress.Namespace.FILESYSTEM))
                require(client.peerCredentials.uid == Process.myUid())
                client.soTimeout = 5000
            } catch (e: Exception) { client.close(); throw e }
        }
    }.getOrNull()

    private suspend fun connect(): LocalSocket {
        open()?.let { return it }
        prepareComponent()
        stageHelper()
        val service = checkNotNull(supervisor.launchService(command, emptyMap(),
            uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID)) { "input method start failed" }
        launchId = service.launchId
        try {
            // Keep the former combined 1s + 3s startup budget, but finish as soon as the service is ready.
            return withTimeoutOrNull(4000) {
                check(service.awaitStarted(4000)) { "input method start failed" }
                var connection = open()
                while (connection == null && !service.ended) {
                    delay(50)
                    connection = open()
                }
                connection
            } ?: error("input method unavailable")
        } catch (failure: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { supervisor.stopLaunch(service.launchId) }
            throw failure
        }
    }

    private fun prepareComponent() {
        val manifest = assets("chinese-ime/manifest.json").bufferedReader().use { JSONObject(it.readText()) }
        val identity = manifest.getString("identity")
        require(identity.matches(Regex("[0-9a-f]{64}")))
        val prefix = File(runtime, "chinese-ime-component")
        val marker = File(prefix, ".identity")
        if (marker.isFile && marker.readText() == identity) return
        check(!prefix.exists() || prefix.deleteRecursively())
        check(prefix.mkdirs())
        val files = manifest.getJSONObject("files")
        val seen = mutableSetOf<String>()
        assets("chinese-ime/component.zip").use { raw ->
            ZipInputStream(raw).use { zip ->
                val buffer = ByteArray(65536)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && files.has(name) && seen.add(name) && !name.startsWith('/') && name.split('/').none { it == ".." || it.isEmpty() })
                    val expected = files.getJSONObject(name)
                    val size = expected.getLong("bytes")
                    require(size in 1..64_000_000)
                    val target = File(prefix, name)
                    check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)

                    target.outputStream().use { output ->
                        var total = 0L
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= size)
                            output.write(buffer, 0, count)
                        }
                        require(total == size)
                    }

                    if (expected.getBoolean("executable")) check(target.setExecutable(true, true))
                }
                require(seen.size == files.length())
            }
        }
        marker.writeText(identity)
    }

    companion object {
        private const val MAX_FRAME = 65536
        private const val HELPER_NAME = "spatial-ime-helper"
        private const val HELPER = "/run/spatialdesktop/$HELPER_NAME"
    }
}
