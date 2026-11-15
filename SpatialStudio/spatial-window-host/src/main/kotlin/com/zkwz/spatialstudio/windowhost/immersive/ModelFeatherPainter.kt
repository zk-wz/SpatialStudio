package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/** Full perspective sampling of the shared GPU-expanded/blurred caster contours. */
internal class ModelFeatherPainter {
    private val shader=ModelMaskShader()
    fun clear()=shader.clear()
    fun draw(scope: DrawScope,mask: ModelFeatherMask?) = with(scope) {
        if(mask==null){clear();return@with}
        drawRect(ShaderBrush(shader.shader(mask,size.width,size.height)),blendMode=BlendMode.DstOut)
    }
}

/**
 * The one live effect source for a Compose-produced window surface: occlusion mask, family
 * opacity and the shell's outer-edge fade. Every producer applies these at its final recording,
 * so application content never carries presentation effects.
 */
@Composable
internal fun ModelRasterEffects(raster: ModelHostRaster,visual: ModelOcclusionVisual,
    familyAlpha: ()->Float = {1f},edge: ()->ModelEdgeFade? = {null},alpha: ()->Float) {
    androidx.compose.runtime.SideEffect {
        raster.effects={ModelHostEffect(visual.mask,visual.previousMask,visual.maskBlend,alpha()*minOf(visual.alpha,familyAlpha()),edge())}
    }
}

@Composable
internal fun Modifier.modelOcclusionLayer(visual: ModelOcclusionVisual,raster: ModelHostRaster,familyAlpha: ()->Float = {1f},edge: ()->ModelEdgeFade? = {null},alpha: ()->Float): Modifier {
    val layer=rememberGraphicsLayer()
    ModelRasterEffects(raster,visual,familyAlpha,edge,alpha)
    androidx.compose.runtime.DisposableEffect(raster,layer) {onDispose {raster.releaseSource(layer)}}
    return onGloballyPositioned {raster.inputOrigin=it.positionInRoot()}.drawWithContent {
        ModelRenderTrace.section("ss.host.source") {layer.record {this@drawWithContent.drawContent()}}
        raster.draw(layer,size.width.toInt(),size.height.toInt(),this,layoutDirection)
    }
}
