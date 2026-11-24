package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text

internal object PassthroughGuideLayout {
    val width = 316.dp
    val height = 108.dp
    const val widthM = .18f
}

@Composable
internal fun PassthroughDrawingGuide(scene: ImmersiveScene, drawing: PassthroughDrawing) {
    val raster = rememberModelHostRaster(scene, drawing, null, inputEnabled = false)
    val visual = remember { ModelOcclusionVisual() }
    ModelRasterScope(raster) {
        Row(Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { 1f }
            .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.model_environment_passthrough_draw_hint),
                modifier = Modifier.weight(1f), color = FileManagerColors.Ink, fontSize = 15.sp, lineHeight = 20.sp)
            Spacer(Modifier.size(112.dp, 72.dp)
                .background(FileManagerColors.Ink.copy(alpha = .10f), RoundedCornerShape(9.dp)))
        }
    }
}
