package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction

/**
 * Registers all non-default WindowContainers via the PICO DSL. Called once from
 * `mainApp` before `DefaultWindowContainer`.
 */
@Suppress("UNUSED_PARAMETER")
fun SpatialAppScope.registerSpatialContainers(host: SpatialWindowHost) {
    WindowContainer(
        id = WindowContainerSpecs.SHARED_KEYBOARD.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(WindowContainerSpecs.SHARED_KEYBOARD.widthDp.dp,WindowContainerSpecs.SHARED_KEYBOARD.heightDp.dp),
        resizeType = ContainerResizeType.ContentSize,
        enableMaterialBackground = false,
        targetActivity = SharedKeyboardActivity::class.java,
    ) {
        (LocalContext.current as SharedKeyboardActivity).KeyboardContent {modifier,width,height ->
            modifier.windowConstraints(minWidth=width,maxWidth=width,minHeight=height,maxHeight=height)
        }
    }
    WindowContainer(
        id = WindowContainerSpecs.TRANSLATION.containerName,
        form = Form.Planar,
        defaultSize = WindowContainerSize(344.dp, 472.dp),
        resizeType = ContainerResizeType.ContentMinSize,
        enableMaterialBackground = false,
        targetActivity = TranslationActivity::class.java,
    ) { (LocalContext.current as TranslationActivity).TranslationContent { modifier, edge ->
        modifier.windowConstraints(minWidth = 300.dp + edge * 2, minHeight = 240.dp + edge * 2,
            maxWidth = translationMaxWidthDp.dp + edge * 2, maxHeight = 1200.dp + edge * 2)
    } }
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
        defaultResizeRestriction = ContainerResizeRestriction.UniformResizable,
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
        val density = LocalDensity.current
        (LocalContext.current as LinuxContainerActivity).LinuxContent { modifier, bounds ->
            with(density) {
                modifier.windowConstraints(
                    minWidth = bounds.minWidth.toDp(), maxWidth = bounds.maxWidth.toDp(),
                    minHeight = bounds.minHeight.toDp(), maxHeight = bounds.maxHeight.toDp(),
                )
            }
        }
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
