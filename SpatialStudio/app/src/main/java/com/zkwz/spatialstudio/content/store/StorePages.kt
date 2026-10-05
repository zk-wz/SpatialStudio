package com.zkwz.spatialstudio.content.store

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreQuery
import com.zkwz.spatialstudio.catalog.ValidationStatus
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WindowRecord
import kotlinx.coroutines.delay

@Composable
fun DiscoverPage(
    snapshot: StoreCatalogSnapshot,
    controller: StoreController,
    verifiedOnly: Boolean,
    onVerifiedOnlyChange: (Boolean) -> Unit,
    category: StoreCategory,
    onCategoryChange: (StoreCategory) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenDetail: (StoreItemSnapshot) -> Unit,
    gridState: LazyGridState,
) {
    var committed by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query.isEmpty()) {
            committed = ""
        } else {
            delay(200)
            committed = query
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onVerifiedOnlyChange(true) }) {
                Text(if (verifiedOnly) "> 已验证" else "已验证")
            }
            Button(onClick = { onVerifiedOnlyChange(false) }) {
                Text(if (!verifiedOnly) "> 全部应用" else "全部应用")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (item in StoreCategory.entries) {
                Button(onClick = { onCategoryChange(item) }) {
                    Text(if (category == item) "> ${categoryLabel(item)}" else categoryLabel(item))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        StoreSearchField(query, onQueryChange, "搜索应用")
        Spacer(Modifier.height(12.dp))
        if (!snapshot.catalogAvailable) {
            Text(
                snapshot.catalogError?.let { "应用目录暂不可用：$it" } ?: "应用目录暂不可用",
                fontSize = 16.sp,
                color = StoreCaption,
            )
            return@Column
        }
        val filtered = remember(snapshot, verifiedOnly, category, committed) {
            StoreQuery.filter(snapshot.discover, committed).filter { item ->
                (category == StoreCategory.ALL || item.storeCategory == category) &&
                    (!verifiedOnly || item.validation == ValidationStatus.VERIFIED)
            }
        }
        if (filtered.isEmpty()) {
            Text("没有符合当前筛选的应用。", fontSize = 16.sp, color = StoreCaption)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (committed.isNotEmpty() || category != StoreCategory.ALL || verifiedOnly) {
                    Button(onClick = {
                        onQueryChange("")
                        onCategoryChange(StoreCategory.ALL)
                    }) { Text("清除筛选") }
                }
                if (verifiedOnly) {
                    Button(onClick = { onVerifiedOnlyChange(false) }) { Text("在全部应用中搜索") }
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                StoreAppGrid(filtered, controller, onOpenDetail = onOpenDetail, gridState = gridState)
            }
        }
    }
}

@Composable
fun InstalledPage(
    snapshot: StoreCatalogSnapshot,
    controller: StoreController,
    query: String,
    onQueryChange: (String) -> Unit,
    runningCounts: Map<String, Int>,
    onOpenMedia: () -> Unit,
    onOpenDetail: (StoreItemSnapshot) -> Unit,
    gridState: LazyGridState,
) {
    var committed by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query.isEmpty()) committed = "" else {
            delay(200)
            committed = query
        }
    }
    Column(Modifier.fillMaxSize()) {
        Button(onClick = onOpenMedia) { Text("本地视频") }
        Spacer(Modifier.height(8.dp))
        StoreSearchField(query, onQueryChange, "搜索已安装应用")
        Spacer(Modifier.height(12.dp))
        val filtered = remember(snapshot, committed) {
            StoreQuery.filter(snapshot.installed, committed)
        }
        if (filtered.isEmpty()) {
            Text("还没有可启动的 Linux 应用。先安装 Linux 环境，再到发现页添加应用。", fontSize = 16.sp, color = StoreCaption)
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                StoreAppGrid(filtered, controller, runningCounts, onOpenDetail, gridState)
            }
        }
    }
}

@Composable
fun StoreDetailPage(
    item: StoreItemSnapshot,
    controller: StoreController,
    tx: StoreTxState,
    onBack: () -> Unit,
) {
    val scroll = rememberScrollState()
    val startingApps by controller.startingApps.collectAsState()
    val starting = item.action == com.zkwz.spatialstudio.catalog.StoreAction.OPEN && item.desktopId in startingApps
    val protectedPkg = item.packageNames.any { it in StoreController.PROTECTED_PACKAGES }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll),
    ) {
        Button(onClick = onBack) { Text("返回") }
        Spacer(Modifier.height(16.dp))
        Row {
            StoreAppIcon(item, controller, sizeDp = 80)
            Spacer(Modifier.padding(start = 16.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                if (item.summary.isNotBlank()) {
                    Text(item.summary, fontSize = 16.sp, color = StoreCaption)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        when (item.action) {
                            com.zkwz.spatialstudio.catalog.StoreAction.OPEN -> controller.open(item)
                            com.zkwz.spatialstudio.catalog.StoreAction.INSTALL -> controller.requestInstall(item)
                            com.zkwz.spatialstudio.catalog.StoreAction.NONE -> Unit
                        }
                    },
                    enabled = item.action != com.zkwz.spatialstudio.catalog.StoreAction.NONE &&
                        item.disabledReason == null && !starting,
                ) { Text(if (starting) "正在启动…" else actionLabel(item)) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(validationLabel(item.validation), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when (item.validation) {
                ValidationStatus.VERIFIED -> "已在当前运行时组合验证基础窗口与输入。不表示全部功能或未来版本都已验证。"
                ValidationStatus.UNVERIFIED -> "尚未完成产品验证，可以查看详情；安装前请确认兼容说明。"
                ValidationStatus.INCOMPATIBLE -> "已知不兼容，已禁用安装和打开。"
            },
            fontSize = 14.sp,
            color = StoreCaption,
        )
        if (item.description.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text("简介", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(item.description.replace(Regex("<[^>]+>"), " ").trim(), fontSize = 16.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text("详细信息", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("来源：${item.packageNames.joinToString().ifEmpty { "本地入口" }}", fontSize = 14.sp, color = StoreCaption)
        item.license?.let { Text("许可证：$it", fontSize = 14.sp, color = StoreCaption) }
        item.homepage?.let { Text("主页：$it", fontSize = 14.sp, color = StoreCaption) }
        if (item.installed && !protectedPkg && item.packageNames.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { controller.requestRemove(item) },
                enabled = !tx.inFlight,
            ) { Text("卸载") }
        } else if (protectedPkg) {
            Spacer(Modifier.height(16.dp))
            Text("系统必需组件，不能从商店卸载。", fontSize = 14.sp, color = StoreCaption)
        }
    }
}

@Composable
fun RunningPage(
    graph: AppGraph,
    windows: Collection<WindowRecord>,
    installed: List<StoreItemSnapshot>,
) {
    val active = remember(windows, installed) { runningWindowItems(windows, installed) }
    var forceConfirmation by remember { mutableStateOf<com.zkwz.spatialstudio.runtime.api.WindowId?>(null) }
    if (active.isEmpty()) {
        Text("没有运行中的窗口", fontSize = 16.sp, color = StoreCaption)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(active, key = { it.windowId.raw }) { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.description, fontSize = 14.sp, color = StoreCaption)
                    }
                    Button(onClick = { graph.windowHost.restoreWindow(item.windowId) }) { Text("显示窗口") }
                    Button(
                        enabled = item.canClose,
                        onClick = {
                            runCatching {
                                if (item.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX)
                                    graph.compositorHost.requestApplicationClose(item.windowId)
                                else graph.windowHost.closeWindow(item.windowId)
                            }
                        },
                    ) { Text(if (item.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX) "请求关闭" else "关闭") }
                    if (item.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX) {
                        Button(onClick = { forceConfirmation = item.windowId }) { Text("强制退出") }
                    }
                }
                if (forceConfirmation == item.windowId) {
                    Text("整个实例及其其它窗口将退出，未保存内容会丢失", fontSize = 14.sp)
                    Row {
                        Button(onClick = {
                            forceConfirmation = null
                            graph.compositorHost.forceStopApplication(item.windowId)
                        }) { Text("确认强制退出") }
                        Button(onClick = { forceConfirmation = null }) { Text("取消") }
                    }
                }
            }
        }
    }
}

@Composable
fun UpdatesPage(controller: StoreController, tx: StoreTxState) {
    Column(Modifier.fillMaxSize()) {
        Text(
            "刷新仓库会带上完整系统升级链。Arch 不允许只升级一部分软件包。",
            fontSize = 14.sp,
            color = StoreCaption,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { controller.requestSysupgrade() },
            enabled = !tx.inFlight,
        ) { Text("检查更新") }
    }
}
