package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.DesktopIntegration
import com.zkwz.spatialstudio.runtime.api.LaunchId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val WINE_LAUNCHER = "/usr/local/bin/spatial-wine"

/**
 * Guest application launcher: starts Wayland clients inside the SRT session.
 * Each [launchTerminal] / [launchApp] call allocates a new launchId (Phase 6:
 * multiple foot windows).
 */

/** Launch-level guest identity constants (single SRT session, dual identity). */
object GuestIdentity {
    const val USER_UID = com.zkwz.spatialstudio.runtime.api.GuestAccount.USER_UID
    const val USER_GID = com.zkwz.spatialstudio.runtime.api.GuestAccount.INITIAL_GID
    const val GPU_VK_ICD = "/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json"
    const val GPU_EGL_VENDOR = "/opt/spatial-gpu/share/glvnd/egl_vendor.d/50_spatial.json"
}

/** Host-only presentation metadata, attached to an actual supervised launch. */
data class GuestApplicationName(val appId: String, val name: String, val terminal: Boolean = false)

/** Fixed managed sidecar identity; provision commands may reuse only this agent. */
internal fun packageServiceCommand(): List<String> = listOf(
    "/usr/local/bin/package-service", "/run/spatialdesktop/package.sock",
)

private const val LOCAL_PATH = "/usr/local/sbin:/usr/local/bin"
private const val SYSTEM_PATH = "/usr/sbin:/usr/bin:/sbin:/bin"
internal const val GUEST_PATH = "$LOCAL_PATH:$SYSTEM_PATH"
internal const val DESKTOP_PATH = "$LOCAL_PATH:${DesktopIntegration.OPEN_DIRECTORY}:$SYSTEM_PATH"
private val desktopAppEnv = mapOf(
    "PATH" to DESKTOP_PATH,
    "SPATIAL_APP_LIBRARY_SCOPE" to "1",
)

private val waylandEnv = mapOf(
    "WAYLAND_DISPLAY" to "wayland-0",
    "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
    "XDG_SESSION_TYPE" to "wayland",
    "DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS,
    "XDG_DATA_DIRS" to "${com.zkwz.spatialstudio.rootfs.HostApplications.DATA_DIRECTORY}:/usr/local/share:/usr/share",
    "GDK_BACKEND" to "wayland",
    "QT_QPA_PLATFORM" to "wayland",
    "SDL_VIDEODRIVER" to "wayland",
    "ELECTRON_OZONE_PLATFORM_HINT" to "wayland",
    "MOZ_ENABLE_WAYLAND" to "1",
    // Terminal children (mpv, GTK, …) inherit this. Without the ICD
    // path, Mesa Zink fails VkCreateInstance (INCOMPATIBLE_DRIVER) and
    // players fall through to SDL software GL.
    "VK_DRIVER_FILES" to GuestIdentity.GPU_VK_ICD,
    "__EGL_VENDOR_LIBRARY_FILENAMES" to GuestIdentity.GPU_EGL_VENDOR,
    // Phase 4.2 proved this exact dispatch through the fd-less Kopper
    // patch. Without it, Chromium/GTK may select Arch's system Mesa and
    // fail in dri2_setup_device before reaching Turnip.
    "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
)

/** Desktop entry points use the same session paths as a new application, not the caller's. */
fun desktopLaunchEnvironment(assets: android.content.res.AssetManager, root: java.io.File): Map<String, String> =
    buildMap {
        putAll(waylandEnv)
        putAll(desktopAppEnv)
        guestAudioRevision(assets)?.let { GuestAudioComponent(it, root, null).configureSearchPaths(this) }
    }

class GuestAppLauncher(
    private val supervisor: RuntimeSupervisor,
    private val languageEnvironment: suspend () -> Map<String, String> = { emptyMap() },
    private val codecEnvironment: suspend () -> Map<String, String> = { emptyMap() },
    private val ensureCredentials: suspend () -> CredentialReadiness = { CredentialReadiness.READY },
    private val managedWineLauncher: () -> Boolean = { false },
    private val prepareQtInput: suspend () -> Unit = {},
    private val usesChromium: (List<String>) -> Boolean = { false },
    private val fontEnvironment: suspend () -> Map<String, String> = { emptyMap() },
) {

    private val packageServiceMutex = Mutex()
    private val wineMutex = Mutex()
    private val audioSidecarMutex = Mutex()
    private var audioSession: String? = null
    @Volatile private var audioComponent: GuestAudioComponent? = null
    private var audioLaunch: GuestServiceLaunch? = null
    private var readyAudio: GuestProcess? = null
    // Threaded xz workers hit SIGSYS on set_robust_list under the inherited filters.
    // XZ_DEFAULTS leaves explicit application options and command-line flags in control.
    private val userToolDefaults = mapOf("XZ_DEFAULTS" to "-T1")
    private val busCommand = sessionBusCommand()
    private val sessionBus = GuestSessionBus(
        sessionIdentity = supervisor::runningSessionIdentity,
        registeredDaemon = {
            supervisor.guests.value.singleOrNull { it.argv == busCommand }
        },
        start = {
            val service = supervisor.launchService(
                busCommand, buildMap {
                    putAll(userToolDefaults)
                    put("XDG_RUNTIME_DIR", "/run/spatialdesktop")
                    // Activated processes inherit the same client ABI and PCM as direct launches.
                    supervisor.guestAudioComponent()?.configureClient(this)
                },
                GuestIdentity.USER_UID, GuestIdentity.USER_GID,
            )
            service?.takeIf { it.awaitStarted(SESSION_SERVICE_START_MS) }?.launchId
        },
        ping = probe@ {
            val started = System.nanoTime()
            supervisor.busObservers.ping()?.let { return@probe it }
            // Cold starts and sessions without a connected observer still probe independently.
            val remainingMs = 5_000L - (System.nanoTime() - started) / 1_000_000L
            if (remainingMs <= 0) return@probe false
            val outcome = supervisor.launchCommand(
                argv = listOf(
                    "/usr/bin/timeout", "--kill-after=1s", "2s",
                    "/usr/bin/dbus-send", "--session", "--type=method_call", "--print-reply",
                    "--reply-timeout=1000", "--dest=org.freedesktop.DBus", "/",
                    "org.freedesktop.DBus.Peer.Ping",
                ),
                env = mapOf("DBUS_SESSION_BUS_ADDRESS" to SESSION_BUS_ADDRESS),
                uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = remainingMs,
            )
            if (outcome is LaunchOutcome.TimedOut) supervisor.stopLaunch(outcome.launchId)
            outcome is LaunchOutcome.Completed && outcome.exit.exitCode == 0 && outcome.exit.signal == null
        },
    )
    private val names = MutableStateFlow<Map<LaunchId, GuestApplicationName>>(emptyMap())
    val applicationNames: StateFlow<Map<LaunchId, GuestApplicationName>> = names.asStateFlow()

    /** Launches a new foot window. Always a fresh launchId. */
    suspend fun launchTerminal(): LaunchId? =
        (launchTerminalResult() as? LaunchOutcome.TimedOut)?.launchId

    /** Preserves the exit/unknown result; no result here proves a Wayland window. */
    suspend fun launchTerminalResult(): LaunchOutcome {
        return rememberName(GuestApplicationName("com.zkwz.spatialstudio.terminal", "终端", true), launchUserApplication(
            argv = listOf("/usr/bin/foot", "--app-id=com.zkwz.spatialstudio.terminal"),
            requireCredentials = false,
        ))
    }

    /** Launch a catalog entry as uid 1000. XWayland-required entries are refused. */
    suspend fun launchApp(argv: List<String>, extraEnv: Map<String, String> = emptyMap()): LaunchId? =
        (launchAppResult(argv, extraEnv) as? LaunchOutcome.TimedOut)?.launchId

    suspend fun launchAppResult(argv: List<String>, extraEnv: Map<String, String> = emptyMap(), applicationName: GuestApplicationName? = null,
        reinitializeWine: Boolean = false): LaunchOutcome {
        if (argv.isEmpty()) return LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "empty argv")
        suspend fun launch() = rememberName(applicationName, launchUserApplication(
            argv = argv,
            extraEnv = if (argv.first() == WINE_LAUNCHER) extraEnv else desktopAppEnv + extraEnv,
            reinitializeWine = reinitializeWine,
        ))
        return if (argv.first() == WINE_LAUNCHER) wineMutex.withLock { launch() } else launch()
    }

    /** Keep new Windows launches out of the gap between stopping the old server and migrating prefixes. */
    suspend fun switchWineRuntime(commit: () -> Unit) = wineMutex.withLock {
        suspend fun runStep(option: String) {
            val result = supervisor.launchCommand(listOf(WINE_LAUNCHER, option), waylandEnv,
                uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = Long.MAX_VALUE)
            check(result is LaunchOutcome.Completed && result.exit.signal == null && result.exit.exitCode == 0) {
                "Wine update failed at $option"
            }
        }
        runStep("--stop-for-update")
        commit()
        runStep("--migrate-prefixes")
    }

    /** Fixed metadata worker: no windows, audio, codecs or credential-unlock dependency. */
    internal suspend fun launchFileMetadataService(binary: String, endpoint: String, configuration: Map<String, String>): LaunchOutcome = supervisor.withRuntimeUse {
        require(binary.startsWith("/mnt/android/") && endpoint.startsWith("spatial-files-"))
        supervisor.launchCommand(argv = listOf(binary, endpoint, android.os.Process.myUid().toString()),
            env = mapOf("XDG_DATA_DIRS" to "${com.zkwz.spatialstudio.rootfs.HostApplications.DATA_DIRECTORY}:/usr/local/share:/usr/share",
                "XDG_RUNTIME_DIR" to "/run/spatialdesktop") + languageEnvironment() + configuration,
            uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = 1000)
    } ?: LaunchOutcome.NotRunning

    private fun rememberName(name: GuestApplicationName?, outcome: LaunchOutcome): LaunchOutcome {
        if (name != null && outcome is LaunchOutcome.TimedOut) {
            val live = supervisor.guests.value.map { it.launchId }.toSet()
            names.update { old -> old.filterKeys { it in live } + (outcome.launchId to name) }
        }
        return outcome
    }

    /** Package RPC sidecar for catalog transactions. Not required by app launch. */
    suspend fun ensurePackageService(): Boolean = packageServiceMutex.withLock {
        ensurePackageServiceLocked()
    }

    /** Called only by the admitted store transaction, before any plan is created. */
    suspend fun preparePackageServiceRepository(provisioner: GuestProvisioner, guestPath: String): Boolean = packageServiceMutex.withLock {
        provisioner.preparePackageServiceRepository(guestPath, ::stopPackageServiceLocked, ::ensurePackageServiceLocked)
    }

    private suspend fun stopPackageServiceLocked(): Boolean {
        val command = packageServiceCommand()
        for (service in supervisor.guests.value.filter { it.argv == command }) {
            if (!supervisor.stopLaunchAndAwaitExit(service.launchId)) return false
        }
        return true
    }

    private suspend fun ensurePackageServiceLocked(): Boolean {
        val command = packageServiceCommand()
        if (supervisor.guests.value.any { it.argv == command }) {
            return true
        }
        return launchArgv(
            argv = command,
            env = emptyMap(),
            uid = null,
            gid = null,
        ) != null
    }

    /**
     * Diagnostic Wayland clients deliberately bypass the user-application
     * audio invariant. Product terminal/catalog launches must use
     * [launchTerminal] or [launchApp].
     */
    suspend fun launchDiagnosticWaylandProbe(
        argv: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
    ): LaunchId? {
        if (argv.isEmpty()) return null
        return launchArgv(
            argv = argv,
            env = waylandEnv + codecEnvironment() + extraEnv,
            uid = GuestIdentity.USER_UID,
            gid = GuestIdentity.USER_GID,
        )
    }

    private suspend fun launchUserApplication(
        argv: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        requireCredentials: Boolean = true,
        reinitializeWine: Boolean = false,
    ): LaunchOutcome = supervisor.withRuntimeUse {
        launchAfterAudioStartAttempt(
            ensureAudio = ::ensureAudioSidecar,
            onAudioUnavailable = {
                StructuredLog.event(
                    LogLevel.WARN,
                    Component.RUNTIME_SUPERVISOR,
                    Events.GUEST_CMD_LAUNCH,
                    result = "degraded",
                    fields = mapOf(
                        "argv0" to (argv.firstOrNull() ?: ""),
                        "reason" to "audio_sidecar_unavailable",
                    ),
                )
            },
            launch = userLaunch@ {
                if (!sessionBus.ensureReady()) {
                    StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                        fields = mapOf("reason" to "session_bus_unavailable"))
                    return@userLaunch LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "session_bus_unavailable")
                }
                if (requireCredentials && ensureCredentials() == CredentialReadiness.UNAVAILABLE) {
                    return@userLaunch LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "credential_keyring_unavailable")
                }
                var preparing = LaunchOutcome.EnvironmentPart.DISPLAY_SCALE
                val environment = try {
                    val display = fontEnvironment()
                    preparing = LaunchOutcome.EnvironmentPart.LOCALE
                    val language = languageEnvironment()
                    preparing = LaunchOutcome.EnvironmentPart.CODEC
                    display + language + codecEnvironment()
                } catch (e: CancellationException) {
                    throw e
                } catch (failure: Exception) {
                    val reason = "launch_environment_unavailable"
                    StructuredLog.event(
                        LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                        fields = mapOf("reason" to reason, "part" to preparing.name,
                            "exceptionType" to failure.javaClass.simpleName),
                    )
                    return@userLaunch LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, reason, preparing)
                }
                val assignments = if (argv.firstOrNull() == "/usr/bin/env")
                    argv.drop(1).takeWhile { '=' in it } else emptyList()
                if ("QT_IM_MODULE=fcitx5" in assignments) {
                    try {
                        prepareQtInput()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                            result = "degraded", fields = mapOf("reason" to "qt_input_unavailable"))
                    }
                }
                val env = buildMap {
                    putAll(userToolDefaults)
                    putAll(waylandEnv)
                    putAll(environment)
                    putAll(extraEnv)
                    val preload = assignments.lastOrNull { it.startsWith("LD_PRELOAD=") }?.substringAfter('=')
                    val libraries = preload ?: get("LD_PRELOAD")
                    val preloads = libraries?.split(':', ' ').orEmpty()
                    if (preloads.isNotEmpty()) {
                        try {
                            supervisor.prepareGuestPreloads(preloads)
                        } catch (failure: java.io.IOException) {
                            StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR,
                                Events.GUEST_CMD_LAUNCH, result = "degraded",
                                fields = mapOf("reason" to "guest_preload_unavailable",
                                    "exceptionType" to failure.javaClass.simpleName))
                        }
                    }
                    val requested = GuestNetworkMonitor.LIBRARY in preloads
                    if (requested || (libraries == null && usesChromium(argv))) {
                        supervisor.networkMonitor.prepare()?.let { if (!requested) put("LD_PRELOAD", it) }
                    }
                    audioComponent?.configureClient(this)
                    put("DBUS_SESSION_BUS_ADDRESS", SESSION_BUS_ADDRESS)
                }
                if (argv.firstOrNull() == WINE_LAUNCHER && managedWineLauncher()) {
                    val prepare = listOf(argv.first(), "--prepare-only") +
                        (if (reinitializeWine) listOf("--reinitialize") else emptyList()) + argv.drop(1)
                    val outcome = preserveLaunchOutcome {
                        supervisor.launchCommand(prepare, env, uid = GuestIdentity.USER_UID,
                            gid = GuestIdentity.USER_GID, timeoutMs = Long.MAX_VALUE)
                    }
                    if (outcome !is LaunchOutcome.Completed || outcome.exit.exitCode != 0 || outcome.exit.signal != null) {
                        val result = if (outcome is LaunchOutcome.Completed && outcome.exit.exitCode == 78 && outcome.exit.signal == null)
                            LaunchOutcome.Failed(ErrorCode.WINE_INITIALIZATION_FAILED, "wine_initialization_failed") else outcome
                        if (result is LaunchOutcome.Failed && result.errorCode == ErrorCode.WINE_INITIALIZATION_FAILED) {
                            StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                                errorCode = result.errorCode, result = "error", fields = mapOf("reason" to result.detail))
                        }
                        return@userLaunch result
                    }
                }
                launchArgvResult(
                    argv = argv,
                    env = env,
                    uid = GuestIdentity.USER_UID,
                    gid = GuestIdentity.USER_GID,
                )
            },
        )
    } ?: LaunchOutcome.NotRunning

    /** Initialization and every session use the same preparation as application launch. */
    suspend fun prepareSessionCredentials(onBusReady: () -> Unit = {}): CredentialReadiness = supervisor.withRuntimeUse {
        if (!sessionBus.ensureReady()) CredentialReadiness.UNAVAILABLE else {
            onBusReady()
            ensureCredentials()
        }
    } ?: CredentialReadiness.UNAVAILABLE

    /** Prewarm uses exactly the same single-flight audio start attempt as GUI launches. */
    suspend fun prepareSessionAudio(): Boolean = supervisor.withRuntimeUse { ensureAudioSidecar() } ?: false

    private suspend fun ensureAudioSidecar(): Boolean = audioSidecarMutex.withLock {
        val session = supervisor.runningSessionIdentity() ?: return@withLock false
        if (audioSession != session) {
            audioSession = session
            audioComponent = null
            audioLaunch = null
            readyAudio = null
        }
        val component = audioComponent ?: try {
            supervisor.prepareAudioComponent().also { audioComponent = it }
        } catch (_: java.io.IOException) {
            return@withLock false
        }
        fun registeredAudio() = supervisor.guests.value.firstOrNull { it.argv == component.serviceCommand }
        val existing = registeredAudio()
        if (existing != null && existing == readyAudio) return@withLock true

        val ready = if (existing != null) {
            // An existing daemon that was not confirmed previously gets a single query, not another startup wait.
            if (probeAudio(component) && registeredAudio() == existing) existing else null
        } else {
            if (audioLaunch?.ended != false) {
                // Publish the submitted handle before cancellation can allow another caller into the mutex.
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    audioLaunch = supervisor.launchService(
                        argv = component.serviceCommand,
                        env = component.serviceEnvironment,
                        uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID,
                    )
                }
            }
            val service = audioLaunch ?: return@withLock false
            withTimeoutOrNull(SESSION_SERVICE_START_MS) {
                if (!service.awaitStarted(SESSION_SERVICE_START_MS)) return@withTimeoutOrNull null
                val expected = registeredAudio()?.takeIf { it.launchId == service.launchId } ?: return@withTimeoutOrNull null
                expected.takeIf { awaitServiceReady({ registeredAudio() == expected }, { probeAudio(component) }) }
            }
        }
        readyAudio = ready
        StructuredLog.event(if (ready != null) LogLevel.INFO else LogLevel.WARN,
            Component.RUNTIME_SUPERVISOR, Events.GUEST_SERVICE_READY,
            result = if (ready != null) "ok" else "degraded", fields = mapOf("service" to "audio"))
        ready != null
    }

    /** Registration alone does not imply the native registry has published our output node. */
    private suspend fun probeAudio(component: GuestAudioComponent): Boolean {
        val outcome = supervisor.launchCommand(
            argv = component.probeCommand,
            env = component.serviceEnvironment,
            uid = GuestIdentity.USER_UID, gid = GuestIdentity.USER_GID, timeoutMs = 5_000,
        )
        if (outcome is LaunchOutcome.TimedOut) supervisor.stopLaunch(outcome.launchId)
        return outcome is LaunchOutcome.Completed && outcome.exit.exitCode == 0 && outcome.exit.signal == null
    }

    private suspend fun launchArgv(
        argv: List<String>, env: Map<String, String>, uid: Int?, gid: Int?,
    ): LaunchId? = (launchArgvResult(argv, env, uid, gid) as? LaunchOutcome.TimedOut)?.launchId

    private suspend fun launchArgvResult(
        argv: List<String>, env: Map<String, String>, uid: Int?, gid: Int?,
    ): LaunchOutcome = preserveLaunchOutcome {
        supervisor.launchCommand(argv = argv, env = env, uid = uid, gid = gid, timeoutMs = 3_000)
            .also { outcome ->
                val failed = outcome !is LaunchOutcome.TimedOut &&
                    !(outcome is LaunchOutcome.Completed && outcome.exit.exitCode == 0 && outcome.exit.signal == null)
                StructuredLog.event(
                    if (failed) LogLevel.ERROR else LogLevel.INFO,
                    Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                    result = if (failed) "error" else if (outcome is LaunchOutcome.TimedOut) "pending" else "exited",
                    errorCode = if (failed) ErrorCode.GUEST_CMD_LAUNCH_FAILED else null,
                    fields = mapOf("outcome" to outcome.javaClass.simpleName, "argv0" to (argv.firstOrNull() ?: "")),
                )
            }
    }

    /** Escalated kill for the running terminal launch. */
    suspend fun stopTerminal(launchId: LaunchId): Boolean {
        return supervisor.stopLaunch(launchId)
    }

    @Volatile
    private var activeProbeLaunchId: LaunchId? = null

    /**
     * GPU probe launcher (Phase 4 gates): guest-vk-probe (G3-A) or
     * guest-egl-probe (G3-B). GPU env dispatch via ICD/vendor JSON files only;
     * no LD_LIBRARY_PATH (zero guest pollution). Single-flight by launch
     * liveness: a previous probe that already exited does not block a new one.
     */
    suspend fun launchGpuProbe(probe: String, mode: String, color: String?): LaunchId? {
        if (probe != "vk" && probe != "egl") return null
        activeProbeLaunchId?.let { prev ->
            val stillRunning = supervisor.guests.value.any { it.launchId == prev }
            if (stillRunning) return null
        }
        val binary = if (probe == "vk") "/usr/local/bin/guest-vk-probe" else "/usr/local/bin/guest-egl-probe"
        val argv = buildList {
            add(binary)
            add(mode)
            color?.split(",")?.take(3)?.forEach { add(it) }
        }
        val env = mapOf(
            "WAYLAND_DISPLAY" to "wayland-0",
            "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
            "VK_DRIVER_FILES" to GuestIdentity.GPU_VK_ICD,
            "__EGL_VENDOR_LIBRARY_FILENAMES" to GuestIdentity.GPU_EGL_VENDOR,
        ) + if (probe == "egl") mapOf("MESA_LOADER_DRIVER_OVERRIDE" to "zink") else emptyMap()
        return try {
            val outcome = supervisor.launchCommand(argv = argv, env = env, timeoutMs = 3_000)
            when (outcome) {
                is LaunchOutcome.TimedOut -> {
                    activeProbeLaunchId = outcome.launchId
                    StructuredLog.event(
                        LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "ok", fields = mapOf("argv0" to binary, "probe" to probe, "mode" to mode),
                    )
                    outcome.launchId
                }
                else -> {
                    StructuredLog.event(
                        LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "error",
                        errorCode = com.zkwz.spatialstudio.runtime.api.ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                        fields = mapOf("outcome" to outcome.javaClass.simpleName, "probe" to probe),
                    )
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Real-app evidence launcher (non-blocking Gate support): vkcube or
     * gtk4-demo with the same GPU dispatch env.
     */
    suspend fun launchRealApp(app: String): LaunchId? {
        val binary = when (app) {
            "vkcube" -> "/usr/bin/vkcube"
            "gtk4-demo" -> "/usr/bin/gtk4-demo"
            else -> return null
        }
        val env = mapOf(
            "WAYLAND_DISPLAY" to "wayland-0",
            "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
            "VK_DRIVER_FILES" to GuestIdentity.GPU_VK_ICD,
            "__EGL_VENDOR_LIBRARY_FILENAMES" to GuestIdentity.GPU_EGL_VENDOR,
            "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
            "GSK_DEBUG" to "renderer",
        )
        val outcome = supervisor.launchCommand(argv = listOf(binary), env = env, timeoutMs = 3_000)
        return when (outcome) {
            is LaunchOutcome.TimedOut -> {
                StructuredLog.event(
                    LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                    result = "ok", fields = mapOf("argv0" to binary),
                )
                outcome.launchId
            }
            else -> null
        }
    }

}

/** Audio is best-effort: its failure is observable but never blocks an application. */
internal suspend fun <T> launchAfterAudioStartAttempt(
    ensureAudio: suspend () -> Boolean,
    onAudioUnavailable: () -> Unit = {},
    launch: suspend () -> T,
): T {
    if (!ensureAudio()) onAudioUnavailable()
    return launch()
}

/** Cancellation belongs to the caller, never to the launch failure UI. */
internal suspend fun preserveLaunchOutcome(launch: suspend () -> LaunchOutcome): LaunchOutcome =
    try { launch() }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "launch unavailable") }
