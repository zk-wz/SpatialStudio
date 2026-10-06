package com.zkwz.spatialstudio.content

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.content.store.*
import com.zkwz.spatialstudio.platform.AppGraph

/** SpatialStudio management window; App Center owns only application browsing and actions. */
@Composable
fun ManagementPage(graph: AppGraph, navigator: ManagementNavigator = rememberManagementNavigator()) {
    val preferences by graph.settings.snapshot.collectAsState()
    val store by graph.catalog.store.collectAsState()
    val tx by graph.storeController.tx.collectAsState()
    val feedback by graph.storeController.launchFeedback.collectAsState()
    val windows by graph.windowHost.registry.windows.collectAsState()
    val rootfs by graph.rootfsManager.snapshot.collectAsState()
    val controller = graph.storeController
    var category by rememberSaveable { mutableStateOf(StoreCategory.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var settingsSection by rememberSaveable { mutableStateOf(SettingsSection.INTERFACE) }
    val grid = rememberLazyGridState()
    val route = navigator.route
    val library = remember(store) { StoreLibrary.items(store) }
    LaunchedEffect(rootfs.state, rootfs.version) { controller.refreshCatalog() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("SpatialStudio", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tab in ManagementTab.entries.filter { it != ManagementTab.SETTINGS }) {
                        ManagementTopTab(tab.label, tab == route.tab, { navigator.select(tab) })
                    }
                }
                Spacer(Modifier.width(12.dp))
                ManagementTopTab("设置", route.tab == ManagementTab.SETTINGS, { navigator.select(ManagementTab.SETTINGS) })
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f).fillMaxWidth()) {
                when (route.tab) {
                    ManagementTab.HOME -> HomePage(graph)
                    ManagementTab.APPS -> {
                        var retainedDetail by remember(route.detailDesktopId) { mutableStateOf<com.zkwz.spatialstudio.catalog.StoreItemSnapshot?>(null) }
                        val detail = resolveManagementDetail(route.detailDesktopId, library, retainedDetail)
                        LaunchedEffect(detail) { if (detail != null) retainedDetail = detail }
                        if (route.detailDesktopId != null && detail == null) {
                            ManagementButton(onClick = navigator::back) { Text("返回应用中心") }
                            Text("应用信息已更新，请重新选择。", fontSize = 16.sp)
                        } else if (detail != null) StoreDetailPage(detail, controller, tx, navigator::back)
                        else AppCenter(store, controller, category, { category = it }, query, { query = it.take(80) }, { navigator.showDetail(it.desktopId) }, grid)
                    }
                    ManagementTab.WINDOWS -> Column(Modifier.fillMaxSize()) {
                        ManagementSectionHeading("窗口管理")
                        Spacer(Modifier.height(16.dp))
                        RunningPage(graph, windows.values, store.installed)
                    }
                    ManagementTab.UPDATES -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ManagementSectionHeading("下载更新")
                        Text("待解锁", fontSize = 16.sp, color = StoreCaption)
                    }
                    ManagementTab.SETTINGS -> if (preferences.ready) SettingsPage(graph, settingsSection, { settingsSection = it }) else Text("正在加载设置…")
                }
            }
        }
        // Overlay notifications never take space from the selected page.
        StoreStatusOverlay(tx, feedback, controller,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 16.dp))
    }
}

@Composable
private fun HomePage(graph: AppGraph) {
    val rootfs by graph.rootfsManager.snapshot.collectAsState()
    val install by graph.tools.rootfsInstall.snapshot.collectAsState()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("欢迎使用 SpatialStudio", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("在空间中使用 Linux 应用。", fontSize = 18.sp, color = StoreCaption)
        Text("安装应用、管理窗口，自由安排你的工作空间。", fontSize = 16.sp, color = StoreCaption)
        if (rootfs.state != com.zkwz.spatialstudio.rootfs.RootfsState.READY) {
            when {
                install.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.CONFIRMATION -> {
                    Text("准备应用运行环境", fontSize = 16.sp)
                    ManagementButton(onClick = { graph.tools.rootfsInstall.confirm(install.request) }) { Text("确认") }
                    ManagementButton(onClick = { graph.tools.rootfsInstall.cancelConfirmation(install.request) }) { Text("取消") }
                }
                install.running -> Text("正在准备应用运行环境…", fontSize = 16.sp)
                else -> ManagementButton(onClick = { graph.tools.rootfsInstall.request() }) { Text("准备应用运行环境") }
            }
        }
        if (install.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.REFRESH_FAILED) {
            ManagementButton(onClick = { graph.tools.rootfsInstall.retryRefresh() }) { Text("重试刷新应用") }
        }
    }
}
