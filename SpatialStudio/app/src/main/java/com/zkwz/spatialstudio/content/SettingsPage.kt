package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.content.tools.ApplicationRestartPhase
import com.zkwz.spatialstudio.content.tools.ApplicationRestartResult
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.content.store.categoryLabel
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.settings.HomeStartPage
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import kotlinx.coroutines.launch

/** All destinations use the same services; navigation never starts an operation. */
@Composable
fun SettingsPage(
    graph: AppGraph,
    selected: SettingsTarget,
    query: String,
    onSelect: (SettingsTarget) -> Unit,
    onQuery: (String) -> Unit,
    onUpdates: () -> Unit,
    onMedia: () -> Unit,
) {
    fun select(target: SettingsTarget) {
        onQuery("")
        when (target) {
            SettingsTarget.UPDATES -> onUpdates()
            SettingsTarget.MEDIA -> onMedia()
            else -> onSelect(target)
        }
    }
    Column(Modifier.fillMaxSize()) {
        com.zkwz.spatialstudio.content.store.StoreSearchField(query, { onQuery(it.take(80)) }, "搜索设置")
        Spacer(Modifier.height(12.dp))
        if (query.isNotBlank()) {
            androidx.compose.foundation.lazy.LazyColumn {
                val matches = searchSettings(query)
                if (matches.isEmpty()) item { Text("没有匹配的设置") }
                items(matches.size) { index ->
                    val target = matches[index]
                    Button(onClick = { select(target) }) { Text("${target.category} · ${target.label}") }
                    Text(target.description, fontSize = 14.sp)
                }
            }
        } else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(160.dp).verticalScroll(rememberScrollState())) {
                var category = ""
                for (target in SettingsTarget.entries) {
                    if (target.category != category) {
                        category = target.category
                        Text(category, fontSize = 14.sp)
                    }
                    Button(onClick = { select(target) }) {
                        Text(if (selected == target) "> ${target.label}" else target.label)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                // Key the scroll/form state by destination; an unrelated category cannot inherit it.
                androidx.compose.runtime.key(selected) {
                    when (selected) {
                        SettingsTarget.START_PAGE, SettingsTarget.STORE_CATEGORY -> AppPreferencesPage(graph, selected)
                        SettingsTarget.LINUX_FONT -> LinuxFontPage(graph)
                        SettingsTarget.UPDATES -> Unit // selecting this leaves settings for the shared transaction page
                        else -> LinuxRuntimePage(graph, when (selected) {
                            SettingsTarget.ROOTFS -> RuntimeSection.ROOTFS
                            SettingsTarget.RECOVERY -> RuntimeSection.RECOVERY
                            SettingsTarget.SESSION -> RuntimeSection.SESSION
                            SettingsTarget.FILES -> RuntimeSection.FILES
                            SettingsTarget.TERMINAL -> RuntimeSection.TERMINAL
                            SettingsTarget.MEDIA -> RuntimeSection.MEDIA
                            SettingsTarget.DIAGNOSTICS -> RuntimeSection.DIAGNOSTICS
                            SettingsTarget.BENCHMARK -> RuntimeSection.BENCHMARK
                            SettingsTarget.ADVANCED -> RuntimeSection.ADVANCED
                            else -> error("unexpected settings destination")
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun LinuxFontPage(graph: AppGraph) {
    val preferences by graph.settings.snapshot.collectAsState()
    val saving by graph.settings.fontSaving.collectAsState()
    val restart = graph.storeController.applicationRestart
    val restartState by restart.snapshot.collectAsState()
    val enabled = preferences.ready && preferences.writable && !saving && !restartState.running
    Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("界面大小", fontSize = 20.sp)
        Text("按同一比例调整 Linux 应用的文字、图标、按钮和侧栏。退出并重新启动应用后生效；LibreOffice 请先关闭全部文档并退出。", fontSize = 14.sp)
        Text("初始窗口以应用管理中心主窗口的默认大小为参照上限，打开后仍可手动放大；应用自身的最小尺寸和固定对话框仍会生效。", fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (size in GuestFontSize.entries.reversed()) {
                    Button(enabled = enabled, onClick = { graph.settings.saveLinuxFontSize(size) }) {
                        Text("${size.label} · ${size.percent}%" + if (preferences.values.linuxFontSize == size) "（已选）" else "")
                    }
                }
            }
            Button(enabled = enabled, onClick = restart::request) { Text("重启应用") }
        }
        Text("小保留原有比例。文档字号及系统输入法设置独立。", fontSize = 14.sp)
        Text("从终端启动应用时，请先重新打开终端。", fontSize = 14.sp)
        preferences.message?.let { Text(it, fontSize = 14.sp) }
        if (restartState.phase == ApplicationRestartPhase.FAILED) Text(when (restartState.result) {
            ApplicationRestartResult.BUSY -> "正在安装、下载或维护，请完成后重试重启。"
            ApplicationRestartResult.SETTINGS_NOT_SAVED -> "设置尚未保存成功，请重新选择大小后重试。"
            ApplicationRestartResult.STOP_UNCONFIRMED -> "运行环境尚未确认退出，未重新打开；请核对后台任务后重试。"
            else -> "窗口重启未完成，请重新打开 SpatialStudio。"
        }, fontSize = 14.sp)
        if (!preferences.writable) {
            Button(onClick = { graph.appScope.launch { graph.settings.reload() } }) { Text("重试读取设置") }
        }
    }
    if (restartState.phase == ApplicationRestartPhase.CONFIRMATION || restartState.running) {
        BasicAlertDialog(onDismissRequest = { if (!restartState.running) restart.cancel(restartState.request) }) {
            Column(Modifier.padding(24.dp).widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (restartState.running) "正在重启 SpatialStudio…" else "确认重启 SpatialStudio", fontSize = 22.sp)
                Text("请先保存所有文档并完成后台任务。确认后将关闭全部 Linux 应用、终端和媒体窗口，结束后台进程并重新打开应用管理中心。未保存的内容会丢失，旧应用不会自动重开。", fontSize = 16.sp)
                if (!restartState.running) {
                    Button(onClick = { restart.confirmSaved(restartState.request) }) { Text("已全部保存，重启") }
                    Button(onClick = { restart.cancel(restartState.request) }) { Text("取消") }
                }
            }
        }
    }
}

@Composable
private fun AppPreferencesPage(graph: AppGraph, selected: SettingsTarget) {
    val preferences by graph.settings.snapshot.collectAsState()
    val enabled = preferences.ready && preferences.writable
    Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 640.dp)) {
        Text(selected.label, fontSize = 20.sp)
        Text("下次重新打开应用中心时生效；恢复已有页面时保留原页签和筛选。", fontSize = 14.sp)
        preferences.message?.let { Text(it, fontSize = 14.sp) }
        if (!preferences.writable) {
            Button(onClick = { graph.appScope.launch { graph.settings.reload() } }) { Text("重试读取设置") }
        }
        Spacer(Modifier.height(16.dp))
        if (selected == SettingsTarget.START_PAGE) {
        Text("启动页", fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (page in HomeStartPage.entries) {
                val label = if (page == HomeStartPage.INSTALLED) "已安装" else "发现"
                Button(enabled = enabled, onClick = { graph.appScope.launch { graph.settings.setStartPage(page) } }) {
                    Text(if (preferences.values.startPage == page) "启动页：$label（已选）" else "启动页：$label")
                }
            }
        }
        Button(enabled = enabled, onClick = { graph.appScope.launch { graph.settings.setStartPage(HomeStartPage.INSTALLED) } }) {
            Text("恢复启动页默认值")
        }
        Spacer(Modifier.height(16.dp))
        } else {
        Text("发现页默认分类", fontSize = 18.sp)
        Text("默认仍只显示已验证应用；选择分类不会放开兼容性筛选。", fontSize = 14.sp)
        // Two columns keep every category reachable without an off-screen horizontal menu.
        for (row in StoreCategory.entries.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (category in row) {
                    Button(enabled = enabled, onClick = { graph.appScope.launch { graph.settings.setDefaultCategory(category) } }) {
                        val label = categoryLabel(category)
                        Text(if (preferences.values.defaultCategory == category) "默认分类：$label（已选）" else "默认分类：$label")
                    }
                }
            }
        }
        Button(enabled = enabled, onClick = { graph.appScope.launch { graph.settings.setDefaultCategory(StoreCategory.ALL) } }) {
            Text("恢复分类默认值")
        }
        }
    }
}
