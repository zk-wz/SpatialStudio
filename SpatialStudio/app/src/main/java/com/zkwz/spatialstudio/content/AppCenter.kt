package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.content.store.DiscoverPage
import com.zkwz.spatialstudio.content.store.InstalledPage
import com.zkwz.spatialstudio.content.store.RunningPage
import com.zkwz.spatialstudio.content.store.StoreCaption
import com.zkwz.spatialstudio.content.store.StoreDetailPage
import com.zkwz.spatialstudio.content.store.StoreTxBar
import com.zkwz.spatialstudio.content.store.UpdatesPage
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowState

@Composable
fun AppCenter(graph: AppGraph, navigator: AppCenterNavigator? = null) {
    PicoTheme {
        val preferences by graph.settings.snapshot.collectAsState()
        if (!preferences.ready) {
            Text("正在加载应用中心…")
            return@PicoTheme
        }
        val activeNavigator = navigator ?: rememberAppCenterNavigator(
            if (preferences.values.startPage == com.zkwz.spatialstudio.settings.HomeStartPage.INSTALLED)
                StorePage.INSTALLED else StorePage.DISCOVER,
        )
        val route = activeNavigator.route
        val page = route.page
        var verifiedOnly by rememberSaveable { mutableStateOf(!graph.storeController.testingCandidates) }
        var category by rememberSaveable { mutableStateOf(preferences.values.defaultCategory) }
        var discoverQuery by rememberSaveable { mutableStateOf("") }
        var installedQuery by rememberSaveable { mutableStateOf("") }
        var settingsTarget by rememberSaveable { mutableStateOf(SettingsTarget.START_PAGE) }
        var settingsQuery by rememberSaveable { mutableStateOf("") }
        val store by graph.catalog.store.collectAsState()
        val tx by graph.storeController.tx.collectAsState()
        val rootfsInstall by graph.tools.rootfsInstall.snapshot.collectAsState()
        val launchFeedback by graph.storeController.launchFeedback.collectAsState()
        val windows by graph.windowHost.registry.windows.collectAsState()
        val rootfsSnap by graph.rootfsManager.snapshot.collectAsState()
        val controller = graph.storeController
        val fileAccess by graph.fileAccess.snapshot.collectAsState()
        val discoverGridState = rememberLazyGridState()
        val installedGridState = rememberLazyGridState()

        LaunchedEffect(rootfsSnap.state, rootfsSnap.version) {
            controller.refreshCatalog()
        }

        val detail: StoreItemSnapshot? = route.detailId?.takeUnless { route.settingsOpen }?.let { id ->
            (store.discover + store.installed).firstOrNull { it.id == id }
        }
        val runningCounts = remember(windows) {
            windows.values
                .filter { it.contentSource == WindowContentSource.LINUX && it.state != WindowState.CLOSED }
                .groupingBy { it.appId.orEmpty() }
                .eachCount()
                .filterKeys { it.isNotEmpty() }
        }

        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("应用中心", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(16.dp))
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavButton("发现", page == StorePage.DISCOVER) {
                        activeNavigator.select(StorePage.DISCOVER)
                    }
                    NavButton("已安装", page == StorePage.INSTALLED) {
                        activeNavigator.select(StorePage.INSTALLED)
                    }
                    NavButton("运行中", page == StorePage.RUNNING) {
                        activeNavigator.select(StorePage.RUNNING)
                    }
                    NavButton("下载与更新", page == StorePage.UPDATES) {
                        activeNavigator.select(StorePage.UPDATES)
                    }
                }
                Button(onClick = activeNavigator::openSettings) { Text(if (page == StorePage.SETTINGS) "> 设置" else "设置") }
            }
            Spacer(Modifier.height(8.dp))
            if (!fileAccess.granted && page != StorePage.SETTINGS) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("允许文件访问后，Linux 应用可直接管理头显中的文档和媒体。", modifier = Modifier.weight(1f), fontSize = 14.sp)
                    Button(onClick = {
                        settingsTarget = SettingsTarget.FILES
                        activeNavigator.openSettings()
                    }) { Text("设置文件访问") }
                }
            }
            Text(pageTitle(page, detail != null), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (page == StorePage.DISCOVER && detail == null) {
                Text("为你的工作空间添加应用", fontSize = 14.sp, color = StoreCaption)
            }
            if (rootfsInstall.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.REFRESH_FAILED) {
                Text(rootfsInstall.message, fontSize = 14.sp)
                Button(onClick = { graph.tools.rootfsInstall.retryRefresh() }) { Text("重试刷新目录") }
            }
            launchFeedback?.let { feedback ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(feedback.message, modifier = Modifier.weight(1f), fontSize = 14.sp)
                    Button(onClick = { controller.dismissLaunchFeedback(feedback.request) }) { Text("收起启动提示") }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.weight(1f).fillMaxWidth().fillMaxHeight()) {
                if (detail != null) {
                    StoreDetailPage(detail, controller, tx, activeNavigator::back)
                } else {
                    when (page) {
                        StorePage.DISCOVER -> DiscoverPage(
                            snapshot = store,
                            controller = controller,
                            verifiedOnly = verifiedOnly,
                            onVerifiedOnlyChange = { verifiedOnly = it },
                            category = category,
                            onCategoryChange = { category = it },
                            query = discoverQuery,
                            onQueryChange = { discoverQuery = it },
                            onOpenDetail = { activeNavigator.showDetail(it.id) },
                            gridState = discoverGridState,
                        )
                        StorePage.INSTALLED -> InstalledPage(
                            snapshot = store,
                            controller = controller,
                            query = installedQuery,
                            onQueryChange = { installedQuery = it },
                            runningCounts = runningCounts,
                            onOpenMedia = { activeNavigator.select(StorePage.MEDIA) },
                            onOpenDetail = { activeNavigator.showDetail(it.id) },
                            gridState = installedGridState,
                        )
                        StorePage.RUNNING -> RunningPage(
                            graph = graph,
                            windows = windows.values,
                            installed = store.installed,
                        )
                        StorePage.UPDATES -> UpdatesPage(controller, tx)
                        StorePage.MEDIA -> {
                            Button(onClick = { activeNavigator.select(StorePage.INSTALLED) }) { Text("返回已安装") }
                            LinuxRuntimePage(graph, RuntimeSection.MEDIA)
                        }
                        StorePage.SETTINGS -> {
                            Button(onClick = activeNavigator::back) { Text("返回应用中心") }
                            Spacer(Modifier.height(8.dp))
                            SettingsPage(graph, settingsTarget, settingsQuery,
                                onSelect = { settingsTarget = it }, onQuery = { settingsQuery = it },
                                onUpdates = { activeNavigator.select(StorePage.UPDATES) },
                                onMedia = { activeNavigator.select(StorePage.MEDIA) })
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            StoreTxBar(tx, controller)
        }
    }
}

@Composable
private fun NavButton(label: String, active: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick) {
        Text(if (active) "> $label" else label)
    }
}

private fun pageTitle(page: StorePage, detail: Boolean): String {
    if (detail) return "应用详情"
    return when (page) {
        StorePage.INSTALLED -> "已安装"
        StorePage.DISCOVER -> "发现"
        StorePage.RUNNING -> "运行中"
        StorePage.UPDATES -> "下载与更新"
        StorePage.MEDIA -> "视频播放器"
        StorePage.SETTINGS -> "设置"
    }
}
