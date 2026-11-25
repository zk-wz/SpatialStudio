package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.workspaceControlFeedback
import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import com.zkwz.spatialstudio.R
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.SnackbarHost
import com.zkwz.spatialstudio.windowhost.WorkspaceTabBar as TabBar
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.zkwz.spatialstudio.windowhost.WorkspaceAugment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.ViewPoint
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.content.store.*
import com.zkwz.spatialstudio.platform.AppGraph

/** SpatialStudio management window; App Center owns only application browsing and actions. */
@Composable
fun ManagementPage(graph: AppGraph, navigator: ManagementNavigator = rememberManagementNavigator(), modelHosted: Boolean = false) {
    BindManagementDebugNavigation(navigator)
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
    ) { ManagementTextStyle { com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarHost {ManagementContent(graph, navigator, modelHosted)} } }
}

private val ManagementTab.tabLabelResource: Int
    get() = when (this) {
        ManagementTab.HOME -> R.string.management_tab_home
        ManagementTab.APPS -> R.string.management_tab_apps
        ManagementTab.WINDOWS -> R.string.management_tab_windows
        ManagementTab.UPDATES -> R.string.management_tab_updates
        ManagementTab.ADVANCED -> R.string.management_tab_advanced
        ManagementTab.SETTINGS -> R.string.management_tab_settings
    }

private val ManagementTab.iconResource: Int
    get() = when (this) {
        ManagementTab.HOME -> R.drawable.ic_tab_home
        ManagementTab.APPS -> R.drawable.ic_tab_apps
        ManagementTab.WINDOWS -> R.drawable.ic_tab_windows
        ManagementTab.UPDATES -> R.drawable.ic_tab_updates
        ManagementTab.ADVANCED -> R.drawable.ic_tab_advanced
        ManagementTab.SETTINGS -> R.drawable.ic_tab_settings
    }

@Composable
private fun ManagementContent(graph: AppGraph, navigator: ManagementNavigator, modelHosted: Boolean) {
    val preferences by graph.settings.snapshot.collectAsState()
    val store by graph.catalog.store.collectAsState()
    val tx by graph.storeController.tx.collectAsState()
    val feedback by graph.storeController.launchFeedback.collectAsState()
    val windows by graph.windowHost.registry.windows.collectAsState()
    val rootfs by graph.rootfsManager.snapshot.collectAsState()
    val controller = graph.storeController
    val installedOnly by controller.installedOnly.collectAsState()
    var category by rememberSaveable { mutableStateOf(StoreCategory.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var settingsSection by rememberSaveable { mutableStateOf(SettingsSection.GENERAL) }
    BindManagementDebugSettings { settingsSection = it }
    val grid = rememberLazyStaggeredGridState()
    val route = navigator.route
    val library = remember(store) { StoreLibrary.items(store) }
    val listVisible = route.tab == ManagementTab.APPS && route.detailDesktopId == null
    var refreshTick by remember { mutableIntStateOf(0) }
    val refreshRotation by animateFloatAsState(
        targetValue = refreshTick * 360f,
        animationSpec = tween(durationMillis = 600),
        label = "refresh-rotation",
    )
    LaunchedEffect(rootfs.state, rootfs.version, preferences.ready, preferences.values.displayLanguage, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]) { controller.refreshCatalog() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            run {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    ManagementPageHeading(stringResource(route.tab.labelResource))
                    if (listVisible) {
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ManagementBody(stringResource(R.string.management_installed))
                            Switch(checked = installedOnly, onCheckedChange = controller::setInstalledOnly)
                        }
                        Spacer(Modifier.width(16.dp))
                        StoreSearchField(query, { query = it.take(80) }, stringResource(R.string.management_search_apps), Modifier.width(240.dp))
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                refreshTick += 1
                                controller.refreshCatalog()
                            },
                            modifier = Modifier.size(44.dp),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().fillTertiary,
                                contentColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary,
                            ),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_refresh),
                                contentDescription = stringResource(R.string.management_refresh),
                                modifier = Modifier.size(20.dp).rotate(refreshRotation),
                            )
                        }
                    }
                    if(route.tab == ManagementTab.HOME)Spacer(Modifier.weight(1f))
                    // Keep platform exit handling composed on every page; only Home owns the entry.
                    WorkspaceModeButton(graph, showEntry = route.tab == ManagementTab.HOME)
                }
                Spacer(Modifier.height(16.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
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
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ManagementBody(stringResource(R.string.management_app_changed))
                                ManagementButton(onClick = navigator::back) { Text(stringResource(R.string.management_back_apps)) }
                            }
                        } else if (detail != null) StoreDetailPage(detail, controller, tx)
                        else AppCenter(store, controller, category, { category = it }, query, { navigator.showDetail(it.desktopId) }, grid, installedOnly)
                    }
                    ManagementTab.WINDOWS -> RunningPage(graph, windows.values, store.installed)
                    ManagementTab.UPDATES -> {
                        val scroll = rememberScrollState()
                        Column(Modifier.fillMaxSize().workspaceScrollMotion(scroll).managementScrollbar(scroll).verticalScroll(scroll).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ManagementBody(stringResource(R.string.management_locked))
                        }
                    }
                    ManagementTab.SETTINGS -> if (preferences.ready) SettingsPage(graph, settingsSection) else Text(stringResource(R.string.management_loading_settings))
                    ManagementTab.ADVANCED -> AdvancedPage()
                }
            }
        }
        // Transient store feedback stays in the main window, above the ornament toolbar.
        StoreSnackbar(tx, feedback, controller)
        com.zkwz.spatialstudio.content.store.AdditionalCapabilityPrompt(controller)
        ChildProcessLimitPrompt(controller) { navigator.select(ManagementTab.ADVANCED) }
        FontSizeNotice(graph)
        com.zkwz.spatialstudio.content.onboarding.EnvironmentUpdatePrompt(graph, dialog = { dismiss, content ->
            com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog(dismiss, content)
        })
        com.zkwz.spatialstudio.content.onboarding.EnvironmentFailureRecovery(graph, dialog = { dismiss, content ->
            com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog(dismiss, content)
        })
        ManagementTabBar(route.tab) { navigator.select(it) }
        if (listVisible || (route.tab == ManagementTab.SETTINGS && preferences.ready)) {
            WorkspaceAugment(
                anchor = NormalizedPoint3D.Left,
                alignment = AugmentContentAlignment.CenterRight,
                offset = DpOffset3D(x = (-16).dp, y = 0.dp, z = 0.dp),
                cornerRadius = 20.dp,
                enableMaterialBackground = true,
            ) {
                if (listVisible) StoreCategoryPanel(category) { category = it }
                else SettingsNavigationPanel(settingsSection) { settingsSection = it }
            }
        }
        if (route.detailDesktopId != null) {
            WorkspaceAugment(
                anchor = NormalizedPoint3D.TopLeft,
                alignment = AugmentContentAlignment.BottomLeft,
                offset = DpOffset3D(x = 8.dp, y = (-16).dp, z = 0.dp),
                cornerRadius = 24.dp,
                enableMaterialBackground = true,
            ) {
                IconButton(
                    onClick = navigator::back,
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Transparent, // design-style: fixed-figma-color transparent
                        contentColor = com.zkwz.spatialstudio.windowhost.workspaceComponentColors().labelPrimary,
                    ),
                ) {
                    Icon(painterResource(R.drawable.management_back),
                        contentDescription = stringResource(R.string.management_back_apps),
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Global module navigation lives outside the main window as a TabBar ornament. */
@Composable
private fun ManagementTabBar(selected: ManagementTab, onSelect: (ManagementTab) -> Unit) {
    TabBar(followViewpoints = setOf(ViewPoint.Front, ViewPoint.Left)) {
        for (tab in ManagementTab.entries) {
            item(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                mainContent = { Icon(painterResource(tab.iconResource), contentDescription = null, modifier = Modifier.size(24.dp)) },
                supportContent = { Text(stringResource(tab.tabLabelResource), fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomePage(graph: AppGraph) {
    val store by graph.catalog.store.collectAsState()
    val recentApps by graph.recentApps.recent.collectAsState()
    val recentFiles by graph.recentFiles.recent.collectAsState()
    val rootfs by graph.rootfsManager.snapshot.collectAsState()
    val install by graph.tools.rootfsInstall.snapshot.collectAsState()
    var accountPrompt by remember { mutableStateOf(false) }
    if (accountPrompt) com.zkwz.spatialstudio.content.onboarding.GuestAccountPrompt(
        onDismiss = { accountPrompt = false },
        onConfirm = { account ->
            graph.rootfsManager.prepareNewAccount(account)
            accountPrompt = false
            val workflow = graph.tools.rootfsInstall
            workflow.request()
            workflow.confirm(workflow.snapshot.value.request)
        },
    )
    val listState = rememberLazyListState()
    val apps = remember(recentApps, store.installed) {
        recentApps.mapNotNull { entry -> store.installed.firstOrNull { it.desktopId == entry.desktopId } }.take(8)
    }
    LaunchedEffect(Unit) { graph.recentFiles.refresh() }
    LazyColumn(
        modifier = Modifier.fillMaxSize().workspaceScrollMotion(listState).managementScrollbar(listState),
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (rootfs.state != com.zkwz.spatialstudio.rootfs.RootfsState.READY ||
            install.phase != com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.SUCCEEDED) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ManagementBody(
                        stringResource(
                            if (install.cacheUnavailable) R.string.environment_cache_unavailable
                            else if (install.phase in setOf(com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.UPDATE_CONFIRMATION,
                                    com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.UPDATE_DEFERRED)) R.string.environment_update_available
                            else if (install.running) R.string.management_home_runtime_pending
                            else R.string.management_home_runtime_failed,
                        ),
                    )
                    ManagementButton(onClick = {
                        val workflow = graph.tools.rootfsInstall
                        if (rootfs.state == com.zkwz.spatialstudio.rootfs.RootfsState.READY &&
                            workflow.snapshot.value.phase != com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.REFRESH_FAILED) {
                            workflow.prepareExisting()
                            return@ManagementButton
                        }
                        if (workflow.snapshot.value.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.PREPARE_FAILED) {
                            workflow.prepareExisting()
                        } else if (workflow.snapshot.value.phase == com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.REFRESH_FAILED) {
                            workflow.retryRefresh()
                        }
                        if (workflow.snapshot.value.phase in setOf(
                                com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.IDLE,
                                com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.FAILED,
                                com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.CANCELLED,
                            )) {
                            accountPrompt = true
                        }
                    }) { Text(stringResource(R.string.management_prepare_runtime), fontSize = 13.sp) }
                }
            }
        }
        item {
            ManagementSectionHeading(stringResource(R.string.management_recent_apps))
        }
        item {
            if (apps.isEmpty()) {
                ManagementBody(stringResource(R.string.management_no_recent_apps))
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    apps.forEach { item ->
                        Row(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(CircleShape)
                                .background(ManagementSurface)
                                .clickable { graph.storeController.open(item) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StoreAppIcon(item, graph.storeController, sizeDp = 20)
                            Spacer(Modifier.width(7.dp))
                            ManagementBody(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item {
            ManagementSectionHeading(stringResource(R.string.management_recent_files))
        }
        if (recentFiles.isEmpty()) {
            item {
                ManagementBody(stringResource(R.string.management_no_recent_files))
            }
        } else {
            items(recentFiles, key = { it.guestPath }) { file ->
                RecentFileRow(file, onOpen = { graph.storeController.openGuestPath(file.guestPath) })
            }
        }
    }
}

@Composable
private fun RecentFileRow(file: com.zkwz.spatialstudio.content.onboarding.RecentFile, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .width(500.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ManagementSurface)
            .border(1.dp, ManagementOutline, RoundedCornerShape(10.dp))
            .workspaceControlFeedback().clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_recent_file),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            ManagementBody(file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val whenText = if (file.openedAt > 0L) {
                DateUtils.getRelativeTimeSpanString(file.openedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            } else ""
            ManagementBody(
                listOf(file.folder, whenText).filter { it.isNotBlank() }.joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FontSizeNotice(graph: AppGraph) {
    val host = com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState.current
    LaunchedEffect(graph.settings) {
        graph.settings.fontSizeChanges.collect {
            host.show(message = { Text(stringResource(R.string.management_font_restart_notice)) },
                duration = com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration.Default)
        }
    }
}
