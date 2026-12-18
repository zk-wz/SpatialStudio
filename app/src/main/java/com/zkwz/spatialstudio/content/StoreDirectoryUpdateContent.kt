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
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.content.store.availableUpdate
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdate
import com.zkwz.spatialstudio.content.store.StoreDirectoryUpdateStage
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.WorkspaceToolbarIconButton
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import kotlinx.coroutines.delay

@Composable
internal fun StoreDirectoryUpdateContent(update: StoreDirectoryUpdate, store: StoreCatalogSnapshot) {
    StoreDirectoryUpdatePrompt(update, store)
    val state by update.state.collectAsStateWithLifecycle()
    var cooldownComplete by remember(update, state.nextCheckAt) { mutableStateOf(update.remainingMillis() == 0L) }
    LaunchedEffect(update, state.nextCheckAt) {
        var remaining = update.remainingMillis()
        cooldownComplete = remaining == 0L
        while (remaining > 0) {
            delay(remaining)
            remaining = update.remainingMillis()
        }
        cooldownComplete = true
    }
    StoreDirectoryRefreshButton(cooldownComplete && state.stage == StoreDirectoryUpdateStage.IDLE, update::request)
}

@Composable
internal fun StoreDirectoryUpdatePrompt(update: StoreDirectoryUpdate, store: StoreCatalogSnapshot) {
    val state by update.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (lifecycle.isAtLeast(Lifecycle.State.STARTED) && state.stage == StoreDirectoryUpdateStage.IDLE) {
        LaunchedEffect(update, state.nextCheckAt) {
            delay(update.dailyDelayMillis())
            update.checkIfDue()
        }
    }
    val confirmation = state.stage == StoreDirectoryUpdateStage.AVAILABLE
    val message = when (state.stage) {
        StoreDirectoryUpdateStage.AVAILABLE -> stringResource(R.string.management_store_update_available)
        StoreDirectoryUpdateStage.CURRENT -> stringResource(R.string.management_store_update_current)
        StoreDirectoryUpdateStage.UPDATED -> stringResource(R.string.management_store_update_applied)
        StoreDirectoryUpdateStage.FAILED -> stringResource(R.string.management_store_update_failed)
        else -> return
    }
    val shown = state
    val dismiss = { update.dismiss(shown) }
    val updates = if (shown.stage == StoreDirectoryUpdateStage.UPDATED) {
        remember(store) {
            StoreLibrary.items(store).filter { it.availableUpdate != null }.groupBy { it.packageNames }.values
        }
    } else emptyList()
    ManagementPrompt(
        title = stringResource(if (updates.isEmpty()) R.string.management_store_update_title else R.string.management_store_update_applied),
        onDismiss = dismiss,
        confirmLabel = if (confirmation) stringResource(R.string.management_store_update_confirm) else null,
        onConfirm = { update.confirm(shown) },
        dismissLabel = stringResource(when {
            confirmation -> R.string.management_cancel
            updates.isNotEmpty() -> R.string.management_confirm
            else -> R.string.management_close
        }),
    ) {
        if (updates.isEmpty()) ManagementBody(message) else {
            ManagementBody(stringResource(R.string.management_app_updates_intro))
            for (group in updates) {
                val item = group.first()
                ManagementBody(stringResource(R.string.management_app_update_row,
                    group.map { it.name }.distinct().joinToString(" / "), item.installedPackageVersion.orEmpty(),
                    item.availableUpdate.orEmpty()))
            }
        }
    }
}

@Composable
private fun StoreDirectoryRefreshButton(enabled: Boolean, request: () -> Unit) {
    var turns by remember { mutableIntStateOf(0) }
    val rotation by animateFloatAsState(turns * 360f, tween(600), label = "store-update-rotation")
    if (workspaceUsesRaster()) ModelPresentationFrame(rotation)
    WorkspaceToolbarIconButton(
        painter = painterResource(R.drawable.ic_refresh),
        contentDescription = stringResource(R.string.management_check_store_update),
        enabled = enabled,
        iconModifier = Modifier.rotate(rotation),
        onClick = { turns++; request() },
    )
}
