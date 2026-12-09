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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** One supervised Fcitx sidecar in the existing PRoot. The private prefix never changes guest libraries. */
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
    private val command get() = listOf("/usr/bin/dbus-run-session", "--", "/usr/bin/python",
        "/run/spatialdesktop/chinese-ime-component/helper.py", Process.myUid().toString())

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

    suspend fun disconnect() = mutex.withLock {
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

    private fun open(): LocalSocket? = runCatching {
        LocalSocket().also { client ->
            try {
                client.connect(LocalSocketAddress(File(runtime, "chinese-ime.sock").path, LocalSocketAddress.Namespace.FILESYSTEM))
                require(client.peerCredentials.uid == Process.myUid())
                client.soTimeout = 5000
            } catch (e: Exception) { client.close(); throw e }
        }
    }.getOrNull()

    private suspend fun connect(): LocalSocket {
        open()?.let { return it }
        val prefix = prepareComponent()
        // The bridge is application code; use the running APK's copy with the existing pinned engine.
        helperAsset().use { source -> File(prefix, "helper.py").outputStream().use { output -> source.copyTo(output) } }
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

    private fun prepareComponent(): File {
        val manifest = assets("chinese-ime/manifest.json").bufferedReader().use { JSONObject(it.readText()) }
        val identity = manifest.getString("identity")
        require(identity.matches(Regex("[0-9a-f]{64}")))
        val prefix = File(runtime, "chinese-ime-component")
        val marker = File(prefix, ".identity")
        if (marker.isFile && marker.readText() == identity) return prefix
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
        return prefix
    }

    companion object { private const val MAX_FRAME = 65536 }
}
