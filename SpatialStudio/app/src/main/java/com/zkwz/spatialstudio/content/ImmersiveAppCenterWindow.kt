package com.zkwz.spatialstudio.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.catalog.StoreSource
import com.zkwz.spatialstudio.content.store.*
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.AppCenterOnboarding
import com.zkwz.spatialstudio.windowhost.AppCenterLessonStep
import com.zkwz.spatialstudio.windowhost.appCenterLessonTarget
import kotlinx.coroutines.flow.first
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton
import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors

@Composable
internal fun ImmersiveAppCenterWindow(graph: AppGraph, windowId: WindowId, openAdvanced: () -> Unit,onboarding: AppCenterOnboarding?=null) {
    val controller = graph.storeController
    val store by graph.catalog.store.collectAsStateWithLifecycle()
    val persistedInstalled by controller.installedOnly.collectAsStateWithLifecycle()
    var lessonInstalled by rememberSaveable {mutableStateOf(false)}
    val installedOnly=if(onboarding!=null)lessonInstalled else persistedInstalled
    var category by rememberSaveable { mutableStateOf(StoreCategory.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    val grid = rememberLazyStaggeredGridState()
    val step=onboarding?.step
    val ready=onboarding?.ready==true
    LaunchedEffect(category,installedOnly) {
        if(onboarding!=null && (category!=StoreCategory.ALL || installedOnly))grid.scrollToItem(0)
    }
    LaunchedEffect(onboarding,step,ready) {
        if(onboarding==null || step!=AppCenterLessonStep.SCROLL || !ready)return@LaunchedEffect
        val start=grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
        var scrolling=false
        snapshotFlow {Triple(grid.isScrollInProgress,grid.firstVisibleItemIndex,grid.firstVisibleItemScrollOffset)}.first { (moving,index,offset) ->
            if(moving)scrolling=true
            scrolling && !moving && (index to offset)!=start
        }
        onboarding.scrolled()
    }
    val back = { detailId = null }
    DisposableEffect(graph.windowHost, windowId) {
        val lease = graph.windowHost.bindHostBackHandler(windowId) {
            if (detailId == null) false else { back(); true }
        }
        onDispose { lease.close() }
    }
    ImmersiveManagementWindow(graph, windowId, R.string.management_apps, showHeading = false, attachments = {
        if (detailId == null) {
            ManagementNavigationAugment {
                StoreCategoryPanel(category,onboarding) {
                    category=it
                    onboarding?.categorySelected()
                }
            }
        }
        if(onboarding==null)StoreManagementFeedback(graph, openAdvanced)
    }) {
        StoreCatalogRefresh(graph)
        ModelPresentationFrame(store, installedOnly, category, query, detailId,step,ready)
        ManagementPageTransition(detailId, label = "app-center-page") { page ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (page != null) {
                        WorkspaceIconButton(onClick = back, modifier = Modifier.size(42.dp),
                            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Transparent,
                                contentColor = workspaceComponentColors().labelPrimary)) {
                            Icon(painterResource(R.drawable.management_back), stringResource(R.string.management_back_apps),
                                modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    ManagementPageHeading(stringResource(R.string.management_apps))
                    if (page == null) StoreListControls(controller, installedOnly, query,onboarding,
                        onInstalled={lessonInstalled=it;onboarding?.installedSelected()}) { query = it }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    StoreManagementPage(store, controller, category, query, installedOnly, grid,
                        page, { detailId = it }, back,onboarding)
                }
            }
        }
    }
}

/** List header shared by the Shared Space app center and its Full Space system window. */
@Composable
internal fun RowScope.StoreListControls(controller: StoreController, installedOnly: Boolean, query: String,
    onboarding: AppCenterOnboarding?=null,onInstalled: (Boolean)->Unit=controller::setInstalledOnly,onQuery: (String) -> Unit) {
    var refreshTick by remember { mutableIntStateOf(0) }
    val rotation by animateFloatAsState(refreshTick * 360f, tween(600), label = "refresh-rotation")
    ModelPresentationFrame(rotation)
    Spacer(Modifier.weight(1f))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ManagementBody(stringResource(R.string.management_installed))
        WorkspaceSwitch(checked = installedOnly, onCheckedChange = if(onboarding==null)controller::setInstalledOnly else onInstalled,
            modifier=Modifier.appCenterLessonTarget(onboarding,AppCenterLessonStep.INSTALLED),
            enabled=onboarding==null || onboarding.ready && onboarding.step==AppCenterLessonStep.INSTALLED)
    }
    Spacer(Modifier.width(16.dp))
    if(onboarding==null)StoreSearchField(query, { onQuery(it.take(80)) }, stringResource(R.string.management_search_apps), Modifier.width(240.dp))
    else Box(Modifier.width(240.dp).height(44.dp).background(ManagementSurface,RoundedCornerShape(10.dp)).padding(horizontal=12.dp),
        contentAlignment=Alignment.CenterStart) {ManagementBody(stringResource(R.string.management_search_apps))}
    Spacer(Modifier.width(8.dp))
    WorkspaceIconButton(onClick = { refreshTick++; controller.refreshCatalog() },enabled=onboarding==null,
        modifier = Modifier.size(44.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = workspaceComponentColors().fillTertiary,
            contentColor = workspaceComponentColors().labelPrimary)) {
        Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.management_refresh),
            modifier = Modifier.size(20.dp).rotate(rotation))
    }
}

@Composable
internal fun StoreManagementPage(store: StoreCatalogSnapshot, controller: StoreController,
    category: StoreCategory, query: String, installedOnly: Boolean, grid: LazyStaggeredGridState,
    detailId: String?, onDetail: (String) -> Unit, onBack: () -> Unit,onboarding: AppCenterOnboarding?=null) {
    if (detailId == null) {
        AppCenter(store, controller, category, query, { onDetail(it.desktopId) }, grid, installedOnly,onboarding)
        return
    }
    val library = remember(store) { StoreLibrary.items(store) }
    var retainedDetail by remember(detailId) { mutableStateOf<StoreItemSnapshot?>(null) }
    val detailLibrary = remember(library, category) {
        library.filter { if (category == StoreCategory.OTHER) it.source == StoreSource.LOCAL else it.source != StoreSource.LOCAL }
    }
    val detail = resolveManagementDetail(detailId, detailLibrary, retainedDetail)
    LaunchedEffect(detail) { if (detail != null) retainedDetail = detail }
    if (detail == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(stringResource(R.string.management_app_changed))
            ManagementButton(onClick = onBack) { Text(stringResource(R.string.management_back_apps)) }
        }
    } else StoreDetailPage(detail, controller)
}

@Composable
internal fun StoreCatalogRefresh(graph: AppGraph) {
    val rootfs by graph.rootfsManager.snapshot.collectAsStateWithLifecycle()
    val preferences by graph.settings.snapshot.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(rootfs.state, rootfs.version, preferences.ready, preferences.values.displayLanguage, locale) {
        graph.storeController.refreshCatalog()
    }
}

/** One window presents feedback from the single application-owned store controller. */
@Composable
internal fun StoreManagementFeedback(graph: AppGraph, openAdvanced: () -> Unit) {
    val controller = graph.storeController
    val tx by controller.tx.collectAsStateWithLifecycle()
    val feedback by controller.launchFeedback.collectAsStateWithLifecycle()
    ModelPresentationFrame(tx, feedback)
    StoreSnackbar(tx, feedback, controller)
    AdditionalCapabilityPrompt(controller)
    ChildProcessLimitPrompt(controller, openAdvanced)
    com.zkwz.spatialstudio.content.onboarding.EnvironmentUpdatePrompt(graph, dialog = { dismiss, content ->
        WorkspaceAlertDialog(dismiss, content)
    })
    com.zkwz.spatialstudio.content.onboarding.EnvironmentFailureRecovery(graph, dialog = { dismiss, content ->
        WorkspaceAlertDialog(dismiss, content)
    })
}
