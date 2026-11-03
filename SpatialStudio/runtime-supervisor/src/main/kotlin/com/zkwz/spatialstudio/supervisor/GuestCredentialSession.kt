package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.zkwz.spatialstudio.diagnostics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** One headless credential service in the shared PRoot/bus. Never store a guest plaintext password. */
class GuestCredentialSession(private val context: Context, private val supervisor: RuntimeSupervisor,
    private val openComponent: (String) -> java.io.InputStream = com.zkwz.spatialstudio.rootfs.EnvironmentPayload(File(context.filesDir, "environment-payloads"))::open) {
    private val gate = Mutex()
    private val keys = GuestCredentialKey(context)
    private var socket: LocalSocket? = null
    private var session: String? = null

    suspend fun ensureReady(): CredentialReadiness = gate.withLock {
        withContext(Dispatchers.IO) {
            val identity = supervisor.runningSessionIdentity() ?: return@withContext CredentialReadiness.UNAVAILABLE
            if (session != identity) disconnectLocked()
            try {
                val connection = socket
                val result = if (connection == null) connect(identity) else {
                    connection.outputStream.write(0)
                    connection.outputStream.flush()
                    read(connection)
                }
                StructuredLog.event(if (result == CredentialReadiness.READY) LogLevel.INFO else LogLevel.WARN,
                    Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                    result = if (result == CredentialReadiness.READY) "ok" else "degraded",
                    fields = mapOf("reason" to when (result) {
                        CredentialReadiness.READY -> "credential_keyring_ready"
                        CredentialReadiness.LEGACY_LOCKED -> "credential_keyring_legacy_unlock_required"
                        CredentialReadiness.UNAVAILABLE -> "credential_keyring_unavailable"
                    }))
                result
            } catch (cancelled: CancellationException) { disconnectLocked(); throw cancelled }
            catch (_: Exception) {
                disconnectLocked()
                StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                    result = "error", fields = mapOf("reason" to "credential_keyring_unavailable"))
                CredentialReadiness.UNAVAILABLE
            }
        }
    }

    suspend fun disconnect() = gate.withLock { disconnectLocked() }
    private fun disconnectLocked() { runCatching { socket?.close() }; socket = null; session = null }

    private suspend fun connect(identity: String): CredentialReadiness = coroutineScope {
        val prefix = prepareComponent()
        val endpoint = "spatial-keyring-${UUID.randomUUID()}"
        val server = LocalServerSocket(endpoint)
        val bytes = keys.loadOrCreate()
        var launch: Deferred<LaunchOutcome>? = null
        var connection: LocalSocket? = null
        try {
            val guestPrefix = "/mnt/android${prefix.path}"
            launch = async(Dispatchers.IO) {
                supervisor.launchCommand(listOf("$guestPrefix/keyring-helper", endpoint, Process.myUid().toString(), guestPrefix),
                    env = mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS, "XDG_RUNTIME_DIR" to "/run/spatialdesktop"),
                    uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = 1000)
            }
            val poll = StructPollfd().apply { fd = server.fileDescriptor; events = OsConstants.POLLIN.toShort() }
            check(Os.poll(arrayOf(poll), 8000) == 1 && poll.revents.toInt() and OsConstants.POLLIN != 0)
            ensureActive()
            connection = server.accept()
            check(connection.peerCredentials.uid == Process.myUid())
            connection.soTimeout = 20_000
            val output = DataOutputStream(connection.outputStream)
            output.writeInt(CredentialProtocol.MAGIC)
            output.write(bytes)
            output.flush()
            val result = read(connection)
            check(supervisor.runningSessionIdentity() == identity)
            val outcome = launch.await()
            check(outcome is LaunchOutcome.TimedOut && supervisor.guests.value.any { it.launchId == outcome.launchId })
            socket = connection
            session = identity
            result
        } catch (failure: Exception) {
            connection?.close()
            // A timed-out command is still live. Close only this failed helper,
            // never the shared bus or an existing credential service.
            withContext(NonCancellable) { (launch?.await() as? LaunchOutcome.TimedOut)?.let { supervisor.stopLaunch(it.launchId) } }
            throw failure
        } finally { bytes.fill(0); server.close() }
    }

    private fun read(connection: LocalSocket): CredentialReadiness {
        val result = CredentialProtocol.read(DataInputStream(connection.inputStream))
        val descriptors = connection.ancillaryFileDescriptors.orEmpty()
        descriptors.forEach { runCatching { Os.close(it) } }
        check(descriptors.isEmpty())
        return result
    }

    private fun prepareComponent(): File {
        val manifest = openComponent("credential-keyring/manifest.json").bufferedReader().use { JSONObject(it.readText()) }
        val identity = manifest.getString("identity").also { require(it.matches(Regex("[a-f0-9]{64}"))) }
        val root = File(context.filesDir, "credential-components")
        require(!Files.isSymbolicLink(root.toPath()))
        check(root.isDirectory || root.mkdir())
        val prefix = File(root, identity)
        require(!Files.isSymbolicLink(prefix.toPath()))
        if (prefix.isDirectory) return prefix
        val staging = Files.createTempDirectory(root.toPath(), "stage-").toFile()
        try {
            val records = manifest.getJSONObject("files")
            val seen = mutableSetOf<String>()
            openComponent("credential-keyring/component.zip").use { raw -> ZipInputStream(raw).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && !name.startsWith('/') && name.split('/').none { it.isEmpty() || it == "." || it == ".." })
                    require(records.has(name) && seen.add(name))
                    val row = records.getJSONObject(name)
                    val size = row.getLong("bytes").also { require(it in 1..16_000_000) }
                    val target = File(staging, name)
                    check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs())
                    val digest = MessageDigest.getInstance("SHA-256")
                    target.outputStream().use { output ->
                        val buffer = ByteArray(65536); var total = 0L
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count; require(total <= size)
                            digest.update(buffer, 0, count); output.write(buffer, 0, count)
                        }
                        require(total == size)
                    }
                    require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == row.getString("sha256"))
                    if (row.getBoolean("executable")) check(target.setExecutable(true, true))
                }
                require(seen.size == records.length())
            } }
            Files.move(staging.toPath(), prefix.toPath(), ATOMIC_MOVE)
            return prefix
        } finally { if (Files.exists(staging.toPath(), NOFOLLOW_LINKS)) staging.deleteRecursively() }
    }
}
