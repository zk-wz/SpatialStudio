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
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.content.store.StoreCaption
import com.zkwz.spatialstudio.content.tools.ApplicationRestartPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartResult
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.supervisor.AndroidFilesystem

enum class SettingsSection(val group: String, val label: String) {
    INTERFACE("常规", "文字大小"), FILES("文件", "本机文件访问"), VERSION("关于", "应用版本")
}

/** Product settings intentionally expose only the three supported user controls. */
@Composable
fun SettingsPage(graph: AppGraph, selected: SettingsSection, onSelect: (SettingsSection) -> Unit) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(170.dp).verticalScroll(rememberScrollState())) {
            for (section in SettingsSection.entries) {
                Text(section.group, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 12.dp))
                ManagementChoice(section.label, selected == section, { onSelect(section) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
            }
        }
        key(selected) {
            Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState())) {
                when (selected) {
                    SettingsSection.INTERFACE -> FontSizeSetting(graph)
                    SettingsSection.FILES -> FileAccessSetting(graph)
                    SettingsSection.VERSION -> VersionSetting(graph)
                }
            }
        }
    }
}

@Composable
private fun FontSizeSetting(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.fontSaving.collectAsState()
    val restart = graph.storeController.applicationRestart
    val restartState by restart.snapshot.collectAsState()
    val enabled = preferences.ready && preferences.writable && !saving && !restartState.running
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("文字大小", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text("调整 Linux 应用的文字与界面比例，图标和控件同步缩放。默认使用中档（125%）。", fontSize = 16.sp, color = StoreCaption)
        Spacer(Modifier.height(4.dp))
        Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (size in GuestFontSize.entries.reversed()) {
                ManagementButton(enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    tone = if (preferences.values.linuxFontSize == size) ManagementButtonTone.PRIMARY else ManagementButtonTone.SECONDARY,
                    onClick = { graph.settings.saveLinuxFontSize(size) }) {
                    Text("${size.label} · ${size.percent}%" + if (preferences.values.linuxFontSize == size) "（当前）" else "")
                }
            }
        }
        Text("保存后重新启动应用生效；文档字号和系统输入法不受此设置影响。", fontSize = 15.sp, color = StoreCaption)
        Spacer(Modifier.height(4.dp))
        ManagementButton(enabled = enabled, onClick = restart::request) { Text("重启应用") }
        Text("重启会关闭当前所有应用，请先保存文件。", fontSize = 14.sp, color = StoreCaption)
        preferences.message?.let { Text(it, fontSize = 14.sp, color = StoreCaption) }
        if (restartState.phase == ApplicationRestartPhase.FAILED) {
            Text(restartMessage(restartState.result), fontSize = 14.sp, color = StoreCaption)
        }
    }
    if (restartState.phase == ApplicationRestartPhase.CONFIRMATION || restartState.running) {
        BasicAlertDialog(onDismissRequest = { if (!restartState.running) restart.cancel(restartState.request) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (restartState.running) "正在重启 SpatialStudio" else "重启 SpatialStudio", fontSize = 20.sp)
                if (!restartState.running) {
                    Text("将关闭 Linux 应用、终端和媒体窗口。未保存的内容会丢失，请先保存文件。", fontSize = 15.sp)
                    ManagementButton(onClick = { restart.confirmSaved(restartState.request) }) { Text("确认重启") }
                    ManagementButton(onClick = { restart.cancel(restartState.request) }) { Text("取消") }
                }
            }
        }
    }
}

private fun restartMessage(result: ApplicationRestartResult?): String = when (result) {
    ApplicationRestartResult.BUSY -> "当前有任务正在进行"
    ApplicationRestartResult.SETTINGS_NOT_SAVED -> "设置保存失败"
    ApplicationRestartResult.STOP_UNCONFIRMED -> "应用尚未完全退出"
    else -> "重启失败，请重试"
}

@Composable
private fun FileAccessSetting(graph: AppGraph) {
    val access by graph.fileAccess.snapshot.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("本机文件访问", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text("允许 Linux 应用打开、保存和管理设备中的文档与媒体。", fontSize = 16.sp, color = StoreCaption)
        Text("当前状态：" + if (access.granted) "已授权" else "未授权", fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ManagementButton(onClick = graph.fileAccess::requestAccess) {
                Text(if (access.granted) "管理授权" else "去授权")
            }
            ManagementButton(onClick = graph.fileAccess::refresh) { Text("刷新状态") }
        }
        if (access.granted) {
            Spacer(Modifier.height(8.dp))
            Text("文件位置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("在 Linux 应用中使用以下路径访问设备文件：", fontSize = 15.sp, color = StoreCaption)
            Text("内部共享存储：${AndroidFilesystem.SHARED}（文档、图片、下载等文件）", fontSize = 15.sp)
            Text("设备文件系统：${AndroidFilesystem.ROOT}（对应设备的 / 目录）", fontSize = 15.sp)
            Text("外接存储入口：${AndroidFilesystem.ROOT}/storage（连接存储设备后查找对应卷）", fontSize = 15.sp)
        }
        access.message?.let { Text(it, fontSize = 14.sp, color = StoreCaption) }
    }
}

@Composable
private fun VersionSetting(graph: AppGraph) {
    val store by graph.catalog.store.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("应用版本", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text("SpatialStudio 是主程序版本；应用中心是应用列表与安装配置的版本。", fontSize = 16.sp, color = StoreCaption)
        Spacer(Modifier.height(8.dp))
        Text("SpatialStudio 版本：${BuildConfig.VERSION_NAME}", fontSize = 16.sp)
        Text("应用中心版本：${store.clientVersion.ifBlank { "—" }}", fontSize = 16.sp)
    }
}
