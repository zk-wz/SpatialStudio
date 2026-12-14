package com.zkwz.spatialstudio.content

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.BackendPolicy
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreSource
import com.zkwz.spatialstudio.content.onboarding.GuestAccountPrompt
import com.zkwz.spatialstudio.content.store.StoreAppIcon
import com.zkwz.spatialstudio.content.store.StoreController
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.content.onboarding.messageResource
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WorkspaceMode
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

@Composable
internal fun SharedHomePage(
    graph: AppGraph,
    store: StoreCatalogSnapshot,
    windows: Collection<WindowRecord>,
    reducedMotion: Boolean,
    windowContext: Context,
    recommendationSeed: Int,
    onBrowseApps: () -> Unit,
    onAppDetail: (String) -> Unit,
) {
    val recentApps by graph.recentApps.recent.collectAsStateWithLifecycle()
    val recentFiles by graph.recentFiles.recent.collectAsStateWithLifecycle()
    val files = store.installed.firstOrNull { it.source == StoreSource.BUILTIN && it.backend == BackendPolicy.HOST_FILES }
    val work = remember(store, windows, recentApps, recentFiles, recommendationSeed) {
        selectHomeWork(store, windows, recentApps, recentFiles, recommendationSeed)
    }
    LaunchedEffect(graph.recentFiles) { graph.recentFiles.refresh() }
    val scroll = rememberScrollState()
    val workspace by graph.windowHost.workspace.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val showArtwork = lifecycle.isAtLeast(Lifecycle.State.STARTED) &&
        workspace.mode == WorkspaceMode.SHARED
    val controller = graph.storeController
    Column(
        Modifier.fillMaxSize().workspaceScrollMotion(scroll).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        HomeHero(graph, reducedMotion, windowContext, workspace.switching, showArtwork, onBrowseApps,
            files?.let { item -> { controller.open(item); Unit } })
        if (workspace.error) ManagementBody(stringResource(R.string.workspace_switch_failed))
        if (work.items.isNotEmpty()) HomeWorkBar(work, controller, onAppDetail)
        HomeRuntimeNotice(graph)
        Spacer(Modifier.height(6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeHero(
    graph: AppGraph,
    reducedMotion: Boolean,
    windowContext: Context,
    switching: Boolean,
    showArtwork: Boolean,
    onBrowseApps: () -> Unit,
    onOpenFiles: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).backgroundMaterial(style = Material.Thin)
            .padding(start = 28.dp, end = 18.dp, top = 24.dp, bottom = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(0.55f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.app_name), color = PicoTheme.colorScheme.labelSecondary, fontSize = 15.sp)
            Text(
                stringResource(R.string.management_home_hero_title),
                color = PicoTheme.colorScheme.labelPrimary,
                fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 39.sp,
            )
            Text(stringResource(R.string.management_home_hero_body), color = PicoTheme.colorScheme.labelSecondary, fontSize = 15.sp)
            FlowRow(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ManagementButton(onBrowseApps, tone = ManagementButtonTone.PRIMARY) {
                    Text(stringResource(R.string.management_home_browse_apps))
                }
                ManagementButton(onClick = { onOpenFiles?.invoke() }, enabled = onOpenFiles != null) {
                    Text(stringResource(R.string.management_home_open_files))
                }
            }
        }
        SharedImmersiveEntry(graph, Modifier.weight(0.45f), windowContext, showArtwork, switching, reducedMotion)
    }
}

@Composable
private fun HomeWorkBar(work: HomeWork, controller: StoreController, onAppDetail: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ManagementSectionHeading(stringResource(if (work.continuing) R.string.management_home_continue else R.string.management_home_recommended))
        SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
            val gap = 12.dp.roundToPx()
            val cardConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val cards = ArrayList<Placeable>()
            var height = constraints.minHeight
            forEachFittingHomeCard(work.items.size, constraints.maxWidth, gap, measure = { index ->
                val item = work.items[index]
                subcompose(item) { HomeWorkAction(item, controller, onAppDetail) }.single().measure(cardConstraints)
            }, widthOf = { it.width }) { card ->
                cards.add(card)
                height = maxOf(height, card.height)
            }
            layout(constraints.maxWidth, height) {
                var x = 0
                for (card in cards) {
                    card.placeRelative(x, (height - card.height) / 2)
                    x += card.width + gap
                }
            }
        }
    }
}

@Composable
private fun HomeWorkAction(item: HomeWorkItem, controller: StoreController, onAppDetail: (String) -> Unit) {
    val name: String
    val app: StoreItemSnapshot?
    val icon: Int
    val action: String
    val onClick: () -> Unit
    when (item) {
        is HomeWorkItem.Window -> {
            name = item.name
            app = item.app
            icon = R.drawable.ic_tab_windows
            action = stringResource(R.string.management_show_window)
            onClick = { controller.showWindow(item.id) }
        }
        is HomeWorkItem.App -> {
            name = item.entry.name
            app = item.entry
            icon = R.drawable.ic_tab_apps
            if (item.entry.installed) {
                action = stringResource(R.string.management_home_open_item)
                onClick = { controller.open(item.entry) }
            } else {
                action = stringResource(R.string.management_home_view_details)
                onClick = { onAppDetail(item.entry.desktopId) }
            }
        }
        is HomeWorkItem.File -> {
            name = item.entry.name
            app = null
            icon = R.drawable.ic_recent_file
            action = stringResource(R.string.management_home_open_item)
            onClick = { controller.openGuestPath(item.entry.guestPath) }
        }
    }
    Row(
        Modifier.widthIn(max = 192.dp).clip(RoundedCornerShape(12.dp))
            .background(managementContentFill()).spatialHoverEffect()
            .clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (app != null) StoreAppIcon(app, controller, sizeDp = 28)
        else Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(28.dp), tint = PicoTheme.colorScheme.labelSecondary)
        Text(name, color = PicoTheme.colorScheme.labelPrimary, fontSize = 16.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HomeRuntimeNotice(graph: AppGraph) {
    val rootfs by graph.rootfsManager.snapshot.collectAsStateWithLifecycle()
    val workflow = graph.tools.rootfsInstall
    val install by workflow.snapshot.collectAsStateWithLifecycle()
    var accountPrompt by remember { mutableStateOf(false) }
    if (accountPrompt) GuestAccountPrompt(
        onDismiss = { accountPrompt = false },
        onConfirm = { account ->
            graph.rootfsManager.prepareNewAccount(account)
            accountPrompt = false
            workflow.request()
            workflow.confirm(workflow.snapshot.value.request)
        },
    )
    if (rootfs.state != RootfsState.READY || install.phase != RootfsInstallPhase.SUCCEEDED) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ManagementBody(stringResource(install.issue?.messageResource ?: when {
                install.phase == RootfsInstallPhase.UPDATE_CONFIRMATION || install.phase == RootfsInstallPhase.UPDATE_DEFERRED -> R.string.environment_update_available
                install.running -> R.string.management_home_runtime_pending
                else -> R.string.management_home_runtime_failed
            }))
            ManagementButton(onClick = {
                val phase = workflow.snapshot.value.phase
                if (phase == RootfsInstallPhase.FAILED && install.issue != null && rootfs.state == RootfsState.ABSENT) {
                    workflow.request()
                    workflow.confirm(workflow.snapshot.value.request)
                    return@ManagementButton
                }
                if (rootfs.state == RootfsState.READY && phase != RootfsInstallPhase.REFRESH_FAILED) {
                    workflow.prepareExisting()
                    return@ManagementButton
                }
                when (phase) {
                    RootfsInstallPhase.PREPARE_FAILED -> workflow.prepareExisting()
                    RootfsInstallPhase.REFRESH_FAILED -> workflow.retryRefresh()
                    else -> Unit
                }
                when (workflow.snapshot.value.phase) {
                    RootfsInstallPhase.IDLE, RootfsInstallPhase.FAILED, RootfsInstallPhase.CANCELLED -> accountPrompt = true
                    else -> Unit
                }
            }) { Text(stringResource(R.string.management_prepare_runtime)) }
        }
    }
}
