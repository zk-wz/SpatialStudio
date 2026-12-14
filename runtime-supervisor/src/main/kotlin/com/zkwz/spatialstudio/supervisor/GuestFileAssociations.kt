package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class GuestFileAssociation(val mimeType: String, val desktopId: String?, val availableDesktopIds: Set<String> = emptySet(), val generation: Long = 0)

/** One GIO/GAppInfo process per owner in the existing guest session; no shell/per-query processes. */
class GuestFileAssociations private constructor(private val context: Context, private val launcher: GuestAppLauncher, private val isolatedConfiguration: File?) : AutoCloseable {
    constructor(context: Context, launcher: GuestAppLauncher) : this(context, launcher, null)
    private val gate = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var connection: LocalSocket? = null
    private suspend fun connect(prepare: suspend () -> Boolean): LocalSocket = withContext(Dispatchers.IO) {
        // LocalSocket.isClosed() is unsupported on Android; ownership plus I/O retirement is authoritative.
        connection?.let { return@withContext it }
        if (!prepare()) throw IOException("GIO metadata environment unavailable")
        val folder = File(context.cacheDir, "file-associations")
        require(!Files.isSymbolicLink(folder.toPath()))
        check(folder.isDirectory || folder.mkdir())
        val binary = Files.createTempFile(folder.toPath(), "gio-", ".bin").toFile()
        val endpoint = "spatial-files-${Process.myPid()}-${java.util.UUID.randomUUID()}"
        val server = LocalServerSocket(endpoint)
        var launch: Deferred<LaunchOutcome>? = null
        try {
            context.assets.open("guest-tools/file-associations").use { input -> binary.outputStream().use(input::copyTo) }
            check(binary.setExecutable(true, true))
            val env = isolatedConfiguration?.let {
                require(it.canonicalFile.toPath().startsWith(context.cacheDir.canonicalFile.toPath()) && !Files.isSymbolicLink(it.toPath()))
                mapOf("XDG_CONFIG_HOME" to "/mnt/android${it.canonicalPath}")
            }.orEmpty()
            launch = scope.async { launcher.launchFileMetadataService("/mnt/android${binary.path}", endpoint, env) }
            val poll = StructPollfd().apply { fd = server.fileDescriptor; events = OsConstants.POLLIN.toShort() }
            if (Os.poll(arrayOf(poll), 8000) != 1 || poll.revents.toInt() and OsConstants.POLLIN == 0) throw IOException("GIO metadata connection unavailable")
            ensureActive()
            server.accept().also { socket ->
                if (socket.peerCredentials.uid != Process.myUid()) { socket.close(); throw IOException("GIO peer rejected") }
                socket.soTimeout = 6000
                connection = socket
                com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                    com.zkwz.spatialstudio.diagnostics.Component.RUNTIME_SUPERVISOR, "file_metadata_connection", result = "ok")
            }
        } catch (failure: Exception) {
            val outcome = launch?.await()
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,
                com.zkwz.spatialstudio.diagnostics.Component.RUNTIME_SUPERVISOR, "file_metadata_connection", result = "failed",
                fields = mapOf("failureType" to failure.javaClass.simpleName, "outcome" to (outcome?.javaClass?.simpleName ?: "not_started"),
                    "exitCode" to ((outcome as? LaunchOutcome.Completed)?.exit?.exitCode?.toString().orEmpty())))
            (outcome as? LaunchOutcome.TimedOut)?.let { launcher.stopTerminal(it.launchId) }
            throw failure
        } finally { server.close(); binary.delete() }
    }
    suspend fun resolve(path: String, desktopId: String? = null, prepare: suspend () -> Boolean = { true }): GuestFileAssociation? = gate.withLock {
        require(path.startsWith('/') && path.toByteArray().size <= 4096 && path.none { it.isISOControl() })
        require(desktopId == null || validDesktopId(desktopId))
        withContext(Dispatchers.IO) {
            val started = SystemClock.elapsedRealtime()
            repeat(2) {
                try {
                    val socket = connect(prepare)
                    val out = DataOutputStream(socket.outputStream)
                    out.writeInt(MAGIC); out.writeByte(if (desktopId == null) 0 else 1)
                    for (value in listOf(path, desktopId.orEmpty())) { val bytes = value.toByteArray(Charsets.UTF_8); out.writeShort(bytes.size); out.write(bytes) }
                    out.flush()
                    val input = DataInputStream(socket.inputStream)
                    val size = input.readInt()
                    if (size !in 19..1048576) throw IOException("invalid GIO metadata length")
                    val bytes = ByteArray(size); input.readFully(bytes)
                    return@withContext parse(bytes).also {
                        if (desktopId != null && it != null) check(it.desktopId == desktopId)
                        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                            com.zkwz.spatialstudio.diagnostics.Component.RUNTIME_SUPERVISOR, "file_metadata_query", result = if (it != null) "ok" else "failed",
                            durationMs = SystemClock.elapsedRealtime() - started, fields = mapOf("operation" to if (desktopId == null) "query" else "set-default"))
                    }
                } catch (failure: CancellationException) { closeConnection(); throw failure }
                catch (_: IOException) { closeConnection() }
            }
            null
        }
    }
    private fun closeConnection() { connection?.runCatching { close() }; connection = null }
    override fun close() { closeConnection(); scope.cancel() }
    companion object {
        private const val MAGIC = 0x53464131
        private fun validDesktopId(id: String) = id.length > 8 && id.endsWith(".desktop") && id.toByteArray(Charsets.UTF_8).size <= 255 && id.none { it == '/' || it == '\\' || it.isISOControl() }
        internal fun parse(bytes: ByteArray): GuestFileAssociation? = try {
            val input = DataInputStream(ByteArrayInputStream(bytes))
            require(input.readInt() == MAGIC)
            val status = input.readUnsignedByte(); require(status in 0..1)
            val generation = input.readLong(); require(generation >= 0)
            fun string(maximum: Int): String {
                val length = input.readUnsignedShort(); require(length <= maximum)
                val data = ByteArray(length); input.readFully(data)
                return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString()
            }
            val mime = string(255); val default = string(255).takeIf(String::isNotEmpty)
            val count = input.readUnsignedShort(); require(count <= 4096)
            val ids = List(count) { string(255).also { require(validDesktopId(it)) } }.toSet()
            require(input.available() == 0 && (default == null || validDesktopId(default)))
            if (status == 0 && mime.matches(Regex("[a-z0-9][a-z0-9.+-]*/[a-z0-9.+-]+"))) GuestFileAssociation(mime, default, ids, generation) else null
        } catch (_: Exception) { null }
    }
}
