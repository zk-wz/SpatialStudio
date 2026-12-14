package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Modifier
import com.pico.spatial.ui.design.ButtonColors
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.ColorScheme
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.defaultColorScheme

/** Component-color adapter only: never replaces PicoTheme/LocalColorScheme or global Vibrant config. */
@Composable
fun workspaceComponentColors(): ColorScheme = if(LocalModelHoverRaster.current!=null) {
    remember {defaultColorScheme()}
} else PicoTheme.colorScheme

@Composable
fun workspaceButtonColors(): ButtonColors {
    val colors=workspaceComponentColors()
    return ButtonDefaults.buttonColors(containerColor=colors.fillPrimary,contentColor=colors.labelPrimaryLight)
}

/** Rendering context must not overwrite business typography or inherited foreground colors. */
@Composable
internal fun ModelRasterScope(raster: ModelHostRaster,content: @Composable () -> Unit) {
    val request=remember(raster) {{raster.requestFrame()}}
    CompositionLocalProvider(LocalModelHoverRaster provides raster,LocalModelHostFrameRequest provides request) {
        // Existing attachment focus stays in place; preview never creates an editor or a focus target.
        Box(Modifier.onPreviewKeyEvent {raster.scene.dispatchKeyboardEvent(it.nativeKeyEvent)},propagateMinConstraints=true) {content()}
    }
}

/** A changed descendant display-list does not itself submit our independent HardwareRenderer. */
@Composable
fun ModelPresentationFrame(vararg values: Any?) {
    val request=LocalModelHostFrameRequest.current
    LaunchedEffect(request,*values) {request()}
}

/** The Stage's raster needs frames while a Compose-only transition changes pixels. */
@Composable
fun ModelAnimationFrames(running: Boolean) {
    if (LocalModelHoverRaster.current == null) return
    val request = LocalModelHostFrameRequest.current
    LaunchedEffect(running, request) {
        request()
        if (running) while (true) withFrameNanos { request() }
    }
}

/** Add recorded feedback to built-in controls only when they are presented by a model raster. */
@Composable
fun Modifier.workspaceControlFeedback(enabled: Boolean=true): Modifier = if(LocalModelHoverRaster.current==null)this else workspaceNavigationHover(enabled,nativeEffect=false)

@Composable
fun workspaceUsesRaster()=LocalModelHoverRaster.current!=null
