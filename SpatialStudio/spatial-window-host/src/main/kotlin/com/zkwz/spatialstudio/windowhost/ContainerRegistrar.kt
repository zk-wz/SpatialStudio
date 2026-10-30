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
        id = WindowContainerSpecs.FILE_MANAGER.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(WindowContainerSpecs.FILE_MANAGER.widthDp.dp, WindowContainerSpecs.FILE_MANAGER.heightDp.dp),
        resizeType = ContainerResizeType.ContentMinSize,
        enableMaterialBackground = false,
        targetActivity = FileManagerActivity::class.java,
    ) { (LocalContext.current as FileManagerActivity).FilesContent() }
    WindowContainer(
        id = WindowContainerSpecs.SCREENSHOT_PIN.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(640.dp, 400.dp),
        resizeType = ContainerResizeType.ContentMinSize,
        enableMaterialBackground = false,
        targetActivity = ScreenshotPinActivity::class.java,
    ) {
        (LocalContext.current as ScreenshotPinActivity).PinContent()
    }
    WindowContainer(
        id = WindowContainerSpecs.LINUX_WINDOW.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(960.dp, 540.dp),
        resizeType = ContainerResizeType.ContentSize,
        enableMaterialBackground = false,
        targetActivity = LinuxContainerActivity::class.java,
    ) {
        (LocalContext.current as LinuxContainerActivity).LinuxContent()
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
