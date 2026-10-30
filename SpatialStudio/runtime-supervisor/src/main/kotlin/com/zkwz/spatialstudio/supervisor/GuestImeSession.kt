package com.zkwz.spatialstudio.supervisor

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** One supervised Fcitx sidecar in the existing PRoot. The private prefix never changes guest libraries. */
class GuestImeSession(
    private val runtime: File,
    private val assets: (String) -> InputStream,
    private val supervisor: RuntimeSupervisor,
) {
    private val mutex = Mutex()
    private var socket: LocalSocket? = null

    suspend fun exchange(request: JSONObject): JSONObject = mutex.withLock {
        val client = socket ?: connect().also { socket = it }
        try {
            val bytes = (request.toString() + "\n").toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_FRAME)
            client.outputStream.write(bytes)
            client.outputStream.flush()
            val body = ByteArrayOutputStream()
            while (body.size() < MAX_FRAME) {
                val byte = client.inputStream.read()
                check(byte >= 0) { "input method disconnected" }
                val descriptors = client.ancillaryFileDescriptors.orEmpty()
                descriptors.forEach { runCatching { android.system.Os.close(it) } }
                require(descriptors.isEmpty()) { "input method descriptors" }
                if (byte == 10) return@withLock JSONObject(body.toString("UTF-8")).also { require(it.getInt("v") == 1) }
                body.write(byte)
            }
            error("input method frame limit")
        } catch (failure: Exception) {
            runCatching { client.close() }
            socket = null
            throw failure
        }
    }

    suspend fun disconnect() = mutex.withLock {
        runCatching { socket?.close() }
        socket = null
    }

    private suspend fun connect(): LocalSocket {
        fun open(): LocalSocket? = runCatching {
            LocalSocket().also { client ->
                try {
                    client.connect(LocalSocketAddress(File(runtime, "chinese-ime.sock").path, LocalSocketAddress.Namespace.FILESYSTEM))
                    require(client.peerCredentials.uid == Process.myUid())
                    client.soTimeout = 5000
                } catch (e: Exception) { client.close(); throw e }
            }
        }.getOrNull()
        open()?.let { return it }
        val prefix = prepareComponent()
        val guest = "/run/spatialdesktop/${prefix.name}"
        val result = supervisor.launchCommand(listOf("/usr/bin/dbus-run-session", "--", "/usr/bin/python", "$guest/helper.py", Process.myUid().toString()),
            uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = 1000)
        check(result is LaunchOutcome.TimedOut) { "input method start failed" }
        repeat(60) { open()?.let { return it }; delay(50) }
        error("input method unavailable")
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
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && files.has(name) && seen.add(name) && !name.startsWith('/') && name.split('/').none { it == ".." || it.isEmpty() })
                    val expected = files.getJSONObject(name)
                    val size = expected.getLong("bytes")
                    require(size in 1..64_000_000)
                    val target = File(prefix, name)
                    check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)
                    val sha = MessageDigest.getInstance("SHA-256")
                    target.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= size)
                            sha.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        require(total == size)
                    }
                    require(sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected.getString("sha256"))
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
