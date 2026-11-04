package com.zkwz.spatialstudio.environmentdemo

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.withTimeoutOrNull

/** No native 2D controls or AttachmentPanels: the whole visible workspace is custom ECS content. */
@Composable
internal fun EnvironmentDemoWindow(controls: EnvironmentDemoController) {
    val context = LocalContext.current
    val state by controls.state.collectAsStateWithLifecycle()
    val navigator = LocalSpatialNavigator.current
    val scene = remember(controls, navigator) { DemoModelWorkspace(controls, navigator) }
    var content by remember(scene) { mutableStateOf<SpatialViewContent?>(null) }
    var size by remember(scene) { mutableStateOf(IntSize.Zero) }
    DisposableEffect(scene) { onDispose { scene.close() } }
    LaunchedEffect(scene, content, size) {
        if (content == null || size.width <= 0 || size.height <= 0) return@LaunchedEffect
        if (withTimeoutOrNull(5_000) {
                while (!scene.configure(size)) withFrameNanos { }
                true
            } != true) scene.reportFailure("volume_bounds_not_ready")
    }
    SpatialView(Modifier.fillMaxSize().onSizeChanged { size = it }
        .pointerInput(scene) {
            detectSpatialTapGesture(context, TargetEntity.any(scene::isButton)) { scene.tap(it.targetEntity) }
        }.pointerInput(scene) {
            detectSpatialDragGesture(context, TargetEntity.any(scene::isHandle),
                onDragStart = { _, value -> scene.beginDrag(value.targetEntity) },
                onDragEnd = { scene.endDrag() }, onDragCancel = { scene.endDrag() },
                onDrag = scene::drag)
        }, initial = { value, _ -> scene.attach(value); content = value },
        update = { _, _ -> scene.render(state) })
}
