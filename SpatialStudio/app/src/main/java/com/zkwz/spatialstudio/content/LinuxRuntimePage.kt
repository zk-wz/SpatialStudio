package com.zkwz.spatialstudio.content

import android.os.Build as AndroidBuild
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.benchmark.BenchmarkKitDeployer
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsManifest
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.supervisor.ProvisionState
import com.zkwz.spatialstudio.supervisor.SessionState
import com.zkwz.spatialstudio.windowhost.WindowContainerSpecs
import com.zkwz.spatialstudio.windowhost.WindowState
import kotlinx.coroutines.launch

private val CaptionColor = Color(0xFF3A3A3A)

enum class RuntimeSection { ROOTFS, SESSION, TERMINAL, MEDIA, BENCHMARK, DIAGNOSTICS, ADVANCED }

/** Section views share production services and Application-owned task results. */
@Composable
fun LinuxRuntimePage(graph: AppGraph, section: RuntimeSection = RuntimeSection.ROOTFS) {
    val context = LocalContext.current
    val rootfs = graph.rootfsManager
    val supervisor = graph.supervisor
    val snapshot by rootfs.snapshot.collectAsState()
    val installState = snapshot.state
    val installVersion = snapshot.version
    val progress = snapshot.progress
    val sessionState by supervisor.state.collectAsState()
    val guests by supervisor.guests.collectAsState()
    val scanState by graph.tools.videos.snapshot.collectAsState()
    val benchmarkState by graph.tools.benchmark.snapshot.collectAsState()
    val mediaItems = scanState.value.orEmpty()
    val mediaStatus = when {
        scanState.running -> "正在扫描…"
        scanState.failed -> "扫描失败，请重试"
        scanState.value == null -> ""
        mediaItems.isEmpty() -> "未找到视频"
        else -> "找到 ${mediaItems.size} 个视频"
    }
    val benchmarkStatus = when {
        benchmarkState.running -> "正在部署…"
        benchmarkState.failed -> "部署失败，请重试"
        else -> benchmarkState.value.orEmpty()
    }
    var openMediaError by remember { mutableStateOf<String?>(null) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        when (section) {
            RuntimeSection.ROOTFS -> {
                Text("Linux 运行时", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))

                Text("rootfs 状态：${installState.name}", fontSize = 16.sp)
                if (installVersion.isNotEmpty()) {
                    Text("版本：$installVersion", fontSize = 14.sp, color = CaptionColor)
                }
                val p = progress
                if (p != null) {
                    Text(
                        "安装中 ${(p.fraction * 100).toInt()}% （${p.bytesWritten / (1024 * 1024)} / ${p.totalBytes / (1024 * 1024)} MiB）",
                        fontSize = 14.sp,
                    )
                    Text(p.currentEntry, fontSize = 12.sp, color = CaptionColor)
                }

                Spacer(Modifier.height(12.dp))
                when (installState) {
                    RootfsState.ABSENT, RootfsState.FAILED -> Row {
                        Button(onClick = {
                            graph.appScope.launch {
                                val outcome = installRootfsFromAsset(graph.rootfsManager, context)
                                if (outcome != null && !outcome.ok) {
                                    StructuredLog.event(
                                        LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                                        result = "error", errorCode = outcome.errorCode,
                                        fields = mapOf("detail" to (outcome.detail ?: "")),
                                    )
                                }
                            }
                        }) { Text(if (installState == RootfsState.FAILED) "重试安装" else "安装 rootfs") }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = { rootfs.cancelInstall() }) { Text("取消") }
                    }
                    RootfsState.INSTALLING -> {
                        Button(onClick = { rootfs.cancelInstall() }) { Text("取消安装") }
                    }
                    RootfsState.READY -> {
                        Button(onClick = {
                            graph.appScope.launch { installRootfsFromAsset(graph.rootfsManager, context) }
                        }) { Text("重新安装 rootfs") }
                    }
                }

            }
            RuntimeSection.SESSION -> {
                Text("PRoot 会话：${sessionState.name}", fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Row {
                    val startable = sessionState == SessionState.STOPPED || sessionState == SessionState.FAILED
                    if (startable) {
                        Button(onClick = { graph.appScope.launch { supervisor.startSession() } }) { Text("启动会话") }
                    } else if (sessionState == SessionState.RUNNING || sessionState == SessionState.STARTING || sessionState == SessionState.STOPPING) {
                        Button(onClick = { graph.appScope.launch { supervisor.stopSession() } }) { Text("停止会话") }
                    }
                }
                if (guests.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("运行中的 guest 进程", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    for (g in guests) {
                        Text("${g.launchId.raw} · pid ${g.guestPid} · ${g.argv.firstOrNull() ?: ""}", fontSize = 12.sp)
                    }
                }

            }
            RuntimeSection.TERMINAL -> {
                Text("终端", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                val provisionState = graph.provisioner.state
                val windowCount = graph.windowHost.registry.windows.collectAsState().value.size
                when (provisionState) {
                    is ProvisionState.Running -> Text("正在检查离线终端预装…", fontSize = 14.sp)
                    is ProvisionState.Failed -> Row {
                        Button(onClick = { graph.appScope.launch { graph.provisioner.ensureProvisioned() } }) {
                            Text("重试配置")
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("配置失败", fontSize = 14.sp, color = CaptionColor)
                    }
                    else -> {}
                }
                Button(
                    enabled = provisionState != ProvisionState.Running,
                    onClick = {
                        graph.appScope.launch {
                            graph.compositorHost.start()
                            graph.supervisor.startSession()
                            if (graph.provisioner.ensureProvisioned()) {
                                graph.provisioner.ensureKeyringReady()
                                graph.launcher.launchTerminal()
                                graph.provisioner.ensureGpuProvisioned()
                            }
                        }
                    },
                ) { Text("启动终端") }
                if (windowCount > 0) {
                    Text("Linux 窗口数：$windowCount", fontSize = 12.sp, color = CaptionColor)
                }

            }
            RuntimeSection.MEDIA -> {
                Text("视频播放器", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "扫描 Linux 文件夹中的 MP4/MKV/WebM/MOV，在独立窗口播放。",
                    fontSize = 12.sp,
                    color = CaptionColor,
                )
                Spacer(Modifier.height(8.dp))
                Button(enabled = !scanState.running, onClick = { graph.tools.videos.start() }) { Text("扫描视频") }
                if (mediaStatus.isNotEmpty()) {
                    Text(mediaStatus, fontSize = 12.sp, color = CaptionColor)
                }
                openMediaError?.let { Text(it, fontSize = 12.sp, color = CaptionColor) }
                for (item in mediaItems.take(30)) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(item.displayName, fontSize = 14.sp)
                            Text("${item.sizeBytes / (1024 * 1024)} MiB", fontSize = 11.sp, color = CaptionColor)
                        }
                        Button(onClick = {
                            runCatching {
                                graph.windowHost.openMediaPlayer(item.appFilesRelativePath, item.displayName)
                            }.onFailure {
                                openMediaError = "打开失败，请检查文件是否仍然可用"
                            }
                        }) { Text("播放视频") }
                    }
                }

            }
            RuntimeSection.BENCHMARK -> {
                Text("性能基线", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "部署计算、内存、I/O、图形和持续负载测试。已有 results 与缓存不会被覆盖；默认 root 密码为 root。",
                    fontSize = 12.sp,
                    color = CaptionColor,
                )
                Spacer(Modifier.height(8.dp))
                Button(enabled = !benchmarkState.running, onClick = { graph.tools.benchmark.start() }) { Text("部署性能基线") }
                if (benchmarkStatus.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(benchmarkStatus, fontSize = 12.sp, color = CaptionColor)
                } else {
                    Text(
                        "部署后命令：${BenchmarkKitDeployer.INSTALL_COMMAND}",
                        fontSize = 12.sp,
                        color = CaptionColor,
                    )
                }

            }
            RuntimeSection.DIAGNOSTICS -> DiagnosticsPage(graph, advanced = false)
            RuntimeSection.ADVANCED -> DiagnosticsPage(graph, advanced = true)
        }
    }
}

private suspend fun installRootfsFromAsset(
    rootfs: com.zkwz.spatialstudio.rootfs.RootfsManager,
    context: android.content.Context,
): com.zkwz.spatialstudio.rootfs.InstallOutcome? {
    val manifest = try {
        val json = context.assets.open("rootfs/rootfs-manifest.json")
            .bufferedReader().use { it.readText() }
        RootfsManifest.parse(json)
    } catch (e: Exception) {
        StructuredLog.event(
            LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
            result = "error", errorCode = ErrorCode.ROOTFS_MANIFEST_INVALID,
            fields = mapOf("detail" to "rootfs not bundled or manifest invalid: ${e.message}"),
        )
        return null
    }
    return rootfs.install(manifest, force = true)
}

@Composable
private fun DiagnosticsPage(graph: AppGraph, advanced: Boolean) {
    val exportState by graph.tools.diagnostics.snapshot.collectAsState()
    val host = graph.windowHost
    val windows by host.registry.windows.collectAsState()

    Column {
        if (!advanced) {
        Text("诊断", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("设备：${AndroidBuild.MODEL} · API ${AndroidBuild.VERSION.SDK_INT}", fontSize = 14.sp)
        Text("版本：${BuildConfig.VERSION_NAME} · BOM ${BuildConfig.PICO_BOM_VERSION}", fontSize = 14.sp)
        Text("ABI：${AndroidBuild.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}", fontSize = 14.sp)

        Text("诊断包包含应用与设备信息、窗口状态和脱敏日志；不包含 Linux home 中的文档。", fontSize = 14.sp)
        Button(enabled = !exportState.running, onClick = { graph.tools.diagnostics.start() }) { Text("导出诊断包至下载目录") }
        Text(when {
            exportState.running -> "正在导出…"
            exportState.failed -> "导出失败，请重试"
            else -> exportState.value.orEmpty()
        }, fontSize = 14.sp)
        } else {
        Spacer(Modifier.height(8.dp))
        Text("窗口列表", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        val active = windows.values.filter { it.state != WindowState.CLOSED }
        if (active.isEmpty()) {
            Text("（空）", fontSize = 14.sp, color = CaptionColor)
        } else {
            for (r in active.sortedBy { it.windowId.raw }) {
                Text(
                    "${r.containerName} · ${r.windowId.raw} · ${r.state.name} · ${r.expectedPx}",
                    fontSize = 12.sp,
                )
            }
        }

        if (BuildConfig.DEBUG) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                runCatching { host.openLinuxWindow() }
            }) { Text("打开测试 Linux 窗口") }

            val linuxWindows = active.filter {
                it.containerName == WindowContainerSpecs.LINUX_WINDOW.containerName
            }
            if (linuxWindows.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    linuxWindows.forEach { runCatching { host.closeWindow(it.windowId) } }
                }) { Text("关闭列出的 Linux 窗口") }
            }
        }
        }
    }
}
