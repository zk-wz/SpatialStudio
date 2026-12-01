package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/**
 * The one live effect source for a Compose-produced window surface: occlusion mask, family
 * opacity and the shell's outer-edge fade. Every producer applies these at its final recording,
 * so application content never carries presentation effects.
 */
@Composable
internal fun ModelRasterEffects(raster: ModelHostRaster,visual: ModelOcclusionVisual,
    familyAlpha: ()->Float = {1f},edge: ()->ModelEdgeFade? = {null},
    hardOcclusion: ()->List<List<androidx.compose.ui.geometry.Offset>> = {emptyList()},alpha: ()->Float) {
    androidx.compose.runtime.SideEffect {
        raster.effects={ModelHostEffect(visual.mask,visual.previousMask,visual.maskBlend,alpha()*minOf(visual.alpha,familyAlpha()),edge(),hardOcclusion())}
    }
}

@Composable
internal fun Modifier.modelOcclusionLayer(visual: ModelOcclusionVisual,raster: ModelHostRaster,familyAlpha: ()->Float = {1f},edge: ()->ModelEdgeFade? = {null},
    hardOcclusion: ()->List<List<androidx.compose.ui.geometry.Offset>> = {emptyList()},onCommit: ()->Unit = {},alpha: ()->Float): Modifier {
    val layer=rememberGraphicsLayer()
    ModelRasterEffects(raster,visual,familyAlpha,edge,hardOcclusion,alpha)
    androidx.compose.runtime.DisposableEffect(raster,layer) {onDispose {raster.releaseSource(layer)}}
    return onGloballyPositioned {raster.inputOrigin=it.positionInRoot()}.drawWithContent {
        ModelRenderTrace.section("ss.host.source") {layer.record {this@drawWithContent.drawContent()}}
        raster.draw(layer,size.width.toInt(),size.height.toInt(),this,layoutDirection,onCommit)
    }
}
