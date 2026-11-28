package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

internal const val SESSION_BUS_SOCKET = "session-bus.sock"
internal const val SESSION_BUS_ADDRESS = "unix:path=/run/spatialdesktop/$SESSION_BUS_SOCKET"
internal const val SESSION_SERVICE_START_MS = 3_000L
private const val SESSION_BUS_PING_MS = 5_000L

/** Retry only while the very process being prepared is still registered. */
internal suspend fun awaitServiceReady(stillRegistered: () -> Boolean, probe: suspend () -> Boolean,
                                       timeoutMs: Long = SESSION_SERVICE_START_MS): Boolean {
    return withTimeoutOrNull(timeoutMs) {
        while (stillRegistered()) {
            if (probe()) return@withTimeoutOrNull stillRegistered()
            delay(50)
        }
        false
    } == true
}

internal fun sessionBusCommand(): List<String> = listOf(
    // Activation logs can include request argv (including login URLs). Keep
    // them out of guest stdout; readiness/errors use supervised status + Ping.
    "/usr/bin/dbus-daemon", "--session", "--nofork", "--nopidfile", "--syslog-only",
    "--address=$SESSION_BUS_ADDRESS",
)

/** Called only after the preceding PRoot process is confirmed gone. */
internal fun cleanupStaleSessionBus(runtime: File): Boolean = runCatching {
    val socket = File(runtime, SESSION_BUS_SOCKET).toPath()
    if (Files.isDirectory(socket, LinkOption.NOFOLLOW_LINKS)) return@runCatching false
    Files.deleteIfExists(socket)
    true
}.getOrDefault(false)

/** One supervised bus per PRoot session, shared by independent GUI launches. */
internal class GuestSessionBus(
    private val sessionIdentity: suspend () -> String?,
    private val registeredDaemon: () -> GuestProcess?,
    private val start: suspend () -> LaunchId?,
    private val ping: suspend () -> Boolean,
) {
    private val mutex = Mutex()
    private var attemptedSession: String? = null

    suspend fun ensureReady(): Boolean = mutex.withLock {
        val session = sessionIdentity() ?: return@withLock false
        val daemon = registeredDaemon()
        if (daemon == null) {
            // A cancelled/timed-out launch may still arrive. Never start a
            // competing daemon or unlink its endpoint in the same session.
            if (attemptedSession == session) return@withLock false
            attemptedSession = session
            // Preserve the original maximum startup + Ping budget on a slow device,
            // but release the caller on the first real successful response.
            val ready = withTimeoutOrNull(SESSION_SERVICE_START_MS + SESSION_BUS_PING_MS) {
                val launchId = start() ?: return@withTimeoutOrNull false
                val expected = registeredDaemon()?.takeIf { it.launchId == launchId } ?: return@withTimeoutOrNull false
                awaitServiceReady({ registeredDaemon() == expected }, ping, SESSION_SERVICE_START_MS + SESSION_BUS_PING_MS)
            } == true
            StructuredLog.event(if (ready) LogLevel.INFO else LogLevel.WARN,
                Component.RUNTIME_SUPERVISOR, Events.GUEST_SERVICE_READY,
                result = if (ready) "ok" else "error", fields = mapOf("service" to "dbus"))
            return@withLock ready
        }
        if (!ping()) return@withLock false
        registeredDaemon() == daemon
    }
}
