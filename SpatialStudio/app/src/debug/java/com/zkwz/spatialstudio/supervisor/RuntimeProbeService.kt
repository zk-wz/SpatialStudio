package com.zkwz.spatialstudio.supervisor

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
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
        const val ACTION_LAUNCH_TERMINAL = "com.zkwz.spatialstudio.action.service.LAUNCH_TERMINAL"
        const val ACTION_LAUNCH_SHM_PROBE = "com.zkwz.spatialstudio.action.service.LAUNCH_SHM_PROBE"
        const val ACTION_LAUNCH_ARGV = "com.zkwz.spatialstudio.action.service.LAUNCH_ARGV"
        const val ACTION_LAUNCH_ROOT_ARGV = "com.zkwz.spatialstudio.action.service.LAUNCH_ROOT_ARGV"
        const val ACTION_RESIZE_WINDOW = "com.zkwz.spatialstudio.action.service.RESIZE_WINDOW"
        const val ACTION_CAPTURE_WINDOW = "com.zkwz.spatialstudio.action.service.CAPTURE_WINDOW"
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
                    graph.launcher.launchApp(argv)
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

            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }
}
