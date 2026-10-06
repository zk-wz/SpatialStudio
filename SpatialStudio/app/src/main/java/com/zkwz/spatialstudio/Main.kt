package com.zkwz.spatialstudio

import com.pico.spatial.ui.design.PicoTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.zkwz.spatialstudio.content.ManagementPage
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.registerSpatialContainers

fun mainApp(scope: SpatialAppScope, graph: AppGraph) = with(scope) {
    // Register non-default containers (linux-window) via the PICO DSL.
    registerSpatialContainers(graph.windowHost)

    // density is only valid here: SpatialApp.initialize() has run (launch is synchronous).
    graph.windowHost.validateSpecs(density.density)

    DefaultWindowContainer {
        val context = LocalContext.current
        DisposableEffect(context) {
            val binding = graph.windowHost.bindLauncherContext(context)
            onDispose { binding.close() }
        }
        PicoTheme { ManagementPage(graph) }
    }
}
