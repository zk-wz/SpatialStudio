package com.zkwz.spatialstudio.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.onboarding.EnvironmentUpdatePrompt
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.content.store.AdditionalCapabilityPrompt
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.HostSettingsDestination
import com.zkwz.spatialstudio.windowhost.WorkspaceHandGestureRecordingSurface

@Composable
internal fun ImmersiveSettingsWindow(graph: AppGraph, windowId: WindowId) {
    val preferences by graph.settings.snapshot.collectAsStateWithLifecycle()
    val navigator = rememberSettingsNavigator()
    DisposableEffect(graph.windowHost, windowId, navigator) {
        val route = graph.windowHost.bindHostSettingsDestinationHandler(windowId) { destination ->
            when (destination) {
                HostSettingsDestination.ADVANCED -> navigator.openAdvanced()
                HostSettingsDestination.GESTURES -> navigator.openGestures()
            }
        }
        val back = graph.windowHost.bindHostBackHandler(windowId, navigator::back)
        onDispose { back.close(); route.close() }
    }
    ImmersiveManagementWindow(graph, windowId, R.string.management_settings, attachments = {
        if (!navigator.route.advanced) ManagementNavigationAugment {
            val scroll = rememberScrollState()
            // The adaptive attachment bounds the SDK's own scrolling viewport.
            Box(Modifier.heightIn(max = 360.dp).workspaceScrollMotion(scroll)) {
                SettingsNavigationPanel(navigator.route.section, scrollState = scroll, onSelect = navigator::select)
            }
        }
        val workflow = graph.tools.rootfsInstall
        val install by workflow.snapshot.collectAsStateWithLifecycle()
        if (!EnvironmentUpdatePrompt(workflow, install)) {
            val store by graph.catalog.store.collectAsStateWithLifecycle()
            StoreDirectoryUpdatePrompt(graph.storeDirectoryUpdate, store, fromSettings = true)
            AdditionalCapabilityPrompt(graph.storeController, standalone = true)
            WineCheckFailurePrompt(graph.wineUpdate)
        }
        FontSizeNotice(graph)
    }, heading = { SettingsPageHeading(navigator) }, presentation = { WorkspaceHandGestureRecordingSurface(it) }) {
        com.zkwz.spatialstudio.windowhost.ModelPresentationFrame(navigator.route)
        if (preferences.ready || navigator.route.advanced) SettingsPage(graph, navigator)
        else ManagementBody(stringResource(R.string.management_loading_settings))
    }
}

@Composable
internal fun ImmersiveManagementWindow(
    graph: AppGraph, windowId: WindowId, titleResource: Int,
    attachments: @Composable () -> Unit = {}, showHeading: Boolean = true,
    heading: @Composable (String) -> Unit = { ManagementPageHeading(it) },
    presentation: @Composable (@Composable () -> Unit) -> Unit = { it() }, content: @Composable () -> Unit,
) {
    ManagementUi(graph) {
        val title = stringResource(titleResource)
        LaunchedEffect(windowId, title) { graph.windowHost.registry.updateTitle(windowId, title) }
        presentation {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (showHeading) heading(title)
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
            attachments()
        }
    }
}
