package com.zkwz.spatialstudio.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.catalog.StoreSource
import com.zkwz.spatialstudio.content.store.availableUpdate
import com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.platform.WineUpdate
import com.zkwz.spatialstudio.platform.WineUpdateStage
import com.zkwz.spatialstudio.content.store.StoreDirectoryIdentity
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdate
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdateStage
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import kotlinx.coroutines.delay

@Composable
internal fun StoreDirectoryRefreshButton(update: StoreDirectoryUpdate, fromSettings: Boolean = false) {
    val state by update.state.collectAsStateWithLifecycle()
    val label = if (fromSettings) R.string.management_check_center_update else R.string.management_check_store_update
    UpdateButton(stringResource(label), state.stage == StoreDirectoryUpdateStage.IDLE, state.nextCheckAt, fromSettings) {
        update.request(fromSettings)
    }
}

@Composable
internal fun WineVersionButton(graph: AppGraph, installed: Boolean) {
    val update = graph.wineUpdate
    val state by update.state.collectAsStateWithLifecycle()
    val workflow = graph.storeController.additionalCapabilities ?: return
    val capability by workflow.snapshot.collectAsStateWithLifecycle()
    val tx by graph.storeController.tx.collectAsStateWithLifecycle()
    val ready = !tx.inFlight && capability.phase == CapabilityInstallPhase.IDLE &&
        (state.stage == WineUpdateStage.IDLE || state.stage == WineUpdateStage.OFFER)
    if (installed) {
        UpdateButton(stringResource(R.string.management_check_wine_update), ready, state.nextCheckAt, fromSettings = true, request = update::request)
    } else {
        if (workspaceUsesRaster()) ModelPresentationFrame(ready)
        ManagementActionIconButton(
            painter = painterResource(R.drawable.ic_store_add_circle),
            contentDescription = stringResource(R.string.management_wine_install_title),
            fromSettings = true,
            enabled = ready,
            onClick = update::requestInstall,
        )
    }
}

@Composable
internal fun WineCheckFailurePrompt(update: WineUpdate) {
    val state by update.state.collectAsStateWithLifecycle()
    if (state.stage == WineUpdateStage.FAILED) {
        ManagementPrompt(stringResource(R.string.management_wine_update), update::dismissFailure,
            dismissLabel = stringResource(R.string.management_close)) {
            ManagementBody(stringResource(R.string.management_update_check_failed))
        }
    }
}

@Composable
internal fun StoreDirectoryUpdatePrompt(
    update: StoreDirectoryUpdate,
    store: StoreCatalogSnapshot,
    home: WineUpdate? = null,
    fromSettings: Boolean? = null,
) {
    val state by update.state.collectAsStateWithLifecycle()
    if (fromSettings != null && state.fromSettings != fromSettings) return
    if (home != null && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)) {
        val wine by home.state.collectAsStateWithLifecycle()
        if (wine.stage == WineUpdateStage.OFFER) {
            LaunchedEffect(update, home, wine) {
                update.awaitOpeningCheck()
                home.presentOnHome(wine)
            }
        }
    }
    val confirmation = state.stage == StoreDirectoryUpdateStage.AVAILABLE
    val message = when (state.stage) {
        StoreDirectoryUpdateStage.AVAILABLE -> stringResource(R.string.management_store_update_available)
        StoreDirectoryUpdateStage.CURRENT -> stringResource(R.string.management_update_current)
        StoreDirectoryUpdateStage.UPDATED -> stringResource(R.string.management_store_update_applied)
        StoreDirectoryUpdateStage.FAILED -> stringResource(R.string.management_update_check_failed)
        StoreDirectoryUpdateStage.APPLY_FAILED -> stringResource(R.string.management_store_update_failed)
        else -> return
    }
    val shown = state
    val dismiss = { update.dismiss(shown) }
    val (additions, updates) = remember(store, shown) {
        val items = if (shown.stage == StoreDirectoryUpdateStage.UPDATED) StoreLibrary.items(store) else emptyList()
        val available = items.filter { it.availableUpdate != null }.groupBy { it.packageNames }
        val added = items.filter { item ->
            item.source == StoreSource.DOWNLOAD && item.packageNames !in available &&
                StoreDirectoryIdentity(item.appId, item.desktopId, item.packageNames) in shown.addedEntries
        }.groupBy { it.packageNames }
        added.values to available.values
    }
    val hasChanges = additions.isNotEmpty() || updates.isNotEmpty()
    ManagementPrompt(
        title = stringResource(if (hasChanges) R.string.management_store_update_applied else R.string.management_store_update_title),
        onDismiss = dismiss,
        confirmLabel = if (confirmation) stringResource(R.string.management_store_update_confirm) else null,
        onConfirm = { update.confirm(shown) },
        dismissLabel = stringResource(when {
            confirmation -> R.string.management_cancel
            hasChanges -> R.string.management_confirm
            else -> R.string.management_close
        }),
    ) {
        if (!hasChanges) ManagementBody(message)
        if (additions.isNotEmpty()) {
            ManagementSubheading(stringResource(R.string.management_app_additions_title))
            for (group in additions) {
                ManagementBody(stringResource(R.string.management_app_addition_row, group.displayNames()))
            }
        }
        if (updates.isNotEmpty()) {
            ManagementSubheading(stringResource(R.string.management_app_updates_title))
            for (group in updates) {
                val item = group.first()
                ManagementBody(stringResource(R.string.management_app_update_row,
                    group.displayNames(), item.installedPackageVersion.orEmpty(), item.availableUpdate.orEmpty()))
            }
            ManagementBody(stringResource(R.string.management_app_update_steps))
        }
    }
}

private fun List<StoreItemSnapshot>.displayNames() = map { it.name }.distinct().joinToString(" / ")

@Composable
private fun UpdateButton(label: String, ready: Boolean, nextCheckAt: Long, fromSettings: Boolean, request: () -> Unit) {
    var cooled by remember(nextCheckAt) { mutableStateOf(nextCheckAt <= System.currentTimeMillis()) }
    LaunchedEffect(nextCheckAt) {
        while (!cooled) {
            delay(nextCheckAt - System.currentTimeMillis())
            cooled = nextCheckAt <= System.currentTimeMillis()
        }
    }
    val enabled = ready && cooled
    var turns by remember { mutableIntStateOf(0) }
    val rotation by animateFloatAsState(turns * 360f, tween(600), label = "store-update-rotation")
    if (workspaceUsesRaster()) ModelPresentationFrame(rotation, enabled)
    ManagementActionIconButton(
        fromSettings = fromSettings,
        painter = painterResource(R.drawable.ic_refresh),
        contentDescription = label,
        enabled = enabled,
        iconModifier = Modifier.rotate(rotation),
        onClick = { turns++; request() },
    )
}
