package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.content.statusText
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import com.zkwz.spatialstudio.content.ManagementButton
import com.zkwz.spatialstudio.content.managementScrollbar
import com.zkwz.spatialstudio.content.ManagementButtonTone
import com.zkwz.spatialstudio.content.ManagementChoice
import com.zkwz.spatialstudio.content.ManagementBackButton
import com.zkwz.spatialstudio.content.ManagementInk
import com.zkwz.spatialstudio.content.ManagementCaption
import com.zkwz.spatialstudio.content.ManagementSurface
import com.zkwz.spatialstudio.content.ManagementOutline
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WindowRecord
import kotlinx.coroutines.delay

@Composable
fun AppCenter(
    snapshot: StoreCatalogSnapshot,
    controller: StoreController,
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
    val categoryScroll = rememberScrollState()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.width(210.dp).managementScrollbar(categoryScroll).verticalScroll(categoryScroll).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StoreSearchField(query, onQueryChange, stringResource(R.string.management_search_apps))
            Spacer(Modifier.height(8.dp))
            for (item in visibleStoreCategories) {
                StoreCategoryItem(item, category == item) { onCategoryChange(item) }
            }
        }
        Column(Modifier.weight(1f).fillMaxSize()) {
            val filtered = remember(snapshot, category, committed) {
                StoreLibrary.filter(snapshot, committed, category)
            }
            if (filtered.isEmpty()) {
                Text(stringResource(R.string.management_no_matches), fontSize = 16.sp, color = StoreCaption)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (committed.isNotEmpty() || category != StoreCategory.ALL) {
                        ManagementButton(onClick = {
                            onQueryChange("")
                            onCategoryChange(StoreCategory.ALL)
                        }) { Text(stringResource(R.string.management_clear_filters)) }
                    }
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    StoreAppGrid(filtered, controller, onOpenDetail = onOpenDetail, gridState = gridState)
                }
            }

        }
    }
}

private val visibleStoreCategories = listOf(
    StoreCategory.ALL,
    StoreCategory.OFFICE,
    StoreCategory.GRAPHICS,
    StoreCategory.MEDIA,
    StoreCategory.TOOLS,
    StoreCategory.SOCIAL,
    StoreCategory.DEVELOPMENT,
    StoreCategory.OTHER,
)

@Composable
private fun StoreCategoryItem(category: StoreCategory, isSelected: Boolean, onClick: () -> Unit) {
    val icon = when (category) {
        StoreCategory.ALL -> R.drawable.store_category_all
        StoreCategory.OFFICE -> R.drawable.store_category_office
        StoreCategory.GRAPHICS -> R.drawable.store_category_graphics
        StoreCategory.MEDIA -> R.drawable.store_category_media
        StoreCategory.TOOLS -> R.drawable.store_category_tools
        StoreCategory.SOCIAL -> R.drawable.store_category_social
        StoreCategory.DEVELOPMENT -> R.drawable.store_category_development
        StoreCategory.OTHER -> R.drawable.store_category_other
    }
    ManagementChoice(categoryLabel(category), isSelected, onClick, Modifier.fillMaxWidth(), icon)
}

@Composable
fun StoreDetailPage(
    item: StoreItemSnapshot,
    controller: StoreController,
    tx: StoreTxState,
    onBack: () -> Unit,
) {
    val startingApps by controller.startingApps.collectAsState()
    val dataRequest by controller.applicationData.snapshot.collectAsState()
    val dataPolicy = controller.dataPolicy(item)
    DisposableEffect(controller, item.desktopId) {
        onDispose {
            controller.applicationData.snapshot.value?.takeIf { it.item.desktopId == item.desktopId }
                ?.let { controller.applicationData.cancel(it.token) }
        }
    }
    val starting = item.action == com.zkwz.spatialstudio.catalog.StoreAction.OPEN && item.desktopId in startingApps
    val protectedPkg = item.packageNames.any { it in StoreController.PROTECTED_PACKAGES }
    val detailScroll = rememberScrollState()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.width(64.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            ManagementBackButton(onBack)
        }
        Column(Modifier.weight(1f).fillMaxSize().managementScrollbar(detailScroll).verticalScroll(detailScroll).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StoreAppIcon(item, controller, sizeDp = 120)
                Column(Modifier.weight(1f).height(120.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text(item.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = ManagementInk,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (item.summary.isNotBlank()) Text(item.summary, fontSize = 16.sp, color = StoreCaption,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(categoryLabel(item.storeCategory), fontSize = 13.sp, color = ManagementInk,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(ManagementSurface)
                            .padding(horizontal = 10.dp, vertical = 4.dp))
                }
                if (!item.openFromCenter && !item.installed) {
                    ManagementButton(onClick = {}, enabled = false) { Text(stringResource(R.string.management_open)) }
                }
                ManagementButton(
                    onClick = {
                        when (item.action) {
                            com.zkwz.spatialstudio.catalog.StoreAction.OPEN -> controller.open(item)
                            com.zkwz.spatialstudio.catalog.StoreAction.INSTALL -> controller.requestInstall(item)
                            com.zkwz.spatialstudio.catalog.StoreAction.NONE -> Unit
                        }
                    },
                    enabled = item.action != com.zkwz.spatialstudio.catalog.StoreAction.NONE &&
                        item.disabledReason == null && !starting,
                    tone = ManagementButtonTone.PRIMARY,
                ) { Text(if (starting) stringResource(R.string.management_starting) else actionLabel(item)) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(ManagementOutline))
            if (item.description.isNotBlank() || item.communityClient || item.notice.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.description.isNotBlank()) DetailSection(stringResource(R.string.management_intro),
                        item.description.replace(Regex("<[^>]+>"), " ").trim())
                    if (item.communityClient) StoreDetailNotice(stringResource(R.string.management_community_client))
                    if (item.notice.isNotBlank()) StoreDetailNotice(item.notice)
                }
            }
            if (item.usageInstructions.isNotBlank()) DetailSection(stringResource(R.string.management_instructions), item.usageInstructions)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.management_details), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ManagementInk)
                DetailInfo(stringResource(R.string.management_version),
                    (item.softwareVersion ?: item.version)?.takeIf(String::isNotBlank) ?: "—")
                DetailInfo(stringResource(R.string.management_source), item.packageNames.joinToString().ifEmpty { stringResource(R.string.management_local_entry) })
                item.license?.takeIf(String::isNotBlank)?.let { DetailInfo(stringResource(R.string.management_license), it) }
                item.homepage?.takeIf(String::isNotBlank)?.let { DetailInfo(stringResource(R.string.management_website), it) }
            }
            if (item.installed && !protectedPkg && item.packageNames.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick = { controller.requestRemove(item) }, enabled = !tx.inFlight,
                        tone = ManagementButtonTone.DANGER) { Text(stringResource(R.string.management_uninstall)) }
                    if (dataPolicy != null) {
                        ManagementButton(onClick = { controller.requestDataAction(item, ApplicationDataAction.REMOVE_DATA) },
                            enabled = !tx.inFlight, tone = ManagementButtonTone.DANGER) {
                            Text(stringResource(R.string.management_uninstall_data))
                        }
                        ManagementButton(onClick = { controller.requestDataAction(item, ApplicationDataAction.RESET) },
                            enabled = !tx.inFlight) { Text(stringResource(R.string.management_reset_app)) }
                    }
                }
            } else if (protectedPkg) {
                Text(stringResource(R.string.management_builtin_app), fontSize = 14.sp, color = StoreCaption)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    dataRequest?.takeIf { it.item.desktopId == item.desktopId }?.let { request ->
        BasicAlertDialog(onDismissRequest = { controller.applicationData.cancel(request.token) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (request.action == ApplicationDataAction.RESET) R.string.management_reset_app
                    else R.string.management_uninstall_data) + " · " + request.item.name, fontSize = 20.sp)
                Text(stringResource(R.string.management_clear_data_warning), fontSize = 15.sp)
                Text(stringResource(R.string.management_clear_data_scope), fontSize = 15.sp)
                if (request.action == ApplicationDataAction.RESET) Text(stringResource(R.string.management_reset_app_help), fontSize = 15.sp)
                if (dataPolicy != null && dataPolicy.desktopIds.size > 1) Text(stringResource(R.string.management_clear_data_suite), fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagementButton(onClick = { controller.applicationData.cancel(request.token) }) { Text(stringResource(R.string.management_cancel)) }
                    ManagementButton(onClick = { controller.applicationData.confirm(request.token) }, enabled = !tx.inFlight,
                        tone = ManagementButtonTone.DANGER) { Text(stringResource(R.string.management_clear_data_confirm)) }
                }
            }
        }
    }
}

@Composable
private fun StoreDetailNotice(text: String) {
    Text(text, fontSize = 14.sp, color = Color(0xFF925D60))
}

@Composable
private fun DetailSection(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ManagementInk)
        Text(body, fontSize = 16.sp, lineHeight = 26.sp, color = StoreCaption)
    }
}

@Composable
private fun DetailInfo(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, modifier = Modifier.width(64.dp), fontSize = 15.sp, color = StoreCaption)
        Text(value, modifier = Modifier.weight(1f), fontSize = 15.sp, color = ManagementInk)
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
        Text(stringResource(R.string.management_no_windows), fontSize = 16.sp, color = StoreCaption)
        return
    }
    val listState = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().managementScrollbar(listState).padding(end = 12.dp), state = listState) {
        items(active, key = { it.windowId.raw }) { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.description.split(" · ", limit = 3).let { parts ->
                            statusText(parts[0]) + " · " + statusText(parts[1]) +
                                parts.getOrNull(2)?.let { " · $it" }.orEmpty()
                        }, fontSize = 14.sp, color = StoreCaption)
                    }
                    ManagementButton(onClick = { graph.storeController.showWindow(item.windowId) }) { Text(stringResource(R.string.management_show_window)) }
                    ManagementButton(
                        enabled = item.canClose,
                        onClick = {
                            runCatching {
                                if (item.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX)
                                    graph.compositorHost.requestApplicationClose(item.windowId)
                                else graph.windowHost.closeWindow(item.windowId)
                            }
                        },
                    ) { Text(stringResource(R.string.management_close)) }
                    if (item.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX) {
                        ManagementButton(onClick = { forceConfirmation = item.windowId }) { Text(stringResource(R.string.management_force_quit)) }
                    }
                }
                if (forceConfirmation == item.windowId) {
                    Text(stringResource(R.string.management_force_warning), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ManagementButton(onClick = {
                            forceConfirmation = null
                            graph.compositorHost.forceStopApplication(item.windowId)
                        }) { Text(stringResource(R.string.management_force_confirm)) }
                        ManagementButton(onClick = { forceConfirmation = null }) { Text(stringResource(R.string.management_cancel)) }
                    }
                }
            }
        }
    }
}
