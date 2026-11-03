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

@Composable
internal fun Modifier.modelOcclusionLayer(visual: ModelOcclusionVisual,raster: ModelHostRaster,familyAlpha: ()->Float = {1f},alpha: ()->Float): Modifier {
    val layer=rememberGraphicsLayer()
    return onGloballyPositioned {raster.inputOrigin=it.positionInRoot()}.drawWithContent {
        val opacity=alpha()*minOf(visual.alpha,familyAlpha())
        layer.record {this@drawWithContent.drawContent()}
        raster.draw(layer,size.width.toInt(),size.height.toInt(),this,layoutDirection,visual.mask,opacity,visual.previousMask,visual.maskBlend)
    }
}
