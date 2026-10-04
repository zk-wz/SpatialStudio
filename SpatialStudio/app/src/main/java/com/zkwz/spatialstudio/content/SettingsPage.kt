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
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.content.store.categoryLabel
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.settings.HomeStartPage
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
