package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.ContainerResizeType

/**
 * Registers all non-default WindowContainers via the PICO DSL. Called once from
 * `mainApp` before `DefaultWindowContainer`.
 */
@Suppress("UNUSED_PARAMETER")
fun SpatialAppScope.registerSpatialContainers(host: SpatialWindowHost) {
    WindowContainer(
        id = WindowContainerSpecs.LINUX_WINDOW.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(960.dp, 540.dp),
        resizeType = ContainerResizeType.ContentSize,
        enableMaterialBackground = false,
        targetActivity = LinuxContainerActivity::class.java,
    ) {
        // Content intentionally unused: the custom Activity manages its own
        // SurfaceView (G1-verified pattern on device).
    }

    WindowContainer(
        id = WindowContainerSpecs.MEDIA_PLAYER.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(960.dp, 540.dp),
        resizeType = ContainerResizeType.ContentMinSize,
        enableMaterialBackground = false,
        targetActivity = MediaPlayerActivity::class.java,
    ) {
        (LocalContext.current as MediaPlayerActivity).PlayerContent()
    }

}
