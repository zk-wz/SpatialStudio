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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.benchmark.BenchmarkKitDeployer
import com.zkwz.spatialstudio.content.tools.SessionStopResult
import com.zkwz.spatialstudio.content.tools.SessionStopPhase
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.supervisor.ProvisionState
import com.zkwz.spatialstudio.supervisor.SessionProcessObservation
import com.zkwz.spatialstudio.supervisor.SessionState
import com.zkwz.spatialstudio.windowhost.WindowContainerSpecs
import com.zkwz.spatialstudio.windowhost.WindowState
import kotlinx.coroutines.launch

private val CaptionColor = Color(0xFF3A3A3A)

enum class RuntimeSection { ROOTFS, RECOVERY, SESSION, FILES, TERMINAL, MEDIA, BENCHMARK, DIAGNOSTICS, ADVANCED }

/** Section views share production services and Application-owned task results. */
@Composable
fun LinuxRuntimePage(graph: AppGraph, section: RuntimeSection = RuntimeSection.ROOTFS) {
    val installTask by graph.tools.rootfsInstall.snapshot.collectAsState()
    val rootfs = graph.rootfsManager
    val supervisor = graph.supervisor
    val snapshot by rootfs.snapshot.collectAsState()
    val installState = snapshot.state
    val installVersion = snapshot.version
    val progress = snapshot.progress
    val sessionState by supervisor.state.collectAsState()
    val stopFlow = graph.storeController.sessionStop
    val stopTask by stopFlow.snapshot.collectAsState()
    val windows by graph.windowHost.registry.windows.collectAsState()
    val linuxWindowCount = windows.values.count { it.contentSource == WindowContentSource.LINUX && it.state != WindowState.CLOSED }
    val maintenance by supervisor.maintenanceState.collectAsState()
    val inspection by graph.tools.sessionInspection.snapshot.collectAsState()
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
            RuntimeSection.FILES -> {
                val access by graph.fileAccess.snapshot.collectAsState()
                Text("本机文件访问", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(if (access.granted) "已允许管理本机共享存储" else "尚未允许管理本机共享存储", fontSize = 16.sp)
                Text("授权后，Linux 应用可以直接打开、保存、复制、移动和删除头显共享存储中的文件。", fontSize = 14.sp)
                Text("文件操作会直接修改本机文件；所有 Linux 应用共享这项权限。", fontSize = 14.sp)
                Button(onClick = graph.fileAccess::requestAccess) { Text(if (access.granted) "管理文件访问权限" else "授权本机文件访问") }
                Button(onClick = graph.fileAccess::refresh) { Text("重新检查权限") }
                access.message?.let { Text(it, fontSize = 14.sp) }
                Text("在 Linux 文件管理器中打开 /mnt/shared 可进入本机存储。", fontSize = 14.sp)
                Text("/mnt/android 提供头显文件系统入口；外接存储可在 /mnt/android/storage 中查找。", fontSize = 14.sp)
                Text("系统只读目录、其他应用私有数据及系统限制的目录仍受 Android 权限约束。", fontSize = 14.sp)
            }
            RuntimeSection.ROOTFS, RuntimeSection.RECOVERY -> {
                Text(if (section == RuntimeSection.RECOVERY) "高级恢复" else "Linux 运行时", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))

                Text("rootfs 状态：${installState.name}", fontSize = 16.sp)
                Text(installTask.message, fontSize = 14.sp)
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
                when {
                    installTask.phase == RootfsInstallPhase.CONFIRMATION -> {
                        Text("确认安装 Linux 环境", fontSize = 18.sp)
                        Text("将使用 APK 随附镜像安装。已有 Linux 软件和系统配置会被重置。", fontSize = 14.sp)
                        Text("home 中的文档保留；项目托管的播放器、浏览器配置可能更新。请先备份重要文件并停止会话。", fontSize = 14.sp)
                        Button(onClick = { graph.tools.rootfsInstall.confirm(installTask.request) }) { Text("确认安装") }
                        Button(onClick = { graph.tools.rootfsInstall.cancelConfirmation(installTask.request) }) { Text("取消，保留现有环境") }
                    }
                    installTask.phase == RootfsInstallPhase.REFRESH_FAILED -> {
                        Button(onClick = { graph.tools.rootfsInstall.retryRefresh() }) { Text("重试刷新目录") }
                    }
                    installState == RootfsState.INSTALLING -> {
                        Button(onClick = { rootfs.cancelInstall() }) { Text("取消安装") }
                    }
                    !installTask.running -> {
                        if (installState != RootfsState.READY || section == RuntimeSection.RECOVERY) {
                            Button(onClick = { graph.tools.rootfsInstall.request() }) {
                                Text(when (installState) {
                                    RootfsState.READY -> "重新安装 rootfs"
                                    RootfsState.FAILED -> "重试安装"
                                    else -> "安装 rootfs"
                                })
                            }
                        } else Text("如需重装，请前往 Linux 环境 → 高级恢复。", fontSize = 14.sp)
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
                    }
                    if (sessionState != SessionState.STOPPED && stopTask.phase != SessionStopPhase.CONFIRMATION) {
                        Button(enabled = !stopTask.running, onClick = { stopFlow.request() }) {
                            Text(when (sessionState) {
                                SessionState.FAILED -> "停止并清理会话"
                                SessionState.STOPPING -> "重试停止会话"
                                else -> "停止会话"
                            })
                        }
                    }
                }
                if (stopTask.phase == SessionStopPhase.CONFIRMATION) {
                    Text("确认停止 Linux 会话", fontSize = 18.sp)
                    Text("停止会结束 Linux 后台任务和终端进程；请先保存文件并完成任务。", fontSize = 14.sp)
                    Text("当前 Linux 窗口：$linuxWindowCount。窗口关闭不代表后台任务已完成。", fontSize = 14.sp)
                    if (stopTask.closeRequested) Text("已发送关闭请求，请在应用中处理保存或取消；不会自动停止会话。", fontSize = 14.sp)
                    if (linuxWindowCount > 0) {
                        Button(onClick = { stopFlow.closeWindows(stopTask.request) }) { Text("请求关闭 Linux 窗口") }
                    }
                    Button(enabled = linuxWindowCount == 0, onClick = { stopFlow.confirm(stopTask.request) }) { Text("确认停止会话") }
                    Button(onClick = { stopFlow.cancel(stopTask.request) }) { Text("取消停止") }
                    Text("取消停止不会重新打开已关闭的窗口，也不能撤回已发送的关闭请求。", fontSize = 14.sp)
                }
                val stopMessage = when {
                    stopTask.phase == SessionStopPhase.REQUESTING_CLOSE -> "正在发送正常关闭请求…"
                    stopTask.phase == SessionStopPhase.STOPPING -> "正在停止会话…"
                    stopTask.phase == SessionStopPhase.FAILED -> "操作未完成，请核对窗口与会话状态后重试"
                    stopTask.phase == SessionStopPhase.CANCELLED -> "已取消停止"
                    stopTask.result == SessionStopResult.WINDOWS_OPEN -> "仍有 Linux 协议窗口，请先处理保存和关闭；尚未显示或正在清理的窗口也会阻止停止"
                    stopTask.result == SessionStopResult.WINDOW_STATE_UNKNOWN -> "无法确认原生窗口状态，未停止会话；请稍后重新确认"
                    stopTask.result == SessionStopResult.PACKAGE_BUSY -> "包事务尚未结束或结果待核实，请先在下载与更新中处理"
                    stopTask.result == SessionStopResult.UNCONFIRMED -> "会话忙碌或尚未确认退出，请等待供给和启动结束后重试"
                    stopTask.result == SessionStopResult.STOPPED -> "已确认会话退出"
                    else -> null
                }
                stopMessage?.let { Text(it, fontSize = 14.sp) }
                Text("当前准备操作：${maintenance.activeOperations} · 待确认退出的供给命令：${maintenance.pendingProvisionCommands}", fontSize = 14.sp)
                if (maintenance.packageProvisionRunning) Text("软件包环境供给正在进行，请等待完成", fontSize = 14.sp)
                if (maintenance.stopping) Text("停止操作正在进行，暂不接受新的操作", fontSize = 14.sp)
                Button(enabled = !inspection.running, onClick = { graph.tools.sessionInspection.start() }) {
                    Text(if (inspection.running) "正在检查…" else "检查供给与会话状态")
                }
                val inspectionMessage = when {
                    inspection.running -> null
                    inspection.failed -> "检查未完成，可重试；未重发供给或强制停止"
                    inspection.value == SessionProcessObservation.RUNNING -> "上次检查：会话进程仍在运行，未解除待确认命令的保护"
                    inspection.value == SessionProcessObservation.UNKNOWN -> "上次检查：无法确认进程是否退出，继续保留保护"
                    inspection.value == SessionProcessObservation.EXITED -> "上次检查：会话进程已退出；请先停止清理会话，再重试供给"
                    inspection.value == SessionProcessObservation.NO_PROCESS -> "上次检查：未发现会话进程；仍需等待当前准备操作结束"
                    else -> null
                }
                inspectionMessage?.let { Text(it, fontSize = 14.sp) }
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
                    onClick = { graph.storeController.openTerminal() },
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
