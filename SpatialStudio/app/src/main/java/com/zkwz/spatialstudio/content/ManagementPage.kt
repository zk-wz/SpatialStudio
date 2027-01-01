package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import com.zkwz.spatialstudio.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceTabBar as TabBar
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.zkwz.spatialstudio.windowhost.WorkspaceAugment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.ViewPoint
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.content.onboarding.EnvironmentUpdatePrompt
import com.zkwz.spatialstudio.content.store.*
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.storage.permissionActivityResults
import com.zkwz.spatialstudio.settings.DisplayLanguage
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarHost
import com.zkwz.spatialstudio.windowhost.sharedCapable
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.flow.distinctUntilChanged

/** SpatialStudio management window; App Center owns only application browsing and actions. */
@Composable
fun ManagementPage(graph: AppGraph, navigator: ManagementNavigator = rememberManagementNavigator()) {
    val windowContext = LocalContext.current
    BindManagementDebugNavigation(navigator)
    ManagementUi(graph) { ManagementContent(graph, navigator, windowContext) }
}

@Composable
internal fun managementLocalizedContext(graph: AppGraph): android.content.Context {
    val preferences by graph.settings.snapshot.collectAsState()
    val context = LocalContext.current
    val system = LocalConfiguration.current
    val language = preferences.values.displayLanguage ?: DisplayLanguage.forSystem(system.locales[0])
    val configuration = remember(system, language) {
        android.content.res.Configuration(system).apply { setLocale(Locale.forLanguageTag(language.tag)) }
    }
    return remember(context, configuration) { context.createConfigurationContext(configuration) }
}

@Composable
internal fun ManagementUi(graph: AppGraph, content: @Composable () -> Unit) {
    val localized = managementLocalizedContext(graph)
    CompositionLocalProvider(
        LocalPermissionRegistry provides LocalContext.current.permissionActivityResults(),
        LocalContext provides localized,
        LocalConfiguration provides localized.resources.configuration,
    ) { ManagementTextStyle { WorkspaceSnackbarHost(content) } }
}

private val ManagementTab.tabLabelResource: Int
    get() = when (this) {
        ManagementTab.HOME -> R.string.management_tab_home
        ManagementTab.APPS -> R.string.management_tab_apps
        ManagementTab.WINDOWS -> R.string.management_tab_windows
        ManagementTab.SETTINGS -> R.string.management_tab_settings
    }

private val ManagementTab.iconResource: Int
    get() = when (this) {
        ManagementTab.HOME -> R.drawable.ic_tab_home
        ManagementTab.APPS -> R.drawable.ic_tab_apps
        ManagementTab.WINDOWS -> R.drawable.ic_tab_windows
        ManagementTab.SETTINGS -> com.zkwz.spatialstudio.windowhost.R.drawable.ic_navigation_settings
    }

// Both lists use registration order, labels and lifecycle, not focus or Surface generations.
internal fun sameManagementWindows(before: Collection<WindowRecord>, after: Collection<WindowRecord>): Boolean {
    if (before.size != after.size) return false
    val previous = before.iterator()
    return after.all { window ->
        val old = previous.next()
        old === window || (old.windowId == window.windowId && old.contentSource == window.contentSource &&
            old.parkedInFull == window.parkedInFull && old.state == window.state && old.appId == window.appId &&
            old.title == window.title && old.applicationName == window.applicationName)
    }
}

@Composable
internal fun managementWindows(graph: AppGraph): List<WindowRecord> {
    val source = graph.windowHost.registry.windows
    val records by remember(source) {
        source.distinctUntilChanged { before, after -> sameManagementWindows(before.values, after.values) }
    }.collectAsStateWithLifecycle(initialValue = source.value)
    return remember(records) { records.values.filter { it.sharedCapable } }
}

@Composable
private fun ManagementContent(graph: AppGraph, navigator: ManagementNavigator, windowContext: android.content.Context) {
    val preferences by graph.settings.snapshot.collectAsState()
    val store by graph.catalog.store.collectAsState()
    val controller = graph.storeController
    val installedOnly by controller.installedOnly.collectAsState()
    var category by rememberSaveable { mutableStateOf(StoreCategory.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val homeRecommendationSeed = rememberSaveable { Random.nextInt() }
    val homeCatalog = remember(store, homeRecommendationSeed) { HomeWorkCatalog(store, homeRecommendationSeed) }
    val settingsNavigator = rememberSettingsNavigator()
    BindManagementDebugSettings(settingsNavigator::select)
    val grid = rememberLazyStaggeredGridState()
    val route = navigator.route
    val listVisible = route.tab == ManagementTab.APPS && route.detailDesktopId == null
    StoreCatalogRefresh(graph)
    val workflow = graph.tools.rootfsInstall
    val install by workflow.snapshot.collectAsStateWithLifecycle()
    val runtimePending = install.phase == RootfsInstallPhase.CHECKING_UPDATE || EnvironmentUpdatePrompt(workflow, install)
    val showPermissions by graph.onboarding.showPermissions.collectAsState()
    if (!runtimePending) {
        if (showPermissions) FirstUsePermissions(graph, route.tab == ManagementTab.HOME)
        else {
            when {
                route.tab == ManagementTab.HOME -> StoreDirectoryUpdatePrompt(graph.storeDirectoryUpdate, store,
                    home = graph.wineUpdate.takeIf { install.canContinue })
                listVisible -> StoreDirectoryUpdatePrompt(graph.storeDirectoryUpdate, store)
                route.tab == ManagementTab.SETTINGS -> StoreDirectoryUpdatePrompt(graph.storeDirectoryUpdate, store,
                    fromSettings = true)
            }
            WineCheckFailurePrompt(graph.wineUpdate)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            run {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (route.tab == ManagementTab.SETTINGS) SettingsPageHeading(settingsNavigator)
                    else ManagementPageHeading(stringResource(route.tab.labelResource))
                    if (listVisible) {
                        StoreListControls(graph, installedOnly, query,
                            directoryUpdate = if (runtimePending) null else graph.storeDirectoryUpdate) { query = it }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (route.tab) {
                    ManagementTab.HOME -> SharedHomePage(
                        graph, homeCatalog, preferences.values.desktop.reducedMotion, windowContext,
                        onBrowseApps = { navigator.select(ManagementTab.APPS) },
                        onAppDetail = { desktopId ->
                            if (category == StoreCategory.OTHER) category = StoreCategory.ALL
                            navigator.select(ManagementTab.APPS)
                            navigator.showDetail(desktopId)
                        },
                    )
                    ManagementTab.APPS -> StoreManagementPage(store, controller, category, query, installedOnly,
                        grid, route.detailDesktopId, navigator::showDetail, navigator::back)
                    ManagementTab.WINDOWS -> RunningPage(graph, managementWindows(graph), store.installed)
                    ManagementTab.SETTINGS -> if (preferences.ready || settingsNavigator.route.advanced) SettingsPage(graph, settingsNavigator) else ManagementBody(stringResource(R.string.management_loading_settings))
                }
            }
        }
        StoreManagementFeedback(graph) {
            navigator.select(ManagementTab.SETTINGS)
            settingsNavigator.openAdvanced()
        }
        FontSizeNotice(graph)
        ManagementTabBar(route.tab) {
            settingsNavigator.back()
            navigator.select(it)
        }
        if (listVisible || (route.tab == ManagementTab.SETTINGS && preferences.ready && !settingsNavigator.route.advanced)) {
            ManagementNavigationAugment {
                if (listVisible) StoreCategoryPanel(category) { category = it }
                else SettingsNavigationPanel(settingsNavigator.route.section, onSelect = settingsNavigator::select)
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

@Composable
internal fun FontSizeNotice(graph: AppGraph) {
    val host = com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState.current
    LaunchedEffect(graph.settings) {
        graph.settings.fontSizeChanges.collect {
            host.show(message = { Text(stringResource(R.string.management_font_restart_notice)) },
                duration = com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration.Default)
        }
    }
}
