package com.zkwz.spatialstudio.supervisor

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.loseLinuxContainerForProbe
import com.zkwz.spatialstudio.windowhost.DebugLinuxWindowCapture
import kotlinx.coroutines.launch

/**
 * Debug-only ADB control plane. PICO OS 6.1 can indefinitely defer manifest
 * broadcasts (`mBroadcastConsumerDeferApply`), while an explicit Service is
 * delivered immediately. Release has neither this class nor its manifest entry.
 */
class RuntimeProbeService : Service() {
    companion object {
        const val ACTION_START_RUNTIME = "com.zkwz.spatialstudio.action.service.START_RUNTIME"
        const val ACTION_STOP_RUNTIME = "com.zkwz.spatialstudio.action.service.STOP_RUNTIME"
        const val ACTION_LAUNCH_TERMINAL = "com.zkwz.spatialstudio.action.service.LAUNCH_TERMINAL"
        const val ACTION_LAUNCH_SHM_PROBE = "com.zkwz.spatialstudio.action.service.LAUNCH_SHM_PROBE"
        const val ACTION_LAUNCH_ARGV = "com.zkwz.spatialstudio.action.service.LAUNCH_ARGV"
        const val ACTION_LAUNCH_ROOT_ARGV = "com.zkwz.spatialstudio.action.service.LAUNCH_ROOT_ARGV"
        const val ACTION_RESIZE_WINDOW = "com.zkwz.spatialstudio.action.service.RESIZE_WINDOW"
        const val ACTION_CAPTURE_WINDOW = "com.zkwz.spatialstudio.action.service.CAPTURE_WINDOW"
        const val ACTION_COMPOSITOR_START = "com.zkwz.spatialstudio.action.service.COMPOSITOR_START"
        const val ACTION_REQUEST_APPLICATION_CLOSE = "com.zkwz.spatialstudio.action.service.REQUEST_APPLICATION_CLOSE"
        const val ACTION_LOSE_WINDOW_CONTAINER = "com.zkwz.spatialstudio.action.service.LOSE_WINDOW_CONTAINER"
        const val ACTION_FORCE_STOP_APPLICATION = "com.zkwz.spatialstudio.action.service.FORCE_STOP_APPLICATION"
        const val ACTION_CLOSE_WINDOW = "com.zkwz.spatialstudio.action.service.CLOSE_WINDOW"
        const val ACTION_READBACK = "com.zkwz.spatialstudio.action.service.READBACK"
        const val ACTION_SET_MAX_WINDOWS = "com.zkwz.spatialstudio.action.service.SET_MAX_WINDOWS"
        const val ACTION_INPUT_INJECT = "com.zkwz.spatialstudio.action.service.INPUT_INJECT"
        const val ACTION_GPU_PROVISION = "com.zkwz.spatialstudio.action.service.GPU_PROVISION"
        const val ACTION_SELECT_MEDIA_LIBRARY = "com.zkwz.spatialstudio.action.service.SELECT_MEDIA_LIBRARY"
        const val ACTION_OPEN_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.service.OPEN_MEDIA_PLAYER"
        const val ACTION_CONTROL_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.service.CONTROL_MEDIA_PLAYER"
        const val ACTION_CAPTURE_MEDIA_FRAME = "com.zkwz.spatialstudio.action.service.CAPTURE_MEDIA_FRAME"
        const val ACTION_RECREATE_MEDIA_SURFACE = "com.zkwz.spatialstudio.action.service.RECREATE_MEDIA_SURFACE"
        const val ACTION_RESIZE_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.service.RESIZE_MEDIA_PLAYER"
        const val ACTION_CLOSE_MEDIA_PLAYER = "com.zkwz.spatialstudio.action.service.CLOSE_MEDIA_PLAYER"
        const val ACTION_PACKAGE_FAULT_GATE = "com.zkwz.spatialstudio.action.service.PACKAGE_FAULT_GATE"

        @Volatile
        private var lastMediaPlayerWindowId: WindowId? = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (applicationContext as SpatialApplication).graph
        when (intent?.action) {
            ACTION_START_RUNTIME -> graph.appScope.launch {
                graph.compositorHost.start()
                graph.supervisor.startSession()
                stopSelf(startId)
            }

            ACTION_STOP_RUNTIME -> graph.appScope.launch {
                graph.compositorHost.stop()
                graph.supervisor.stopSession()
                stopSelf(startId)
            }

            ACTION_GPU_PROVISION -> graph.appScope.launch {
                try { graph.provisioner.ensureGpuProvisioned() } finally { stopSelf(startId) }
            }

            ACTION_LAUNCH_TERMINAL -> graph.appScope.launch {
                graph.compositorHost.start()
                graph.supervisor.startSession()
                if (graph.provisioner.ensureProvisioned()) {
                    graph.launcher.launchTerminal()
                }
                stopSelf(startId)
            }

            ACTION_LAUNCH_SHM_PROBE -> graph.appScope.launch {
                graph.compositorHost.start()
                graph.supervisor.startSession()
                graph.provisioner.ensureTestClientStaged()
                val mode = intent.getStringExtra("mode") ?: "checker"
                graph.launcher.launchDiagnosticWaylandProbe(
                    listOf("/usr/local/bin/guest-shm-client", mode),
                )
                stopSelf(startId)
            }

            ACTION_LAUNCH_ARGV -> graph.appScope.launch {
                val argv = intent.getStringArrayExtra("argv")?.toList().orEmpty()
                if (argv.isNotEmpty()) {
                    graph.compositorHost.start()
                    graph.supervisor.startSession()
                    if (intent.getBooleanExtra("diagnostic", false)) {
                        graph.launcher.launchDiagnosticWaylandProbe(argv)
                    } else {
                        graph.launcher.launchApp(argv)
                    }
                }
                stopSelf(startId)
            }

            ACTION_LAUNCH_ROOT_ARGV -> graph.appScope.launch {
                graph.supervisor.startSession()
                val argv = intent.getStringArrayExtra("argv")?.toList().orEmpty()
                if (argv.isNotEmpty()) {
                    graph.supervisor.launchCommand(
                        argv = argv,
                        timeoutMs = intent.getLongExtra("timeout_ms", 3_000L)
                            .coerceIn(1_000L, 1_800_000L),
                    )
                }
                stopSelf(startId)
            }

            ACTION_PACKAGE_FAULT_GATE -> graph.appScope.launch {
                val scenario = intent.getStringExtra("scenario") ?: "stale_cancel"
                var readyStage = "runtime_session"
                val sessionReady = graph.supervisor.state.value == SessionState.RUNNING || graph.supervisor.startSession() ||
                    graph.supervisor.state.value == SessionState.RUNNING
                if (sessionReady) readyStage = "guest_provision"
                val provisionReady = sessionReady && graph.provisioner.ensureProvisioned()
                if (provisionReady) readyStage = "keyring"
                val keyringReady = provisionReady && graph.provisioner.ensureKeyringReady()
                if (keyringReady) readyStage = "package_service"
                val ready = keyringReady && graph.launcher.ensurePackageService()
                if (ready) readyStage = "ready"
                var staleCode = -1
                var cancelDeferred = true
                var terminalPhase = ""
                var terminalTxMatches = false
                if (ready && scenario == "external_lock") {
                    val locked = graph.packageClient.planRemove(listOf("git"))
                    staleCode = (locked as? PkgResult.Err)?.code?.code ?: 0
                } else if (ready) {
                    val stalePlan = graph.packageClient.planRemove(listOf("git"))
                    if (stalePlan is PkgResult.Ok) {
                        val stale = graph.packageClient.commit(
                            stalePlan.value.copy(generation = stalePlan.value.generation + 1),
                        )
                        staleCode = (stale as? PkgResult.Err)?.code?.code ?: 0
                    }
                    val cancelPlan = graph.packageClient.planRemove(listOf("git"))
                    if (cancelPlan is PkgResult.Ok) {
                        val cancel = graph.packageClient.cancel(cancelPlan.value.tx)
                        cancelDeferred = (cancel as? PkgResult.Ok)?.value ?: true
                        val terminal = graph.packageClient.getTx()
                        if (terminal is PkgResult.Ok) {
                            terminalPhase = terminal.value.phase
                            terminalTxMatches = terminal.value.tx == cancelPlan.value.tx
                        }
                    }
                }
                val passed = if (scenario == "external_lock") {
                    ready && staleCode == 7002
                } else {
                    ready && staleCode == 7003 && !cancelDeferred &&
                        terminalPhase == "Cancelled" && terminalTxMatches
                }
                StructuredLog.event(
                    if (passed) LogLevel.INFO else LogLevel.ERROR,
                    Component.RUNTIME_SUPERVISOR,
                    Events.PACKAGE_TRANSACTION_PROBE,
                    result = if (passed) "ok" else "error",
                    fields = mapOf(
                        "ready" to ready.toString(),
                        "readyStage" to readyStage,
                        "scenario" to scenario,
                        "staleCode" to staleCode.toString(),
                        "cancelDeferred" to cancelDeferred.toString(),
                        "terminalPhase" to terminalPhase,
                        "terminalTxMatches" to terminalTxMatches.toString(),
                    ),
                )
                stopSelf(startId)
            }

            ACTION_RESIZE_WINDOW -> {
                val windowId = intent.getStringExtra("window_id")
                val width = intent.getIntExtra("width", 0)
                val height = intent.getIntExtra("height", 0)
                Handler(Looper.getMainLooper()).post {
                    if (windowId != null && width > 0 && height > 0) {
                        graph.windowHost.resizeWindow(WindowId(windowId), width, height)
                    }
                    stopSelf(startId)
                }
            }

            ACTION_CAPTURE_WINDOW -> {
                val windowId = intent.getStringExtra("window_id")
                val requestId = intent.getStringExtra("request_id")
                Handler(Looper.getMainLooper()).post {
                    val started = if (windowId != null && requestId != null) {
                        DebugLinuxWindowCapture.capture(
                            applicationContext,
                            graph.windowHost,
                            WindowId(windowId),
                            requestId,
                        ) { stopSelf(startId) }
                    } else {
                        false
                    }
                    if (!started) stopSelf(startId)
                }
            }

            ACTION_COMPOSITOR_START -> postToMain(startId) {
                graph.compositorHost.start(graph.appScope)
            }

            ACTION_REQUEST_APPLICATION_CLOSE -> postToMain(startId) {
                RuntimeProbeMediaInput.windowId(intent.getStringExtra("window_id"), fallback = null)
                    ?.let(graph.compositorHost::requestApplicationClose)
            }

            ACTION_LOSE_WINDOW_CONTAINER -> postToMain(startId) {
                RuntimeProbeMediaInput.windowId(intent.getStringExtra("window_id"), fallback = null)
                    ?.let(graph.windowHost::loseLinuxContainerForProbe)
            }

            ACTION_FORCE_STOP_APPLICATION -> postToMain(startId) {
                RuntimeProbeMediaInput.windowId(intent.getStringExtra("window_id"), fallback = null)
                    ?.let(graph.compositorHost::forceStopApplication)
            }

            ACTION_CLOSE_WINDOW -> postToMain(startId) {
                RuntimeProbeMediaInput.windowId(
                    intent.getStringExtra("window_id"),
                    fallback = null,
                )?.let(graph.windowHost::closeWindow)
            }

            ACTION_READBACK -> postToMain(startId) {
                RuntimeProbeMediaInput.windowId(intent.getStringExtra("window_id"), fallback = null)
                    ?.let(graph.compositorHost::readback)
            }

            ACTION_SET_MAX_WINDOWS -> postToMain(startId) {
                com.zkwz.spatialstudio.compositor.CompositorNative.nativeSetMaxWindows(
                    intent.getIntExtra("max", 8).coerceIn(0, 32),
                )
            }

            ACTION_INPUT_INJECT -> postToMain(startId) {
                val id = RuntimeProbeMediaInput.windowId(intent.getStringExtra("window_id"), fallback = null)
                    ?: return@postToMain
                val x = intent.getFloatExtra("x", 0f)
                val y = intent.getFloatExtra("y", 0f)
                if (!x.isFinite() || !y.isFinite()) return@postToMain
                val kind = intent.getIntExtra("kind", 0)
                val button = intent.getIntExtra("button", 272)
                val now = android.os.SystemClock.uptimeMillis()
                with(graph.compositorHost) {
                    when (kind) {
                        0 -> onPointerMotion(id, x, y, now)
                        1 -> onPointerButton(id, button, true, now)
                        2 -> onPointerButton(id, button, false, now)
                        3 -> onPointerAxis(id, y, x, com.zkwz.spatialstudio.windowhost.PointerAxisSource.WHEEL, now)
                        4 -> intent.getIntExtra("scan_code", 0).takeIf { it in 1..255 }?.let {
                            onKey(id, it, intent.getBooleanExtra("pressed", false), now)
                        }
                    }
                    if (kind in 0..3) onPointerFrame(id, now)
                }
            }

            ACTION_OPEN_MEDIA_PLAYER -> postToMain(startId) {
                val mediaPath = RuntimeProbeMediaInput.mediaPath(
                    intent.getStringExtra("media_path"),
                ) ?: return@postToMain
                val title = RuntimeProbeMediaInput.title(
                    intent.getStringExtra("title"),
                    mediaPath,
                )
                val benchmark = intent.getStringExtra("benchmark_decode")?.let { raw ->
                    com.zkwz.spatialstudio.media.MediaBenchmarkDecode.entries.firstOrNull { it.name == raw }
                        ?: return@postToMain
                }
                lastMediaPlayerWindowId = graph.windowHost.openMediaPlayer(mediaPath, title, benchmark)
            }

            ACTION_SELECT_MEDIA_LIBRARY -> postToMain(startId) {
                val id = mediaWindowId(intent) ?: return@postToMain
                val path = RuntimeProbeMediaInput.mediaPath(intent.getStringExtra("media_path")) ?: return@postToMain
                graph.windowHost.selectMediaLibraryFileForDebug(id, path)
            }

            ACTION_CONTROL_MEDIA_PLAYER -> postToMain(startId) {
                val id = mediaWindowId(intent) ?: return@postToMain
                val command = RuntimeProbeMediaInput.command(
                    name = intent.getStringExtra("command"),
                    positionMs = intent.getLongExtra("position_ms", 0L),
                    volume = intent.getFloatExtra("volume", 1f),
                    speed = intent.getFloatExtra("speed", 1f),
                    quality = intent.getStringExtra("quality"),
                    trackId = intent.getIntExtra("track_id", -1),
                    subtitlePath = intent.getStringExtra("subtitle_path"),
                    decoder = intent.getStringExtra("decoder"),
                    audioDelayMs = intent.getLongExtra("audio_delay_ms", 0),
                    subtitlesEnabled = intent.getBooleanExtra("subtitles_enabled", true),
                ) ?: return@postToMain
                graph.windowHost.controlMediaPlayer(id, command)
                if (command == MediaCommand.Close && !intent.hasExtra("window_id")) {
                    lastMediaPlayerWindowId = null
                }
            }

            ACTION_CAPTURE_MEDIA_FRAME -> postToMain(startId) {
                val id = mediaWindowId(intent) ?: return@postToMain
                val requestId = RuntimeProbeMediaInput.requestId(
                    intent.getStringExtra("request_id"),
                ) ?: return@postToMain
                graph.windowHost.captureMediaFrame(id, requestId)
            }

            ACTION_RECREATE_MEDIA_SURFACE -> postToMain(startId) {
                val id = mediaWindowId(intent) ?: return@postToMain
                val requestId = RuntimeProbeMediaInput.requestId(
                    intent.getStringExtra("request_id"),
                ) ?: return@postToMain
                graph.windowHost.recreateMediaSurface(id, requestId)
            }

            ACTION_RESIZE_MEDIA_PLAYER -> postToMain(startId) {
                val id = mediaWindowId(intent) ?: return@postToMain
                val width = intent.getIntExtra("width", 0)
                val height = intent.getIntExtra("height", 0)
                if (width > 0 && height > 0) {
                    graph.windowHost.resizeMediaPlayer(id, width, height)
                }
            }

            ACTION_CLOSE_MEDIA_PLAYER -> postToMain(startId) {
                mediaWindowId(intent)?.let(graph.windowHost::closeWindow)
                if (!intent.hasExtra("window_id")) lastMediaPlayerWindowId = null
            }

            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun postToMain(startId: Int, action: () -> Unit) {
        Handler(Looper.getMainLooper()).post {
            try {
                action()
            } finally {
                stopSelf(startId)
            }
        }
    }

    private fun mediaWindowId(intent: Intent): WindowId? =
        RuntimeProbeMediaInput.windowId(
            intent.getStringExtra("window_id"),
            lastMediaPlayerWindowId,
        )
}
