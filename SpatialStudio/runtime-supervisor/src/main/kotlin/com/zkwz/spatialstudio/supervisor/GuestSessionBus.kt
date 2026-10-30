package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

internal const val SESSION_BUS_SOCKET = "session-bus.sock"
internal const val SESSION_BUS_ADDRESS = "unix:path=/run/spatialdesktop/$SESSION_BUS_SOCKET"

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
    private val start: suspend () -> LaunchOutcome,
    private val ping: suspend () -> Boolean,
) {
    private val mutex = Mutex()
    private var attemptedSession: String? = null

    suspend fun ensureReady(): Boolean = mutex.withLock {
        val session = sessionIdentity() ?: return@withLock false
        var daemon = registeredDaemon()
        if (daemon == null) {
            // A cancelled/timed-out launch may still arrive. Never start a
            // competing daemon or unlink its endpoint in the same session.
            if (attemptedSession == session) return@withLock false
            attemptedSession = session
            val outcome = start()
            if (outcome !is LaunchOutcome.TimedOut) return@withLock false
            daemon = registeredDaemon()
            if (daemon?.launchId != outcome.launchId) return@withLock false
        }
        val expected = daemon ?: return@withLock false
        if (!ping()) return@withLock false
        registeredDaemon() == expected
    }
}
