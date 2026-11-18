package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Temporary Host content: an ordinary live/resizable window, with no Guest application. */
@Composable
internal fun ShellDebugWindow(host: SpatialWindowHost,id: WindowId) {
    val state by host.workspace.desktop.state.collectAsStateWithLifecycle()
    val member=state.canopy.firstOrNull {it.id==id}
    PicoTheme {
        ModelPresentationFrame(member)
        // design-style: opaque-root Existing Host content uses the shared workspace panel material.
        Column(Modifier.fillMaxSize().workspacePanelBackground(RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterVertically),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Text(stringResource(R.string.desktop_debug_window_title),style=PicoTheme.typography.titleMedium)
            member?.let { Text(stringResource(R.string.desktop_debug_window_span,it.width,it.height),
                style=PicoTheme.typography.bodyMedium) }
            Text(stringResource(R.string.desktop_canopy_operations_hint),style=PicoTheme.typography.bodyMedium)
        }
    }
}
