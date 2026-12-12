package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.rootfs.RootfsPaths
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlCodec
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/** Outcome of one guest command launch attempt. */
sealed interface LaunchOutcome {
    enum class EnvironmentPart { DISPLAY_SCALE, LOCALE, CODEC }

    data class Completed(val exit: SessionCtlMessage.Exit) : LaunchOutcome
    data object NotRunning : LaunchOutcome
    data class Failed(
        val errorCode: ErrorCode,
        val detail: String,
        val environmentPart: EnvironmentPart? = null,
    ) : LaunchOutcome
    data class TimedOut(val launchId: LaunchId) : LaunchOutcome
    data class SessionClosed(val launchId: LaunchId) : LaunchOutcome
}

/** A supervised long-lived process: registration is not proof of exec or protocol readiness. */
internal class GuestServiceLaunch(
    val launchId: LaunchId,
    private val started: Deferred<Boolean>,
    private val exit: Deferred<LaunchOutcome>,
) {
    val ended: Boolean get() = exit.isCompleted
    suspend fun awaitStarted(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { started.await() } == true
}

/**
 * Owns the single PRoot session: spawn, control socket, guest registry,
 * bounded stop, persistence and recovery.
 *
 * Concurrency model: one actor thread (`dispatcher` = IO.limitedParallelism(1))
 * owns every mutable field; a `Mutex` gate serializes public suspend calls.
 * The blocking socket reader runs on a plain IO coroutine and posts decoded
 * messages into a bounded channel consumed by the actor, so protocol handling
 * and session-state transitions never race.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RuntimeSupervisor internal constructor(
    private val context: Context,
    private val rootfs: RootfsManager,
    private val paths: RootfsPaths,
    private val prootPath: File,
    private val loaderPath: File,
    private val guestInitPath: File,
) {

    @Volatile private var sessionAccount: com.zkwz.spatialstudio.runtime.api.GuestAccount? = null
    fun account() = sessionAccount.takeIf { stateFlow.value == SessionState.RUNNING } ?: rootfs.currentAccount()

    /** Describe the APK payload without delaying D-Bus activation on extraction or daemon readiness. */
    internal fun guestAudioComponent(): GuestAudioComponent? {
        val files = try { context.assets.list("guest-audio") } catch (_: java.io.IOException) { return null }
        val revision = files?.singleOrNull()?.removeSuffix(".zip") ?: return null
        val guest = paths.rootfsDir(rootfs.installedVersion())
        return GuestAudioComponent(revision,
            useBundledClient = !File(guest, "usr/lib/pipewire-0.3/libpipewire-module-protocol-native.so").isFile)
    }

    /** Called inside the launcher's runtime-use lease, not inside the lifecycle actor. */
    internal suspend fun prepareAudioComponent(): GuestAudioComponent = withContext(Dispatchers.IO) {
        val component = guestAudioComponent() ?: throw java.io.IOException("missing audio component")
        prepareGuestAudio(context.assets, paths.runtime, component.revision)
        component
    }

    /** Private, per-observer executable; unlink after the worker connects, never overwrite a live ELF. */
    internal fun stageMprisObserver(): File {
        val binary = File.createTempFile("guest-mpris-", ".bin", context.cacheDir)
        try {
            context.assets.open("guest-tools/mpris").use { input -> binary.outputStream().use(input::copyTo) }
            check(binary.setExecutable(true, true))
            return binary
        } catch (failure: Throwable) {
            binary.delete()
            throw failure
        }
    }

    companion object {
        const val STATE_FILE_SCHEMA = 1
        const val SOCKET_NAME = "control.sock"
        const val STOP_TIMEOUT_MS = 10_000L
        const val FORCE_STOP_TIMEOUT_MS = 2_000L
        const val HELLO_TIMEOUT_MS = 5_000L
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val SESSION_OUTPUT_MAX_BYTES = 1L * 1024 * 1024

        /** Composition root builds instances; no static singleton is kept. */
        fun create(context: Context, rootfs: RootfsManager): RuntimeSupervisor {
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            return RuntimeSupervisor(
                context = context.applicationContext,
                rootfs = rootfs,
                paths = RootfsPaths(File(context.filesDir, "linux")),
                prootPath = File(nativeDir, "libspatial_proot.so"),
                loaderPath = File(nativeDir, "libspatial_proot_loader.so"),
                guestInitPath = File(nativeDir, "libspatial_guestinit.so"),
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val gate = Mutex()
    private val maintenance = SessionMaintenanceAccess()

    private val machine = SessionStateMachine(loadPersistedState())
    private val stateFlow = MutableStateFlow(machine.state)
    private val guestsFlow = MutableStateFlow<List<GuestProcess>>(emptyList())

    val state: StateFlow<SessionState> = stateFlow.asStateFlow()
    val guests: StateFlow<List<GuestProcess>> = guestsFlow.asStateFlow()
    val maintenanceState: StateFlow<SessionMaintenanceSnapshot> = maintenance.snapshot

    // ---- actor-confined mutable state (touched only on `dispatcher`) ------
    private var prootProc: Process? = null
    private var processWatchJob: Job? = null
    private var rootfsUse: AutoCloseable? = null
    private val foregroundUse = SessionForegroundUse(
        start = {
            checkNotNull(context.startForegroundService(android.content.Intent(context, RuntimeForegroundService::class.java)))
        },
        stop = { context.stopService(android.content.Intent(context, RuntimeForegroundService::class.java)); Unit },
    )

    internal fun tryAcquireProvisionUse(writesPackages: Boolean = false): AutoCloseable? {
        val operation = (if (writesPackages) maintenance.tryPackageProvision() else maintenance.tryUse())
            ?: return null
        val files = rootfs.tryAcquireUse()
        if (files == null) { operation.close(); return null }
        return AutoCloseable { try { files.close() } finally { operation.close() } }
    }

    /** Reserve before scheduling app-lifetime work; callers must close even if work never starts. */
    fun tryAcquireRuntimeUse(): AutoCloseable? = tryAcquireProvisionUse()

    /** Keep a multi-step preparation protected across coroutine suspensions and rootfs reads. */
    suspend fun <T : Any> withRuntimeUse(action: suspend () -> T): T? {
        val use = tryAcquireProvisionUse() ?: return null
        return use.use { action() }
    }

    /** Unknown liveness retains ownership; a failed kill is not permission to replace the tree. */
    private fun releaseRootfsIfExited(): SessionProcessObservation {
        val observed = observeSessionProcess(prootProc)
        if (observed == SessionProcessObservation.NO_PROCESS || observed == SessionProcessObservation.EXITED) {
            maintenance.sessionExited()
            rootfsUse?.close()
            rootfsUse = null
            foregroundUse.releaseIfExited(observed)
        }
        return observed
    }

    /** Does not send commands, kill, restart, or claim package/installation success. */
    suspend fun inspectMaintenance(): SessionProcessObservation = withContext(dispatcher) {
        releaseRootfsIfExited()
    }

    private var guestSocket: LocalSocket? = null
    private var guestOut: OutputStream? = null
    private var controlJob: Job? = null
    private var sessionId: String = ""

    internal suspend fun runningSessionIdentity(): String? = gate.withLock {
        withContext(dispatcher) { sessionId.takeIf { machine.state == SessionState.RUNNING } }
    }
    private var helloDeferred: CompletableDeferred<Unit>? = null

    /** Flag written from UI before start; read only at spawn time. */
    @Volatile
    private var noSeccomp: Boolean = false

    private data class PendingLaunch(
        val exit: CompletableDeferred<LaunchOutcome> = CompletableDeferred(),
        val started: CompletableDeferred<Boolean>? = null,
    )
    private val pending = ConcurrentHashMap<LaunchId, PendingLaunch>()
    private val processRegistry = GuestProcessRegistry()

    // ---- reader -> actor events -------------------------------------------
    private sealed interface ControlEvent {
        data class Connected(val sock: LocalSocket) : ControlEvent
        data class Msg(val msg: SessionCtlMessage) : ControlEvent
        data class ProtocolError(val detail: String) : ControlEvent
        data object Disconnected : ControlEvent
    }

    // ---- recovery ---------------------------------------------------------

    private fun loadPersistedState(): SessionState {
        val f = File(paths.runtime, "supervisor-state.json")
        if (!f.isFile) return SessionState.STOPPED
        return try {
            when (JSONObject(f.readText()).optString("state")) {
                SessionState.RUNNING.name -> SessionState.RUNNING
                SessionState.STOPPING.name -> SessionState.STOPPING
                SessionState.FAILED.name -> SessionState.FAILED
                SessionState.STARTING.name -> SessionState.STARTING
                else -> SessionState.STOPPED
            }
        } catch (e: Exception) {
            SessionState.STOPPED
        }
    }

    private fun persistState() {
        paths.runtime.mkdirs()
        val json = JSONObject()
            .put("schemaVersion", STATE_FILE_SCHEMA)
            .put("state", machine.state.name)
            .put("prootPid", prootProc?.let { if (runCatching { it.isAlive }.getOrDefault(true)) processPid(it) else 0 } ?: 0)
            .put("sessionId", sessionId)
        val tmp = File(paths.runtime, "supervisor-state.json.tmp")
        tmp.writeText(json.toString())
        try {
            Files.move(
                tmp.toPath(),
                File(paths.runtime, "supervisor-state.json").toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: Exception) {
        }
    }

    /**
     * FR-005/强停收敛: any pre-restart session is stale (pids do not survive
     * process death). Clean socket artifacts and converge to STOPPED.
     */
    suspend fun onAppStartRecovery() = withContext(dispatcher) { recoverStartupLocked() }

    private fun recoverStartupLocked() {
        if (machine.startupRecoveryComplete) return
        val stale = machine.recoverStartup(hasOwnedProcess = prootProc != null)
        if (stale != null) {
            cleanupSocketFile()
            StructuredLog.event(
                LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.SUPERVISOR_RECOVERY,
                result = "ok", errorCode = ErrorCode.SUPERVISOR_STALE_STATE_RECOVERED,
                fields = mapOf("prevState" to stale.name),
            )
        }
        stateFlow.value = machine.state
        persistState()
    }

    // ---- session lifecycle -------------------------------------------------

    fun setNoSeccomp(enabled: Boolean) {
        noSeccomp = enabled
    }

    suspend fun startSession(): Boolean {
        val operation = maintenance.tryUse() ?: return false
        return operation.use { startSessionWithUse() }
    }

    /** Provisioning reuses the single live session; state and liveness are checked under the actor gate. */
    internal suspend fun ensureProvisionSession(): Boolean {
        val operation = maintenance.tryUse() ?: return false
        return operation.use { startSessionWithUse(reuseRunning = true) }
    }

    private suspend fun startSessionWithUse(reuseRunning: Boolean = false): Boolean =
        StructuredLog.span(Component.RUNTIME_SUPERVISOR, Events.SESSION_START) {
            gate.withLock {
                val reuse = withContext(dispatcher) {
                    reuseRunning && machine.state == SessionState.RUNNING && guestOut != null &&
                        observeSessionProcess(prootProc) == SessionProcessObservation.RUNNING
                }
                if (reuse) return@withLock true
                val prepared = withContext(dispatcher) { prepareStartLocked() } ?: return@withLock false
                val helloOk = withTimeoutOrNull(HELLO_TIMEOUT_MS) { prepared.hello.await() } != null
                withContext(dispatcher) { finishStartLocked(helloOk) }
            }
        }

    private class StartHandshake {
        val hello = CompletableDeferred<Unit>()
    }

    /** State checks + PRoot spawn; runs on the actor thread. */
    private fun prepareStartLocked(): StartHandshake? {
        recoverStartupLocked()
        val oldProcessUnresolved = prootProc?.let { runCatching { it.isAlive }.getOrDefault(true) } ?: false
        if (!machine.onStartRequest(previousProcessAlive = oldProcessUnresolved)) {
            stateFlow.value = machine.state
            return null
        }
        stateFlow.value = machine.state

        releaseRootfsIfExited()
        rootfsUse = rootfs.tryAcquireUse()
        if (rootfsUse == null) {
            failSessionLocked(ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, "rootfs maintenance in progress")
            return null
        }
        val rootfsState = rootfs.currentState()
        if (rootfsState != RootfsState.READY) {
            failSessionLocked(ErrorCode.ROOTFS_ABSENT, "rootfs not ready: $rootfsState")
            return null
        }
        val rootfsDir = paths.rootfsDir(rootfs.installedVersion())
        if (!rootfsDir.isDirectory || !prootPath.isFile || !loaderPath.isFile) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "missing proot/loader/rootfs")
            return null
        }
        // guest-init re-stage: the rootfs install stages it once, but an app
        // update ships a newer lib; re-copy before every session start so the
        // in-guest binary always matches this APK's protocol version.
        val guestInit = File(rootfsDir, "sbin/guest-init")
        runCatching {
            guestInit.parentFile?.mkdirs()
            java.nio.file.Files.copy(
                guestInitPath.toPath(), guestInit.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            guestInit.setExecutable(true, false)
        }.onFailure {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "guest-init stage failed: ${it.message}")
            return null
        }
        sessionId = Ids.newSessionId().raw
        paths.runtime.mkdirs()
        File(paths.runtime, "tmp").mkdirs()
        File(paths.runtime, "devshm").mkdirs()
        File(paths.runtime, "sysfs-selinux").mkdirs()
        File(paths.runtime, "package.sock").delete()
        if (!cleanupStaleSessionBus(paths.runtime)) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "stale session bus cleanup failed")
            return null
        }
        if (!cleanupStalePipeWireRuntime(paths.runtime)) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "stale audio endpoint cleanup failed")
            return null
        }
        val audioFifo = File(paths.runtime, "audio.pcm")
        if (!audioFifo.exists()) {
            runCatching { android.system.Os.mkfifo(audioFifo.absolutePath, 438) }
        }
        paths.home.mkdirs()
        // PRoot --link2symlink backing store (host path). Must exist: if
        // PROOT_L2S_DIR is set but missing, guest link(2) fails instead of
        // falling back. Android SELinux denies file:{link} for both
        // untrusted_app and shell (device-validation-phase2 §15).
        val l2sDir = File(rootfsDir, ".l2s")
        if (!l2sDir.isDirectory && !l2sDir.mkdirs()) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "mkdir rootfs/.l2s failed")
            return null
        }
        // Identity defaults are refreshed every session start: idempotent,
        // and already-installed rootfs images pick them up without a reinstall.
        try {
            AndroidFilesystem.prepare(rootfsDir)
        } catch (_: Exception) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "cannot prepare Android filesystem entry")
            return null
        }
        try {
            rootfs.ensureFontEnvironment(rootfsDir)
            rootfs.ensureHostApplications(rootfsDir)
            rootfs.ensureIdentityDefaults(rootfsDir)
        } catch (failure: Exception) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "guest_environment_provision_failed:${failure.javaClass.simpleName}")
            return null
        }
        cleanupSocketFile()

        val handshake = StartHandshake()
        helloDeferred = handshake.hello
        try {
            foregroundUse.acquire()
        } catch (e: Exception) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "foreground_service_start_failed:${e.javaClass.simpleName}")
            return null
        }
        if (!spawnSession(rootfsDir)) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "proot spawn failed")
            return null
        }
        return handshake
    }

    /** Runs on the actor thread after the hello wait resolved. */
    private fun finishStartLocked(helloOk: Boolean): Boolean {
        if (!helloOk) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "hello timeout after ${HELLO_TIMEOUT_MS}ms")
            return false
        }
        if (machine.state != SessionState.STARTING) return false // failSession already ran
        machine.onSessionStarted()
        stateFlow.value = machine.state
        persistState()
        StructuredLog.event(
            LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
            result = "ok", fields = mapOf("state" to machine.state.name, "sessionId" to sessionId),
        )
        return true
    }

    private fun spawnSession(rootfsDir: File): Boolean {
        val runtimeDir = paths.runtime.absolutePath
        val homeDir = paths.home.absolutePath
        val account = checkNotNull(rootfs.currentAccount())
        sessionAccount = account

        // guest-init OWNS the FILESYSTEM control socket inside the guest
        // (PRoot binds the runtime dir, so the path is the same file we see
        // host-side). Android's LocalServerSocket cannot create filesystem
        // sockets, so the supervisor connects as a client instead.
        val sockPath = File(paths.runtime, SOCKET_NAME)
        sockPath.delete()

        val argv = listOf(
            prootPath.absolutePath,
            "-0",
            "-r", rootfsDir.absolutePath,
            "-b", "$runtimeDir:/run/spatialdesktop",
            "-b", "$homeDir:/home",
            // Separate host filesystem view, including public storage and mounted volumes.
            // This changes path visibility, never the real Android UID/DAC/SELinux rights.
            "-b", AndroidFilesystem.ROOT_BIND,
            // Baseline binds (proot-distro parity, Phase 2 task 4 "最小 bind"):
            // host /dev supplies pts/ptmx/kgsl-3d0/dma_heap/system plus
            // null/zero/urandom/random and /dev/fd -> /proc/self/fd
            // (device-validated symlink). /dev/dri is visible but
            // SELinux-denied on open - same as physical reality.
            "-b", "/dev",
            "-b", "/proc",
            // /sys is bound but unreadable for the app uid (SELinux); the
            // selinuxfs subtree is replaced by an empty app dir so guest
            // probes get ENOENT instead of EACCES (proot-distro parity).
            "-b", "/sys",
            // Host /dev/shm does not exist on this device; bind an app
            // runtime dir instead.
            "-b", "$runtimeDir/devshm:/dev/shm",
            "-b", "$runtimeDir/sysfs-selinux:/sys/fs/selinux",
            // link2symlink writes HOST-absolute targets
            // (/data/user/0/<pkg>/files/linux/<ver>/rootfs/.l2s/...).
            // Keep guest /data limited to this rootfs for link2symlink resolution.
            // The separate /mnt/android host view does not replace guest /data.
            "-b", "${rootfsDir.absolutePath}:${rootfsDir.absolutePath}",
            "-w", account.home,
            // Android SELinux neverallows hard links for the app uid.
            // termux/proot --link2symlink intercepts link(2) and rewrites it
            // to symlink + rootfs/.l2s backing files (proot-distro default).
            // Without this, pacman packages that ship hardlinked names
            // (gcc/binutils /usr/bin/gcc ↔ g++ ↔ c++ …) fail with
            // "cannot create ... Permission denied".
            "--link2symlink",
            "--kill-on-exit",
            "--sysvipc",
            "/sbin/guest-init",
            "/run/spatialdesktop/control.sock",
        )
        val env = mapOf(
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
            "PROOT_LOADER" to loaderPath.absolutePath,
            "PROOT_TMP_DIR" to File(paths.runtime, "tmp").absolutePath,
            // Host path: the tracer creates .l2s.* files here via host syscalls.
            "PROOT_L2S_DIR" to File(rootfsDir, ".l2s").absolutePath,
        ) + if (noSeccomp) mapOf("PROOT_NO_SECCOMP" to "1") else emptyMap()

        val pb = ProcessBuilder(argv).apply {
            directory(context.filesDir)
            environment().clear()
            environment().putAll(env)
            redirectErrorStream(true)
        }
        return try {
            val proc = pb.start()
            prootProc = proc
            StructuredLog.event(
                LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                result = "ok",
                fields = mapOf(
                    "state" to "starting", "prootPid" to processPid(proc).toString(),
                    "noSeccomp" to noSeccomp.toString(),
                    "link2symlink" to "true",
                    "androidFilesystem" to AndroidFilesystem.ROOT,
                    "allFilesAccess" to android.os.Environment.isExternalStorageManager().toString(),
                ),
            )
            drainSessionOutput(proc.inputStream)
            startControlLoop(proc)
            processWatchJob?.cancel()
            processWatchJob = scope.launch(dispatcher) {
                watchSessionProcess(proc) { exitCode ->
                    // A late exit from an older session must not affect its replacement.
                    if (prootProc === proc) {
                        releaseRootfsIfExited()
                        if (machine.state == SessionState.STARTING || machine.state == SessionState.RUNNING) {
                            failSessionLocked(ErrorCode.SESSION_START_FAILED, "PRoot process exited (exitCode=$exitCode)")
                        }
                    }
                }
            }
            true
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                result = "error", errorCode = ErrorCode.SESSION_START_FAILED,
                fields = mapOf("reason" to (e.message ?: e.javaClass.simpleName)),
            )
            false
        }
    }

    private fun drainSessionOutput(input: InputStream) {
        val logDir = File(paths.runtime, "session-output")
        logDir.mkdirs()
        scope.launch(Dispatchers.IO) {
            val buf = ByteArray(4096)
            var current = File(logDir, "session-output.log")
            var written = current.length()
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (written + n > SESSION_OUTPUT_MAX_BYTES) {
                        // rotate: shift .1 <- .0 <- current
                        File(logDir, "session-output.log.1").delete()
                        File(logDir, "session-output.log.0").renameTo(File(logDir, "session-output.log.1"))
                        current.renameTo(File(logDir, "session-output.log.0"))
                        current = File(logDir, "session-output.log")
                        written = 0
                    }
                    FileOutputStream(current, true).use { it.write(buf, 0, n) }
                    written += n
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startControlLoop(proc: Process) {
        val channel = Channel<ControlEvent>(64)
        controlJob = scope.launch(dispatcher) {
            for (event in channel) {
                val live = machine.state == SessionState.STARTING || machine.state == SessionState.RUNNING
                if (!live) {
                    if (event is ControlEvent.Connected) runCatching { event.sock.close() }
                    continue
                }
                when (event) {
                    is ControlEvent.Connected -> {
                        guestSocket = event.sock
                        guestOut = event.sock.outputStream
                    }
                    is ControlEvent.Msg -> handleMessageLocked(event.msg)
                    is ControlEvent.ProtocolError ->
                        sendErrLocked(ErrorCode.GUEST_INIT_PROTOCOL_ERROR.code, event.detail)
                    ControlEvent.Disconnected -> onGuestDisconnectedLocked()
                }
            }
        }
        // Blocking connect + read on a plain IO coroutine (never the actor).
        scope.launch(Dispatchers.IO) {
            val address = LocalSocketAddress(
                File(paths.runtime, SOCKET_NAME).absolutePath,
                LocalSocketAddress.Namespace.FILESYSTEM,
            )
            // guest-init binds after PRoot bootstrap; connect with retries
            var sock: LocalSocket? = null
            val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
            while (sock == null && System.currentTimeMillis() < deadline) {
                val s = LocalSocket()
                try {
                    s.connect(address)
                    sock = s
                } catch (_: Exception) {
                    s.close()
                    Thread.sleep(200)
                }
            }
            if (sock == null) {
                runCatching { channel.send(ControlEvent.Disconnected) }
                channel.close()
                return@launch
            }
            val s = sock
            try {
                channel.send(ControlEvent.Connected(s))
                val reader = s.inputStream
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val n = reader.read(chunk)
                    if (n < 0) break
                    for (i in 0 until n) {
                        val b = chunk[i]
                        if (b == '\n'.code.toByte()) {
                            val line = buffer.toString("UTF-8")
                            buffer.reset()
                            val msg = try {
                                SessionCtlCodec.decode(line)
                            } catch (e: Exception) {
                                channel.send(ControlEvent.ProtocolError(e.message ?: "decode failed"))
                                null
                            }
                            if (msg != null) channel.send(ControlEvent.Msg(msg))
                        } else {
                            buffer.write(b.toInt())
                        }
                    }
                    if (buffer.size() > SessionCtlCodec.MAX_LINE_BYTES) {
                        channel.send(ControlEvent.ProtocolError("line exceeds 64 KiB"))
                        buffer.reset()
                    }
                }
                channel.send(ControlEvent.Disconnected)
            } catch (_: Exception) {
                runCatching { channel.send(ControlEvent.Disconnected) }
            } finally {
                channel.close()
            }
        }
    }

    /** Actor thread: protocol handling with the strict handshake. */
    private fun handleMessageLocked(msg: SessionCtlMessage) {
        if (msg is SessionCtlMessage.Hello) {
            if (msg.v != SessionCtlCodec.PROTOCOL_VERSION) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                    result = "error", errorCode = ErrorCode.GUEST_INIT_VERSION_MISMATCH,
                    fields = mapOf("guestV" to msg.v.toString(), "hostV" to SessionCtlCodec.PROTOCOL_VERSION.toString()),
                )
                sendErrLocked(ErrorCode.GUEST_INIT_VERSION_MISMATCH.code, "protocol v${msg.v} != ${SessionCtlCodec.PROTOCOL_VERSION}")
                failSessionLocked(ErrorCode.GUEST_INIT_VERSION_MISMATCH, "guest-init version mismatch v=${msg.v}")
                return
            }
            val deferred = helloDeferred
            if (deferred != null && !deferred.isCompleted) {
                writeLineLocked(
                    guestOut!!,
                    SessionCtlCodec.encode(SessionCtlMessage.Ack(v = SessionCtlCodec.PROTOCOL_VERSION)),
                )
                StructuredLog.event(
                    LogLevel.INFO, Component.GUEST_INIT, Events.GUEST_INIT_READY,
                    result = "ok", fields = mapOf("guestInitVersion" to msg.version, "guestPid" to msg.pid.toString()),
                )
                deferred.complete(Unit)
            } else {
                sendErrLocked(ErrorCode.GUEST_INIT_PROTOCOL_ERROR.code, "duplicate hello")
            }
            return
        }

        if (msg.v != SessionCtlCodec.PROTOCOL_VERSION) {
            sendErrLocked(ErrorCode.GUEST_INIT_VERSION_MISMATCH.code, "message protocol version mismatch")
            return
        }
        val deferred = helloDeferred
        if (deferred == null || !deferred.isCompleted) {
            // strict handshake: nothing but hello is accepted before ack
            sendErrLocked(ErrorCode.GUEST_INIT_PROTOCOL_ERROR.code, "unexpected message before hello")
            return
        }

        when (msg) {
            is SessionCtlMessage.Started -> {
                val launchId = LaunchId(msg.id)
                when (val update = processRegistry.started(launchId, msg.pid)) {
                    GuestProcessRegistry.Update.APPLIED -> {
                        guestsFlow.value = processRegistry.snapshot()
                        pending[launchId]?.started?.let { started ->
                            started.complete(true)
                            StructuredLog.event(LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_SERVICE_START,
                                launchId = launchId.raw, result = "registered")
                        }
                    }
                    GuestProcessRegistry.Update.DUPLICATE -> Unit
                    else -> rejectProcessUpdateLocked("started", update)
                }
            }
            is SessionCtlMessage.Exit -> {
                val launchId = LaunchId(msg.id)
                val update = processRegistry.exited(launchId, msg.pid)
                // Unknown/duplicate terminals do not complete a different request or log success.
                if (update == GuestProcessRegistry.Update.UNKNOWN_LAUNCH) return
                if (update != GuestProcessRegistry.Update.APPLIED) {
                    rejectProcessUpdateLocked("exit", update)
                    return
                }
                guestsFlow.value = processRegistry.snapshot()
                val treeConfirmed = maintenance.commandExited(launchId, msg.treeExited)
                pending.remove(launchId)?.let { request ->
                    request.started?.complete(false)
                    request.exit.complete(
                        if (treeConfirmed) LaunchOutcome.Completed(msg) else LaunchOutcome.Failed(
                            ErrorCode.GUEST_CMD_LAUNCH_FAILED, "protected command tree exit unconfirmed",
                        ),
                    )
                }
                StructuredLog.event(
                    LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_EXIT,
                    result = if (treeConfirmed) "ok" else "unconfirmed", fields = mapOf(
                        "treeExited" to msg.treeExited.toString(),
                        "launchId" to msg.id, "guestPid" to msg.pid.toString(),
                        "exitCode" to (msg.exitCode?.toString() ?: ""), "signal" to (msg.signal?.toString() ?: ""),
                    ),
                )
            }
            is SessionCtlMessage.Event -> {
                val level = when (msg.level.lowercase()) {
                    "error" -> LogLevel.ERROR
                    "warn" -> LogLevel.WARN
                    "info" -> LogLevel.INFO
                    else -> LogLevel.DEBUG
                }
                StructuredLog.event(level, Component.GUEST_INIT, msg.event, fields = msg.fields)
            }
            is SessionCtlMessage.Err -> {
                StructuredLog.event(
                    LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                    result = "error", errorCode = ErrorCode.GUEST_INIT_PROTOCOL_ERROR,
                    fields = mapOf("code" to msg.code.toString(), "detail" to msg.detail),
                )
            }
            else -> {
                // Ack/Launch/Shutdown from the guest are never expected
            }
        }
    }

    private fun onGuestDisconnectedLocked() {
        if (machine.state == SessionState.STARTING || machine.state == SessionState.RUNNING) {
            failSessionLocked(ErrorCode.SESSION_START_FAILED, "guest control socket closed")
        }
    }

    /** Actor thread: central failure path for every start/session failure. */
    private fun failSessionLocked(errorCode: ErrorCode, reason: String) {
        if (machine.state != SessionState.STARTING && machine.state != SessionState.RUNNING && machine.state != SessionState.STOPPING) {
            return
        }
        if (!maintenance.hasProtectedCommands()) runCatching { prootProc?.destroyForcibly() }
        releaseRootfsIfExited()
        controlJob?.cancel()
        controlJob = null
        closeSocketLocked()
        machine.onFailure()
        stateFlow.value = machine.state
        StructuredLog.event(
            LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
            result = "error", errorCode = errorCode,
            fields = mapOf("state" to machine.state.name, "reason" to reason),
        )
        cleanupSocketFile()
        completeAllPendingAsSessionClosedLocked()
        persistState()
    }

    private fun completeAllPendingAsSessionClosedLocked() {
        pending.entries.forEach { (id, request) ->
            request.started?.complete(false)
            request.exit.complete(LaunchOutcome.SessionClosed(id))
        }
        pending.clear()
        processRegistry.clear()
        guestsFlow.value = emptyList()
    }

    private fun closeSocketLocked() {
        try {
            guestSocket?.close()
        } catch (_: Exception) {
        }
        guestSocket = null
        guestOut = null
    }

    private fun rejectProcessUpdateLocked(type: String, update: GuestProcessRegistry.Update) {
        val reason = "${type}_${update.name.lowercase()}"
        sendErrLocked(ErrorCode.GUEST_INIT_PROTOCOL_ERROR.code, reason)
        StructuredLog.event(
            LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
            result = "rejected", errorCode = ErrorCode.GUEST_INIT_PROTOCOL_ERROR,
            fields = mapOf("reason" to reason),
        )
    }

    private fun sendErrLocked(code: Int, detail: String) {
        val out = guestOut ?: return
        try {
            writeLineLocked(
                out,
                SessionCtlCodec.encode(SessionCtlMessage.Err(v = SessionCtlCodec.PROTOCOL_VERSION, code = code, detail = detail)),
            )
        } catch (_: IOException) {
        }
    }

    private fun writeLineLocked(out: OutputStream, line: String) {
        out.write((line + "\n").toByteArray(Charsets.UTF_8))
        out.flush()
    }

    // ---- commands ----------------------------------------------------------

    private sealed interface RegisterResult {
        data class Registered(val launchId: LaunchId, val request: PendingLaunch) : RegisterResult
        data object NotRunning : RegisterResult
        data class Failed(val failure: LaunchOutcome.Failed) : RegisterResult
    }

    suspend fun launchCommand(
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
        timeoutMs: Long = 60_000,
        uid: Int? = null,
        gid: Int? = null,
    ): LaunchOutcome = launchCommandWithPolicy(argv, env, timeoutMs, uid, gid, protectStop = false)

    internal suspend fun launchProvisionCommand(argv: List<String>, timeoutMs: Long): LaunchOutcome =
        launchCommandWithPolicy(argv, emptyMap(), timeoutMs, null, null, protectStop = true)

    /** Submit a service without waiting for Exit. The same pending entry owns its later terminal. */
    internal suspend fun launchService(
        argv: List<String>, env: Map<String, String>, uid: Int?, gid: Int?,
    ): GuestServiceLaunch? {
        val operation = maintenance.tryUse() ?: return null
        val registered = operation.use {
            gate.withLock {
                withContext(dispatcher) { registerLaunchLocked(argv, env, uid, gid, protectStop = false, observeStart = true) }
            }
        }
        return when (registered) {
            is RegisterResult.Registered -> GuestServiceLaunch(registered.launchId, checkNotNull(registered.request.started), registered.request.exit)
            else -> null
        }
    }

    private suspend fun launchCommandWithPolicy(
        argv: List<String>, env: Map<String, String>, timeoutMs: Long,
        uid: Int?, gid: Int?, protectStop: Boolean,
    ): LaunchOutcome {
        val operation = maintenance.tryUse() ?: return LaunchOutcome.NotRunning
        val registered = operation.use {
            gate.withLock {
                withContext(dispatcher) { registerLaunchLocked(argv, env, uid, gid, protectStop) }
            }
        }
        return when (registered) {
            is RegisterResult.Registered -> {
                StructuredLog.span(
                    Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                    launchId = registered.launchId.raw,
                    fields = mapOf("argv0" to argv.firstOrNull().orEmpty()),
                ) {
                    val awaited = withTimeoutOrNull(timeoutMs) { registered.request.exit.await() }
                    if (awaited == null) {
                        // The outcome is unknown: the timeout only means
                        // "stop waiting for the outcome", NOT "the launch is
                        // gone". The pending entry must survive so that
                        // stopLaunch can TERM/KILL the launch later (close
                        // escalation); the Exit message removes it.
                        LaunchOutcome.TimedOut(registered.launchId)
                    } else {
                        awaited
                    }
                }
            }
            is RegisterResult.NotRunning -> LaunchOutcome.NotRunning
            is RegisterResult.Failed -> registered.failure
        }
    }

    /** Actor thread: validate state, register pending, write Launch (throwing). */
    private fun registerLaunchLocked(
        argv: List<String>,
        env: Map<String, String>,
        uid: Int?,
        gid: Int?,
        protectStop: Boolean,
        observeStart: Boolean = false,
    ): RegisterResult {
        if (machine.state != SessionState.RUNNING) return RegisterResult.NotRunning
        require((uid == null) == (gid == null)) { "uid/gid must be paired" }
        val out = guestOut
            ?: return RegisterResult.Failed(
                LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "guest socket not connected"),
            )
        val launchId = Ids.newLaunchId()
        processRegistry.register(launchId, argv, retainOnWriteFailure = protectStop)
        val request = PendingLaunch(started = if (observeStart) CompletableDeferred() else null)
        pending[launchId] = request
        // A partial write is ambiguous too: retain protection until a validated Exit or session exit.
        if (protectStop) maintenance.protectCommand(launchId)
        val msg = SessionCtlMessage.Launch(
            v = SessionCtlCodec.PROTOCOL_VERSION, id = launchId.raw, argv = argv,
            env = env + if (uid == com.zkwz.spatialstudio.runtime.api.GuestAccount.USER_UID) checkNotNull(sessionAccount).environment else emptyMap(),
            uid = uid, gid = if (uid == com.zkwz.spatialstudio.runtime.api.GuestAccount.USER_UID) checkNotNull(sessionAccount).gid else gid, protectOnDisconnect = protectStop,
        )
        try {
            writeLineLocked(out, SessionCtlCodec.encode(msg))
        } catch (e: IOException) {
            pending.remove(launchId)
            processRegistry.writeFailed(launchId)
            return RegisterResult.Failed(
                LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "socket write failed: ${e.message}")
            )
        }
        StructuredLog.event(
            LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
            launchId = launchId.raw, result = "ok",
            fields = mapOf("argv0" to argv.firstOrNull().orEmpty()),
        )
        return RegisterResult.Registered(launchId, request)
    }

    /**
     * Per-launch escalation: sends `kill` (guest-side SIGTERM→2s→SIGKILL of
     * that launch's process group). Returns true only when the launch was
     * still RUNNING and the kill was written; the terminal `exit` completes
     * the pending deferred through the normal path.
     */
    suspend fun stopLaunch(launchId: LaunchId): Boolean = gate.withLock {
        withContext(dispatcher) {
            if (machine.state != SessionState.RUNNING) return@withContext false
            if (pending[launchId] == null) return@withContext false
            val out = guestOut ?: return@withContext false
            try {
                writeLineLocked(
                    out,
                    SessionCtlCodec.encode(SessionCtlMessage.Kill(v = SessionCtlCodec.PROTOCOL_VERSION, id = launchId.raw)),
                )
            } catch (e: IOException) {
                return@withContext false
            }
            true
        }
    }

    /** Stop a supervised service and wait for its actual Exit before reusing its resources. */
    internal suspend fun stopLaunchAndAwaitExit(launchId: LaunchId): Boolean {
        val exit = pending[launchId]?.exit ?: return true
        if (!stopLaunch(launchId) && !exit.isCompleted) return false
        return withTimeoutOrNull(STOP_TIMEOUT_MS) { exit.await() } is LaunchOutcome.Completed
    }

    suspend fun stopSession(
        finish: suspend (Boolean) -> Unit = {},
        canStop: suspend () -> Boolean = { true },
    ): Boolean {
        var permission: AutoCloseable? = null
        try {
            // Store the lease before dispatcher handoff: prompt cancellation may discard a result.
            withContext(dispatcher) {
                releaseRootfsIfExited()
                permission = maintenance.tryStop()
            }
            if (permission == null) return false
            return gate.withLock { withContext(dispatcher) {
                coordinatedSessionStop(canStop, { stopSessionLocked() }, finish)
            } }
        } finally {
            permission?.close()
        }
    }

    /** Actor thread: retain ownership until exit is actually observed; timed-out stops can retry. */
    private suspend fun stopSessionLocked(): Boolean {
        if (machine.state == SessionState.STOPPED) return true
        if (machine.state != SessionState.STOPPING && !machine.onStopRequest()) {
            stateFlow.value = machine.state
            return false
        }
        stateFlow.value = machine.state
        persistState()
        val out = guestOut
        if (out != null) {
            try {
                writeLineLocked(out, SessionCtlCodec.encode(SessionCtlMessage.Shutdown(v = SessionCtlCodec.PROTOCOL_VERSION)))
            } catch (_: IOException) {
            }
        }
        val proc = prootProc
        val stopped = if (proc == null) ProcessStopResult.EXITED else stopSessionProcess(
            proc, STOP_TIMEOUT_MS, FORCE_STOP_TIMEOUT_MS,
        ) {
            StructuredLog.event(
                LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                result = "error", errorCode = ErrorCode.SESSION_STOP_TIMEOUT,
                fields = mapOf("reason" to "destroyForcibly after ${STOP_TIMEOUT_MS}ms"),
            )
        }
        if (stopped != ProcessStopResult.EXITED && stopped != ProcessStopResult.FORCED) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                result = "error", errorCode = ErrorCode.SESSION_STOP_TIMEOUT,
                fields = mapOf("state" to machine.state.name, "reason" to "process_exit_unconfirmed", "outcome" to stopped.name),
            )
            // Do not clear the handle, guests or pending launches, and do not admit another session.
            persistState()
            return false
        }
        controlJob?.cancel()
        controlJob = null
        closeSocketLocked()
        processWatchJob?.cancel()
        processWatchJob = null
        prootProc = null
        releaseRootfsIfExited()
        helloDeferred = null
        machine.onStopped()
        stateFlow.value = machine.state
        cleanupSocketFile()
        completeAllPendingAsSessionClosedLocked()
        persistState()
        StructuredLog.event(
            LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
            result = "ok", fields = mapOf("state" to machine.state.name),
        )
        return true
    }

    internal val networkMonitor = GuestNetworkMonitor(context, paths.runtime)

    private fun cleanupSocketFile() {
        networkMonitor.stop()
        File(paths.runtime, SOCKET_NAME).delete()
    }
}

/** java.lang.Process.pid() via reflection: not all Android API levels expose it. */
private fun processPid(p: java.lang.Process): Int {
    return try {
        val m = java.lang.Process::class.java.getMethod("pid")
        m.invoke(p) as Int
    } catch (_: Exception) {
        -1
    }
}
