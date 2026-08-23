package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.catalog.AppEntry
import com.zkwz.spatialstudio.catalog.AppSource
import com.zkwz.spatialstudio.catalog.BackendPolicy
import com.zkwz.spatialstudio.catalog.ChromiumLaunch
import com.zkwz.spatialstudio.catalog.ValidationStatus
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.benchmark.BenchmarkKitDeployer
import com.zkwz.spatialstudio.diag.DiagnosticExport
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
import com.zkwz.spatialstudio.media.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import android.os.Build as AndroidBuild

private enum class AppView { INSTALLED, DISCOVER, RUNNING, LINUX, UPDATE }

/** Secondary text. [Color.Gray] (~#888) washes out on the frosted main window. */
private val CaptionColor = Color(0xFF3A3A3A)

/** App center: installed/discover/running/linux-runtime/diagnostics views. */
@Composable
fun AppCenter(graph: AppGraph) {
    PicoTheme {
        var selected by remember { mutableStateOf(AppView.INSTALLED) }

        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text(
                "Spatial Studio 应用中心",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            AppCenterTabs(selected) { selected = it }
            Spacer(Modifier.height(16.dp))

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                when (selected) {
                    AppView.INSTALLED -> InstalledView(graph)
                    AppView.DISCOVER -> DiscoverView(graph)
                    AppView.RUNNING -> RunningView(graph)
                    AppView.LINUX -> LinuxRuntimePage(graph)
                    AppView.UPDATE -> UpdatesView(graph)
                }
            }
        }
    }
}

@Composable
private fun AppCenterTabs(selected: AppView, onSelect: (AppView) -> Unit) {
    val spaced = Modifier.fillMaxWidth()
    Column(spaced) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabButton("已安装", selected == AppView.INSTALLED) { onSelect(AppView.INSTALLED) }
            TabButton("发现", selected == AppView.DISCOVER) { onSelect(AppView.DISCOVER) }
            TabButton("运行中", selected == AppView.RUNNING) { onSelect(AppView.RUNNING) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabButton("Linux 运行时", selected == AppView.LINUX) { onSelect(AppView.LINUX) }
            TabButton("更新与管理", selected == AppView.UPDATE) { onSelect(AppView.UPDATE) }
        }
    }
}

@Composable
private fun TabButton(label: String, active: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick) {
        Text(if (active) "> $label" else label)
    }
}



@Composable
private fun InstalledView(graph: AppGraph) {
    val snap = remember { graph.catalog.refresh() }
    Column {
        Text("已安装", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (snap.installed.isEmpty()) {
            Text("还没有可启动的应用。先安装 rootfs。", fontSize = 16.sp, color = CaptionColor)
        } else {
            for (e in snap.installed) {
                AppCard(graph, e, showInstall = false)
            }
        }
    }
}

@Composable
private fun DiscoverView(graph: AppGraph) {
    var plan by remember { mutableStateOf<PkgPlan?>(null) }
    var status by remember { mutableStateOf("") }
    val snap = remember { graph.catalog.refresh() }
    Column {
        Text("发现", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("精选 Wayland GUI。AUR 不进商店，请在终端使用 yay。", fontSize = 12.sp, color = CaptionColor)
        Spacer(Modifier.height(8.dp))
        if (snap.discover.isEmpty()) {
            Text("精选目录已全部安装，或尚未刷新。", fontSize = 16.sp, color = CaptionColor)
        } else {
            for (e in snap.discover) {
                AppCard(graph, e, showInstall = true, onInstall = {
                    graph.appScope.launch {
                        status = "解析依赖…"
                        graph.supervisor.startSession()
                        graph.provisioner.ensureKeyringReady()
                        graph.launcher.ensureSidecars()
                        val pkg = e.packageName
                        if (pkg.isNullOrBlank()) {
                            status = "没有关联包名"
                            return@launch
                        }
                        when (val r = graph.packageClient.planInstall(listOf(pkg))) {
                            is PkgResult.Ok -> {
                                plan = r.value
                                status = ""
                            }
                            is PkgResult.Err -> status = "计划失败 ${r.code.code}: ${r.detail}"
                        }
                    }
                })
            }
        }
        if (status.isNotEmpty()) {
            Text(status, fontSize = 14.sp, color = CaptionColor)
        }
        plan?.let { p ->
            Spacer(Modifier.height(12.dp))
            Text("安装计划", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("新增 ${p.adds.size} · 升级 ${p.upgrades.size} · 删除 ${p.removes.size}", fontSize = 14.sp)
            Text("下载 ${p.downloadBytes / (1024 * 1024)} MiB · 安装 ${p.installBytes / (1024 * 1024)} MiB", fontSize = 12.sp, color = CaptionColor)
            Row {
                Button(onClick = {
                    graph.appScope.launch {
                        status = "提交中…"
                        when (val r = graph.packageClient.commit(p)) {
                            is PkgResult.Ok -> {
                                plan = null
                                status = "已安装"
                                graph.catalog.refresh()
                            }
                            is PkgResult.Err -> status = "提交失败 ${r.code.code}: ${r.detail}"
                        }
                    }
                }) { Text("确认安装") }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { plan = null }) { Text("取消") }
            }
        }
    }
}

@Composable
private fun AppCard(
    graph: AppGraph,
    entry: AppEntry,
    showInstall: Boolean,
    onInstall: () -> Unit = {},
) {
    Column(Modifier.padding(12.dp)) {
        Text(entry.name, fontSize = 18.sp)
        Text(
            "${entry.comment} · ${entry.backend.name} · ${entry.validation.name}",
            fontSize = 12.sp,
            color = CaptionColor,
        )
        Spacer(Modifier.height(4.dp))
        Row {
            if (showInstall) {
                val blocked = entry.backend == BackendPolicy.XWAYLAND_REQUIRED ||
                    entry.backend == BackendPolicy.UNSUPPORTED ||
                    entry.validation == ValidationStatus.INCOMPATIBLE
                Button(onClick = onInstall, enabled = !blocked) {
                    Text(if (blocked) "不可安装" else "安装")
                }
            } else {
                Button(onClick = {
                    graph.appScope.launch {
                        graph.compositorHost.start()
                        graph.supervisor.startSession()
                        if (graph.provisioner.ensureProvisioned()) {
                            graph.provisioner.ensureKeyringReady()
                            graph.launcher.ensureSidecars()
                            if (entry.source == AppSource.BUILTIN) {
                                graph.launcher.launchTerminal()
                                // Terminal availability is independent of the
                                // online GPU recipe; retry it after the window
                                // opens so future child apps inherit a ready stack.
                                graph.provisioner.ensureGpuProvisioned()
                            } else {
                                // Catalog GUI apps may create their EGL/Vulkan
                                // context immediately. Starting before the Mesa
                                // marker exists races into system Mesa/DRM and
                                // Chromium's GPU process never recovers.
                                if (graph.provisioner.ensureGpuProvisioned()) {
                                    graph.launcher.launchApp(
                                        ChromiumLaunch.adjust(
                                            entry.argv,
                                            graph.rootfsManager.liveRootfsDir(),
                                        ),
                                        entry.env,
                                    )
                                }
                            }
                        }
                    }
                }) { Text(if (entry.source == AppSource.BUILTIN) "打开终端" else "启动") }
            }
        }
    }
}

@Composable
private fun EmptyView(text: String) {
    Column {
        Text(text, fontSize = 16.sp, color = CaptionColor)
    }
}

@Composable
private fun RunningView(graph: AppGraph) {
    val windows by graph.windowHost.registry.windows.collectAsState()
    Column {
        Text("运行中", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        val active = windows.values.filter { it.state != WindowState.CLOSED }
        if (active.isEmpty()) {
            Text("没有运行中的窗口", fontSize = 16.sp, color = CaptionColor)
        } else {
            for (r in active.sortedBy { it.windowId.raw }) {
                Text(
                    "${r.containerName} · ${r.windowId.raw} · ${r.state.name}",
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun UpdatesView(graph: AppGraph) {
    var plan by remember { mutableStateOf<PkgPlan?>(null) }
    var status by remember { mutableStateOf("") }
    Column {
        Text("更新与管理", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("刷新仓库会带上完整系统升级链（Arch 不允许 partial upgrade）。", fontSize = 12.sp, color = CaptionColor)
        Spacer(Modifier.height(8.dp))
        Row {
            Button(onClick = {
                graph.appScope.launch {
                    status = "解析升级…"
                    graph.launcher.ensureSidecars()
                    graph.provisioner.ensureKeyringReady()
                    when (val r = graph.packageClient.planSysupgrade()) {
                        is PkgResult.Ok -> {
                            plan = r.value
                            status = ""
                        }
                        is PkgResult.Err -> status = "失败 ${r.code.code}: ${r.detail}"
                    }
                }
            }) { Text("检查更新") }
        }
        if (status.isNotEmpty()) Text(status, fontSize = 14.sp, color = CaptionColor)
        plan?.let { p ->
            Text("升级 ${p.upgrades.size} · 新增 ${p.adds.size} · 删除 ${p.removes.size}", fontSize = 14.sp)
            Row {
                Button(onClick = {
                    graph.appScope.launch {
                        when (val r = graph.packageClient.commit(p)) {
                            is PkgResult.Ok -> {
                                plan = null
                                status = "升级完成"
                                graph.catalog.refresh()
                            }
                            is PkgResult.Err -> status = "提交失败 ${r.code.code}: ${r.detail}"
                        }
                    }
                }) { Text("确认升级") }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { plan = null }) { Text("取消") }
            }
        }
        Spacer(Modifier.height(16.dp))
        DiagnosticsPage(graph)
    }
}

/** FR-004: rootfs install progress/retry + session control surface. */
@Composable
private fun LinuxRuntimePage(graph: AppGraph) {
    val context = LocalContext.current
    val rootfs = graph.rootfsManager
    val supervisor = graph.supervisor
    // Single reactive source: state/version/progress/lastError in one snapshot.
    val snapshot by rootfs.snapshot.collectAsState()
    val installState = snapshot.state
    val installVersion = snapshot.version
    val progress = snapshot.progress
    val sessionState by supervisor.state.collectAsState()
    val guests by supervisor.guests.collectAsState()
    var benchmarkStatus by remember { mutableStateOf("") }
    var mediaItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var mediaStatus by remember { mutableStateOf("") }

    Column {
        Text("Linux 运行时", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))

        // rootfs section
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

        // session section
        Spacer(Modifier.height(16.dp))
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

        // terminal section (Phase 3: 终端 = foot, 独立进程)
        Spacer(Modifier.height(16.dp))
        Text("终端", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        val provisionState = graph.provisioner.state
        val terminalRunning = guests.any { it.argv.firstOrNull() == "/usr/bin/foot" }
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
                        graph.launcher.ensureSidecars()
                        graph.launcher.launchTerminal()
                        graph.provisioner.ensureGpuProvisioned()
                    }
                }
            },
        ) { Text("启动终端") }
        if (windowCount > 0) {
            Text("Linux 窗口数：$windowCount", fontSize = 12.sp, color = CaptionColor)
        }

        // Host media bridge: scan only Linux home off the UI thread, then pass a
        // private app-files-relative path to the dedicated PICO media container.
        Spacer(Modifier.height(20.dp))
        Text("视频播放器", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "扫描 Linux home 中的 MP4/MKV/WebM/MOV；视频由 Android 硬件解码直接输出到独立 PICO Surface。",
            fontSize = 12.sp,
            color = CaptionColor,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            mediaStatus = "正在扫描…"
            graph.appScope.launch {
                val found = runCatching { graph.mediaLibrary.scan() }
                withContext(Dispatchers.Main) {
                    found.fold(
                        onSuccess = {
                            mediaItems = it
                            mediaStatus = if (it.isEmpty()) "未找到视频" else "找到 ${it.size} 个视频"
                        },
                        onFailure = { mediaStatus = "扫描失败：${it.javaClass.simpleName}" },
                    )
                }
            }
        }) { Text("扫描视频") }
        if (mediaStatus.isNotEmpty()) {
            Text(mediaStatus, fontSize = 12.sp, color = CaptionColor)
        }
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
                        mediaStatus = "打开失败：${it.javaClass.simpleName}"
                    }
                }) { Text("硬解播放") }
            }
        }

        // Portable benchmark assets are deployed to guest home; package installation
        // remains an explicit command in the terminal so pacman never runs from UI.
        Spacer(Modifier.height(20.dp))
        Text("性能基线", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "部署计算、内存、I/O、图形和持续负载测试。已有 results 与缓存不会被覆盖；默认 root 密码为 root。",
            fontSize = 12.sp,
            color = CaptionColor,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            benchmarkStatus = "正在部署…"
            graph.appScope.launch {
                val message = runCatching { graph.benchmarkKitDeployer.deploy() }
                    .fold(
                        onSuccess = { "已部署 ${it.filesWritten} 个文件。请在终端运行：\n${it.installCommand}" },
                        onFailure = { "部署失败：${it.message ?: it.javaClass.simpleName}" },
                    )
                withContext(Dispatchers.Main) { benchmarkStatus = message }
            }
        }) { Text("部署性能基线") }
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
}

/** Loads the packaged rootfs manifest and installs; null = not bundled. */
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
private fun DiagnosticsPage(graph: AppGraph) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host = graph.windowHost
    val windows by host.registry.windows.collectAsState()

    Column {
        Text("更新与管理 · 诊断", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("设备：${AndroidBuild.MODEL} · API ${AndroidBuild.VERSION.SDK_INT}", fontSize = 14.sp)
        Text("版本：${BuildConfig.VERSION_NAME} · BOM ${BuildConfig.PICO_BOM_VERSION}", fontSize = 14.sp)
        Text("ABI：${AndroidBuild.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}", fontSize = 14.sp)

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

        Spacer(Modifier.height(12.dp))
        // One tap: lands in /sdcard/Download, no picker, no permission needed.
        Button(onClick = {
            val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            val name = "spatialdesktop-diagnostics-$ts.zip"
            scope.launch(Dispatchers.IO) {
                try {
                    DiagnosticExport.saveToDownloads(context, host.registry, name, graph.rootfsManager, graph.supervisor)
                    StructuredLog.event(
                        LogLevel.INFO, Component.APP_SHELL, Events.DIAG_EXPORT, result = "ok",
                        fields = mapOf("target" to "downloads", "name" to name),
                    )
                } catch (t: Throwable) {
                    StructuredLog.event(
                        LogLevel.ERROR, Component.APP_SHELL, Events.DIAG_EXPORT,
                        result = "error", errorCode = ErrorCode.EXPORT_FAILED,
                        fields = mapOf("detail" to (t.message ?: "")),
                    )
                }
            }
        }) { Text("导出诊断包至下载目录") }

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
                }) { Text("关闭测试 Linux 窗口") }
            }
        }
    }
}
