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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

@Composable
internal fun ImmersiveSettingsWindow(graph: AppGraph, windowId: WindowId) {
    val preferences by graph.settings.snapshot.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(SettingsSection.GENERAL) }
    ImmersiveManagementWindow(graph, windowId, R.string.management_settings, attachments = {
        ManagementNavigationAugment {
            val scroll = rememberScrollState()
            // The adaptive attachment bounds the SDK's own scrolling viewport.
            Box(Modifier.heightIn(max = 360.dp).workspaceScrollMotion(scroll)) {
                SettingsNavigationPanel(section, scrollState = scroll) { section = it }
            }
        }
        FontSizeNotice(graph)
    }) {
        if (preferences.ready) SettingsPage(graph, section)
        else ManagementBody(stringResource(R.string.management_loading_settings))
    }
}

@Composable
internal fun ImmersiveManagementWindow(
    graph: AppGraph, windowId: WindowId, titleResource: Int,
    attachments: @Composable () -> Unit = {}, showHeading: Boolean = true, content: @Composable () -> Unit,
) {
    ManagementUi(graph) {
        val title = stringResource(titleResource)
        LaunchedEffect(windowId, title) { graph.windowHost.registry.updateTitle(windowId, title) }
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (showHeading) ManagementPageHeading(title)
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
        attachments()
    }
}
