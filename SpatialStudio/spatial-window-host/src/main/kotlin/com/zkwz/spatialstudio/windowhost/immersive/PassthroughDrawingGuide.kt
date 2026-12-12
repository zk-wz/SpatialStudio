package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

internal object PassthroughGuideLayout {
    val width = 260.dp
    val height = 88.dp
    const val widthM = .148f
}

@Composable
internal fun PassthroughDrawingGuide(scene: ImmersiveScene, drawing: PassthroughDrawing) {
    val raster = rememberModelHostRaster(scene, drawing, null, inputEnabled = false)
    val visual = remember { ModelOcclusionVisual() }
    ModelRasterScope(raster) {
        Box(Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { 1f }
            .clip(RoundedCornerShape(16.dp)).workspaceClearGlassBackground(16.dp).padding(12.dp),
            contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.model_environment_passthrough_draw_hint),
                color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                style = PicoTheme.typography.bodySmall.copy(shadow = WidgetGlass.textShadow))
        }
    }
}
