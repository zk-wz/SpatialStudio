package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.res.stringResource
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val system = androidx.compose.ui.platform.LocalConfiguration.current
    val language = preferences.values.displayLanguage
        ?: com.zkwz.spatialstudio.settings.DisplayLanguage.forSystem(system.locales[0])
    val configuration = remember(system, language) {
        android.content.res.Configuration(system).apply { setLocale(java.util.Locale.forLanguageTag(language.tag)) }
    }
    val localized = remember(context, configuration) { context.createConfigurationContext(configuration) }
    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalContext provides localized,
        androidx.compose.ui.platform.LocalConfiguration provides configuration,
    ) { ManagementContent(graph, navigator) }
}

@Composable
private fun ManagementContent(graph: AppGraph, navigator: ManagementNavigator) {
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
    LaunchedEffect(rootfs.state, rootfs.version, preferences.ready, preferences.values.displayLanguage, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]) { controller.refreshCatalog() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("SpatialStudio", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val tabScroll = rememberScrollState()
                Row(Modifier.weight(1f).managementScrollbar(tabScroll, horizontal = true).horizontalScroll(tabScroll).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tab in ManagementTab.entries.filter { it != ManagementTab.SETTINGS }) {
                        ManagementTopTab(stringResource(tab.labelResource), tab == route.tab, { navigator.select(tab) })
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.padding(bottom = 8.dp)) {
                    ManagementTopTab(stringResource(R.string.management_settings), route.tab == ManagementTab.SETTINGS, { navigator.select(ManagementTab.SETTINGS) })
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.weight(1f).fillMaxWidth()) {
                when (route.tab) {
                    ManagementTab.HOME -> HomePage(graph)
                    ManagementTab.APPS -> {
                        var retainedDetail by remember(route.detailDesktopId) { mutableStateOf<com.zkwz.spatialstudio.catalog.StoreItemSnapshot?>(null) }
                        val detailLibrary = library.filter {
                            if (category == StoreCategory.OTHER) it.source == com.zkwz.spatialstudio.catalog.StoreSource.LOCAL
                            else it.source != com.zkwz.spatialstudio.catalog.StoreSource.LOCAL
                        }
                        val detail = resolveManagementDetail(route.detailDesktopId, detailLibrary, retainedDetail)
                        LaunchedEffect(detail) { if (detail != null) retainedDetail = detail }
                        if (route.detailDesktopId != null && detail == null) {
                            ManagementButton(onClick = navigator::back) { Text(stringResource(R.string.management_back_apps)) }
                            Text(stringResource(R.string.management_app_changed), fontSize = 16.sp)
                        } else if (detail != null) StoreDetailPage(detail, controller, tx, navigator::back)
                        else AppCenter(store, controller, category, { category = it }, query, { query = it.take(80) }, { navigator.showDetail(it.desktopId) }, grid)
                    }
                    ManagementTab.WINDOWS -> Column(Modifier.fillMaxSize()) {
                        ManagementSectionHeading(stringResource(R.string.management_windows))
                        Spacer(Modifier.height(16.dp))
                        RunningPage(graph, windows.values, store.installed)
                    }
                    ManagementTab.UPDATES -> {
                        val scroll = rememberScrollState()
                        Column(Modifier.fillMaxSize().managementScrollbar(scroll).verticalScroll(scroll).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ManagementSectionHeading(stringResource(R.string.management_updates))
                            Text(stringResource(R.string.management_locked), fontSize = 16.sp, color = StoreCaption)
                        }
                    }
                    ManagementTab.SETTINGS -> if (preferences.ready) SettingsPage(graph, settingsSection, { settingsSection = it }) else Text(stringResource(R.string.management_loading_settings))
                    ManagementTab.ADVANCED -> AdvancedPage()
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
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().managementScrollbar(scroll).verticalScroll(scroll).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.management_welcome), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.management_home_intro), fontSize = 18.sp, color = StoreCaption)
        Text(stringResource(R.string.management_home_help), fontSize = 16.sp, color = StoreCaption)
        if (rootfs.state != com.zkwz.spatialstudio.rootfs.RootfsState.READY) {
            when {
                install.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.CONFIRMATION -> {
                    Text(stringResource(R.string.management_prepare_runtime), fontSize = 16.sp)
                    ManagementButton(onClick = { graph.tools.rootfsInstall.confirm(install.request) }) { Text(stringResource(R.string.management_confirm)) }
                    ManagementButton(onClick = { graph.tools.rootfsInstall.cancelConfirmation(install.request) }) { Text(stringResource(R.string.management_cancel)) }
                }
                install.running -> Text(stringResource(R.string.management_preparing_runtime), fontSize = 16.sp)
                else -> ManagementButton(onClick = { graph.tools.rootfsInstall.request() }) { Text(stringResource(R.string.management_prepare_runtime)) }
            }
        }
        if (install.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.REFRESH_FAILED) {
            ManagementButton(onClick = { graph.tools.rootfsInstall.retryRefresh() }) { Text(stringResource(R.string.management_retry_apps)) }
        }
    }
}
