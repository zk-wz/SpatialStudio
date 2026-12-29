package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.content.statusText
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementPrompt
import com.zkwz.spatialstudio.content.ManagementControlText
import com.zkwz.spatialstudio.content.ManagementSectionHeading
import com.zkwz.spatialstudio.content.ManagementSubheading
import com.zkwz.spatialstudio.content.ManagementTypography
import com.zkwz.spatialstudio.content.ManagementNavigationPanel
import com.zkwz.spatialstudio.content.managementScrollbar
import com.zkwz.spatialstudio.content.ManagementButtonTone
import com.zkwz.spatialstudio.content.ManagementOutline
import com.zkwz.spatialstudio.content.managementContentFill
import com.zkwz.spatialstudio.content.managementTitleStyle
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SideNavigation
import com.pico.spatial.ui.design.SideNavigationItem
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.AppCenterOnboarding
import com.zkwz.spatialstudio.windowhost.AppCenterLessonStep
import com.zkwz.spatialstudio.windowhost.appCenterLessonTarget
import kotlinx.coroutines.delay

@Composable
internal fun AppCenter(
    snapshot: StoreCatalogSnapshot,
    controller: StoreController,
    category: StoreCategory,
    query: String,
    onOpenDetail: (StoreItemSnapshot) -> Unit,
    gridState: LazyStaggeredGridState,
    installedOnly: Boolean = false,
    onboarding: AppCenterOnboarding?=null,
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
    val library = remember(snapshot) { StoreLibrary.items(snapshot) }
    val filtered = remember(library, category, committed, installedOnly) {
        StoreLibrary.filter(library, committed, category, installedOnly)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val firstDownload = !installedOnly && committed.isEmpty() && snapshot.catalogVersion.isBlank() &&
            snapshot.discover.none { it.source == com.zkwz.spatialstudio.catalog.StoreSource.DOWNLOAD }
        if (firstDownload) ManagementBody(stringResource(R.string.management_store_first_directory))
        if (filtered.isNotEmpty()) {
            Box(Modifier.fillMaxSize().appCenterLessonTarget(onboarding,AppCenterLessonStep.SCROLL)) {
                StoreAppGrid(filtered, controller, onOpenDetail = onOpenDetail, gridState = gridState,onboarding=onboarding)
            }
        } else if (!firstDownload) {
            ManagementBody(stringResource(R.string.management_no_matches))
        }
    }
}

/** Category navigation hosted in a window-attached Augment beside App Center. */
@Composable
fun StoreCategoryPanel(
    category: StoreCategory,
    onboarding: AppCenterOnboarding?=null,
    onCategoryChange: (StoreCategory) -> Unit,
) {
    ManagementNavigationPanel(visibleStoreCategories, category, onCategoryChange,
        icon = ::categoryIcon, label = { categoryLabel(it) },
        itemEnabled={onboarding==null || onboarding.ready && onboarding.step==AppCenterLessonStep.CATEGORY && it==StoreCategory.TOOLS},
        itemModifier={if(it==StoreCategory.TOOLS)Modifier.appCenterLessonTarget(onboarding,AppCenterLessonStep.CATEGORY) else Modifier})
}

private val visibleStoreCategories = listOf(
    StoreCategory.ALL,
    StoreCategory.OFFICE,
    StoreCategory.GRAPHICS,
    StoreCategory.MEDIA,
    StoreCategory.GAMES,
    StoreCategory.TOOLS,
    StoreCategory.SOCIAL,
    StoreCategory.DEVELOPMENT,
    StoreCategory.OTHER,
)

private fun categoryIcon(category: StoreCategory): Int = when (category) {
    StoreCategory.ALL -> R.drawable.store_category_all
    StoreCategory.OFFICE -> R.drawable.store_category_office
    StoreCategory.GRAPHICS -> R.drawable.store_category_graphics
    StoreCategory.MEDIA -> R.drawable.store_category_media
    StoreCategory.GAMES -> R.drawable.store_category_games
    StoreCategory.TOOLS -> R.drawable.store_category_tools
    StoreCategory.SOCIAL -> R.drawable.store_category_social
    StoreCategory.DEVELOPMENT -> R.drawable.store_category_development
    StoreCategory.OTHER -> R.drawable.store_category_other
}

@Composable
fun StoreDetailPage(
    item: StoreItemSnapshot,
    controller: StoreController,
) {
    val tx by controller.tx.collectAsStateWithLifecycle()
    val startingApps by controller.startingApps.collectAsStateWithLifecycle()
    val starting = item.action == com.zkwz.spatialstudio.catalog.StoreAction.OPEN && item.desktopId in startingApps
    com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(starting, tx.inFlight)
    val protectedPkg = item.source in setOf(com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN, com.zkwz.spatialstudio.catalog.StoreSource.REGISTERED_LOCAL) || item.packageNames.any { it in StoreController.PROTECTED_PACKAGES }
    val detailScroll = rememberScrollState()
    Column(Modifier.fillMaxSize().workspaceScrollMotion(detailScroll).managementScrollbar(detailScroll).verticalScroll(detailScroll).padding(end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StoreAppIcon(item, controller, sizeDp = 120)
                Column(Modifier.weight(1f).height(120.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text(item.name, style = managementTitleStyle(ManagementTypography.Heading),
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (item.summary.isNotBlank()) ManagementBody(item.summary,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    ManagementBody(categoryLabel(item.storeCategory),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(managementContentFill())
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
            Box(Modifier.fillMaxWidth().height(1.dp).background(
                if (workspaceUsesRaster()) ManagementOutline else PicoTheme.colorScheme.dividerLine))
            item.availableUpdate?.let { target ->
                DetailSection(stringResource(R.string.management_app_update_available),
                    stringResource(R.string.management_app_update_versions, item.installedPackageVersion.orEmpty(), target))
                ManagementBody(stringResource(R.string.management_app_update_steps))
            }
            if (item.installed && remember(controller, item) { controller.usesWine(item) }) {
                ManagementButton(onClick = controller::checkWineUpdate, enabled = !tx.inFlight && !starting) {
                    Text(stringResource(R.string.management_check_wine_update))
                }
            }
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
                ManagementSubheading(stringResource(R.string.management_details))
                DetailInfo(stringResource(R.string.management_version),
                    (item.softwareVersion ?: item.version)?.takeIf(String::isNotBlank) ?: "—")
                DetailInfo(stringResource(R.string.management_source),
                    if (item.managedAppImage) "AppImage" else item.packageNames.joinToString().ifEmpty { stringResource(R.string.management_local_entry) })
                item.license?.takeIf(String::isNotBlank)?.let { DetailInfo(stringResource(R.string.management_license), it) }
                item.homepage?.takeIf(String::isNotBlank)?.let { DetailInfo(stringResource(R.string.management_website), it) }
            }
            val removable = item.installed && !protectedPkg && (item.managedAppImage || item.packageNames.isNotEmpty())
            val shortcut = item.action == com.zkwz.spatialstudio.catalog.StoreAction.OPEN && item.disabledReason == null
            if (removable || shortcut) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (shortcut) ShortcutButton(item)
                    if (removable) UninstallButton(item, enabled = !tx.inFlight) { controller.requestRemove(item) }
                }
            }
            if (item.source == com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN) {
                ManagementBody(stringResource(R.string.management_builtin_app))
            }
            Spacer(Modifier.height(8.dp))
    }

}

@Composable
private fun UninstallButton(item: StoreItemSnapshot, enabled: Boolean, onUninstall: () -> Unit) {
    var confirming by remember(item.appId, item.desktopId, item.packageNames) { mutableStateOf(false) }
    val label = stringResource(R.string.management_uninstall)
    ManagementButton(onClick = { confirming = true }, enabled = enabled, tone = ManagementButtonTone.DANGER) {
        Text(label)
    }
    if (confirming) {
        ManagementPrompt(
            title = stringResource(R.string.management_uninstall_title),
            onDismiss = { confirming = false },
            confirmLabel = label,
            confirmTone = ManagementButtonTone.DANGER,
            confirmEnabled = enabled,
            dismissFirst = true,
            onConfirm = {
                confirming = false
                onUninstall()
            },
        ) {
            ManagementBody(stringResource(R.string.management_uninstall_question, item.name))
        }
    }
}

private val NoticeInk = Color(0xFF925D60) // design-style: fixed-figma-color legacy-notice-ink

@Composable
private fun StoreDetailNotice(text: String) {
    Text(text, fontSize = 14.sp, color = if (workspaceUsesRaster()) NoticeInk else PicoTheme.colorScheme.labelSecondary)
}

@Composable
private fun DetailSection(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ManagementSubheading(title)
        ManagementBody(body)
    }
}

@Composable
private fun DetailInfo(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ManagementBody(label, modifier = Modifier.width(64.dp))
        ManagementBody(value, modifier = Modifier.weight(1f))
    }
}

@Composable
fun RunningPage(
    graph: AppGraph,
    windows: Collection<WindowRecord>,
    installed: List<StoreItemSnapshot>,
) {
    val active = remember(windows, installed) { runningWindowItems(windows, installed) }
    val background by graph.backgroundApps.items.collectAsStateWithLifecycle(initialValue = emptyList())
    var forceConfirmation by remember { mutableStateOf<com.zkwz.spatialstudio.runtime.api.WindowId?>(null) }
    val listState = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().workspaceScrollMotion(listState).managementScrollbar(listState).padding(end = 12.dp), state = listState) {
        if (active.isEmpty()) item { ManagementBody(stringResource(R.string.management_no_windows)) }
        items(active, key = { it.windowId.raw }) { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ManagementSubheading(item.name)
                        ManagementBody(item.description.split(" · ", limit = 3).let { parts ->
                            statusText(parts[0]) + " · " + statusText(parts[1]) +
                                parts.getOrNull(2)?.let { " · $it" }.orEmpty()
                        })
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
                    ManagementBody(stringResource(R.string.management_force_warning))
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
        item {
            Spacer(Modifier.height(20.dp))
            ManagementSectionHeading(stringResource(R.string.management_background_apps))
        }
        if (background.isEmpty()) item { ManagementBody(stringResource(R.string.management_no_background_apps)) }
        items(background, key = { it.id }) { app ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TrayAppIcon(graph, app)
                ManagementSubheading(app.name, Modifier.weight(1f))
                if (app.canShow) ManagementButton(onClick = { graph.backgroundApps.show(app) }) {
                    Text(stringResource(R.string.management_show_window))
                }
                if (app.canQuit) ManagementButton(onClick = { graph.backgroundApps.quit(app) }) {
                    Text(stringResource(R.string.management_quit_app))
                }
            }
        }
    }
}
