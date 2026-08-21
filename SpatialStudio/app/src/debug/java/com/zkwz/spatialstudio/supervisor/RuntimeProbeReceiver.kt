package com.zkwz.spatialstudio.supervisor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.rootfs.RootfsManifest
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug-only probe receiver: smoke.ps1 drives Phase 2 flows over broadcast.
 * Lives in the debug source set, so release builds never contain this class
 * or its manifest entry (physical isolation, not a runtime guard).
 */
class RuntimeProbeReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PROOT_VERSION = "com.zkwz.spatialstudio.action.PROOT_VERSION"
        const val ACTION_INSTALL_ROOTFS = "com.zkwz.spatialstudio.action.INSTALL_ROOTFS"
        const val ACTION_REINSTALL_ROOTFS = "com.zkwz.spatialstudio.action.REINSTALL_ROOTFS"
        const val ACTION_START_SESSION = "com.zkwz.spatialstudio.action.START_SESSION"
        const val ACTION_RUN_CMD = "com.zkwz.spatialstudio.action.RUN_CMD"
        const val ACTION_STOP_SESSION = "com.zkwz.spatialstudio.action.STOP_SESSION"
        const val ACTION_COMPOSITOR_START = "com.zkwz.spatialstudio.action.COMPOSITOR_START"
        const val ACTION_COMPOSITOR_STOP = "com.zkwz.spatialstudio.action.COMPOSITOR_STOP"
        const val ACTION_INPUT_PROBE = "com.zkwz.spatialstudio.action.INPUT_PROBE"
        const val ACTION_READBACK = "com.zkwz.spatialstudio.action.READBACK"
        const val ACTION_CLOSE_WINDOW = "com.zkwz.spatialstudio.action.CLOSE_WINDOW"
        const val ACTION_PROVISION = "com.zkwz.spatialstudio.action.PROVISION"
        const val ACTION_STAGE_CLIENT = "com.zkwz.spatialstudio.action.STAGE_CLIENT"
        const val ACTION_LAUNCH_TERMINAL = "com.zkwz.spatialstudio.action.LAUNCH_TERMINAL"
        const val ACTION_GPU_PROVISION = "com.zkwz.spatialstudio.action.GPU_PROVISION"
        const val ACTION_GPU_PROBE = "com.zkwz.spatialstudio.action.GPU_PROBE"
        const val ACTION_REAL_APP = "com.zkwz.spatialstudio.action.REAL_APP"
        const val ACTION_HOST_VK_PROBE = "com.zkwz.spatialstudio.action.HOST_VK_PROBE"
        const val ACTION_SET_MAX_WINDOWS = "com.zkwz.spatialstudio.action.SET_MAX_WINDOWS"
        const val ACTION_DUMP_TOPOLOGY = "com.zkwz.spatialstudio.action.DUMP_TOPOLOGY"
        const val ACTION_SET_VISIBILITY = "com.zkwz.spatialstudio.action.SET_VISIBILITY"
        const val ACTION_UNPIN_VISIBILITY = "com.zkwz.spatialstudio.action.UNPIN_VISIBILITY"
    }

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
            CoroutineExceptionHandler { _, t ->
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                    result = "error", fields = mapOf("detail" to "probe exception: ${t.message}"),
                )
            },
    )

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SpatialApplication ?: return
        val graph = app.graph
        when (intent.action) {
            ACTION_PROOT_VERSION -> scope.launch { probeProotVersion(app) }
            ACTION_INSTALL_ROOTFS -> scope.launch { installRootfs(graph, app, force = false) }
            ACTION_REINSTALL_ROOTFS -> scope.launch { installRootfs(graph, app, force = true) }
            ACTION_START_SESSION -> scope.launch {
                val ok = graph.supervisor.startSession()
                StructuredLog.event(
                    LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.SESSION_STATE,
                    result = if (ok) "ok" else "error",
                    fields = mapOf("state" to graph.supervisor.state.value.name),
                )
            }
            ACTION_RUN_CMD -> {
                val cmd = intent.getStringExtra("cmd") ?: return
                val user = intent.getStringExtra("user")
                scope.launch {
                    val argv = listOf("/usr/bin/bash", "-c", cmd)
                    // `--es user spatialdesktop` drops the launch to uid/gid
                    // 1000 (smoke identity assertions); default stays root.
                    val outcome = if (user == "spatialdesktop") {
                        graph.supervisor.launchCommand(argv, uid = 1000, gid = 1000)
                    } else {
                        graph.supervisor.launchCommand(argv)
                    }
                    StructuredLog.event(
                        LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_EXIT,
                        result = "ok",
                        fields = mapOf("launchOutcome" to outcome.javaClass.simpleName),
                    )
                }
            }
            ACTION_STOP_SESSION -> scope.launch { graph.supervisor.stopSession() }
            ACTION_COMPOSITOR_START -> {
                val appScope = kotlinx.coroutines.CoroutineScope(
                    SupervisorJob() + Dispatchers.IO,
                )
                graph.compositorHost.start(appScope)
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.COMPOSITOR_START,
                    result = "requested",
                )
            }
            ACTION_COMPOSITOR_STOP -> graph.compositorHost.stop()
            ACTION_INPUT_PROBE -> {
                // opens the placeholder linux window so the smoke driver can
                // fire adb input events and assert their delivery (JSONL).
                // PICO container calls must run on the main thread.
                scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    val id = graph.windowHost.openLinuxWindow()
                    StructuredLog.event(
                        LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_OPEN_REQUEST,
                        windowId = id.raw, result = "ok",
                        fields = mapOf("probe" to "input"),
                    )
                }
            }
            ACTION_CLOSE_WINDOW -> {
                val wid = intent.getStringExtra("window_id") ?: return
                graph.windowHost.closeWindow(com.zkwz.spatialstudio.runtime.api.WindowId(wid))
            }
            ACTION_READBACK -> {
                val wid = intent.getStringExtra("window_id") ?: return
                graph.compositorHost.readback(com.zkwz.spatialstudio.runtime.api.WindowId(wid))
            }
            ACTION_PROVISION -> scope.launch { graph.provisioner.ensureProvisioned() }
            ACTION_STAGE_CLIENT -> scope.launch { graph.provisioner.ensureTestClientStaged() }
            ACTION_LAUNCH_TERMINAL -> scope.launch { graph.launcher.launchTerminal() }
            ACTION_GPU_PROVISION -> scope.launch { graph.provisioner.ensureGpuProvisioned() }
            ACTION_GPU_PROBE -> {
                val probe = intent.getStringExtra("probe") ?: return
                val mode = intent.getStringExtra("mode") ?: "solid"
                val color = intent.getStringExtra("color")
                scope.launch {
                    graph.provisioner.ensureGpuProbesStaged()
                    graph.launcher.launchGpuProbe(probe, mode, color)
                }
            }
            ACTION_REAL_APP -> {
                val app = intent.getStringExtra("app") ?: return
                scope.launch { graph.launcher.launchRealApp(app) }
            }
            ACTION_HOST_VK_PROBE -> scope.launch { runHostVkProbe(app) }
            ACTION_SET_MAX_WINDOWS -> {
                val max = intent.getIntExtra("max", 8)
                com.zkwz.spatialstudio.compositor.CompositorNative.nativeSetMaxWindows(max)
            }
            ACTION_DUMP_TOPOLOGY -> {
                graph.compositorHost.dumpTopology()
            }
            ACTION_SET_VISIBILITY -> {
                // smoke: pin the visibility tier (0 hidden / 1 visible /
                // 2 focused) so the PICO container-state observer does not
                // immediately override it
                val wid = intent.getStringExtra("window_id") ?: return
                val level = intent.getIntExtra("level", 1)
                com.zkwz.spatialstudio.compositor.CompositorNative.nativePinVisibility(wid, level)
            }
            ACTION_UNPIN_VISIBILITY -> {
                val wid = intent.getStringExtra("window_id") ?: return
                com.zkwz.spatialstudio.compositor.CompositorNative.nativeUnpinVisibility(wid)
            }
        }
    }

    /**
     * Phase 4.1: one-shot host Vulkan dma-buf import probe. Writes the full
     * JSON report next to gpu-capability.json and emits the key facts into
     * the Kotlin JSONL (INFO, smoke-assertable).
     */
    private fun runHostVkProbe(app: Context) {
        val report = try {
            com.zkwz.spatialstudio.NativeBridge.nativeHostVkProbe()
        } catch (t: Throwable) {
            StructuredLog.event(
                LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.HOST_VK_PROBE,
                result = "error",
                fields = mapOf("detail" to (t.message ?: t.javaClass.simpleName)),
            )
            return
        }
        try {
            val out = File(File(app.filesDir, "linux/runtime"), "host-vk-probe.json")
            out.writeText(report)
        } catch (_: Exception) {
            // report still lands in the JSONL event below
        }
        StructuredLog.event(
            LogLevel.INFO, Component.NATIVE_BRIDGE, Events.HOST_VK_PROBE,
            result = "ok", fields = mapOf("report" to report.take(2048)),
        )
    }

    private fun probeProotVersion(app: Context) {
        val proot = File(app.applicationInfo.nativeLibraryDir, "libspatial_proot.so")
        if (!proot.isFile) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.PROOT_ACCELERATOR,
                result = "error", fields = mapOf("detail" to "proot binary missing"),
            )
            return
        }
        try {
            val proc = ProcessBuilder(proot.absolutePath, "--version")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            StructuredLog.event(
                LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.PROOT_ACCELERATOR,
                result = "ok", fields = mapOf("banner" to output.trim().replace('\n', '|')),
            )
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.PROOT_ACCELERATOR,
                result = "error", fields = mapOf("detail" to (e.message ?: e.javaClass.simpleName)),
            )
        }
    }

    private suspend fun installRootfs(graph: com.zkwz.spatialstudio.platform.AppGraph, app: Context, force: Boolean) {
        val manager = graph.rootfsManager
        if (!force && manager.currentState() == RootfsState.READY) {
            StructuredLog.event(
                LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "ok", fields = mapOf("state" to "READY", "reason" to "already installed"),
            )
            return
        }
        val manifest = try {
            val json = app.assets.open("rootfs/rootfs-manifest.json")
                .bufferedReader().use { it.readText() }
            RootfsManifest.parse(json)
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.ROOTFS_MANIFEST_INVALID,
                fields = mapOf("detail" to (e.message ?: e.javaClass.simpleName)),
            )
            return
        }
        manager.install(manifest, force = force)
    }
}
