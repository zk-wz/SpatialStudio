package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spring as hoverSpring

/** Only the actual native hit's own raster publishes local mouse proximity. */
internal val LocalModelHoverRaster=staticCompositionLocalOf<ModelHostRaster?> {null}
internal class ModelHoverRegion(private val raster: ModelHostRaster?) {
    private var bounds by mutableStateOf(Rect.Zero)
    val hovered: Boolean by derivedStateOf {raster?.hoverPosition?.let {bounds.contains(it)}==true}
    fun update(coordinates: LayoutCoordinates) {bounds=coordinates.boundsInRoot()}
}
@Composable
internal fun rememberModelHoverRegion(): ModelHoverRegion {
    val raster=LocalModelHoverRaster.current
    return remember(raster) {ModelHoverRegion(raster)}
}

/** Native declarations for Shared; draw-recordable feedback for the Full Stage GPU counterpart. */
@Composable
fun Modifier.workspaceNavigationHover(): Modifier {
    val native=spatialHoverEffect {context ->
        animation(hoverSpring(dampingRatio=.65f,stiffness=400f)) {
            scale(if(context.isActive)1.04f else 1f)
            offset(x=0.dp,y=if(context.isActive)(-2).dp else 0.dp)
        }
    }
    if(LocalModelHoverRaster.current==null)return native
    val region=rememberModelHoverRegion()
    val progress by animateFloatAsState(if(region.hovered)1f else 0f,spring(dampingRatio=.65f,stiffness=400f),label="model-navigation-hover")
    val highlight=PicoTheme.colorScheme.lightenHover
    return native.onGloballyPositioned(region::update).drawWithContent {
        val amount=progress.coerceIn(0f,1f)
        val lift=2.dp.toPx()
        withTransform({translate(top=-lift*amount);scale(1f+.04f*amount,1f+.04f*amount)}) {
            this@drawWithContent.drawContent()
            drawRoundRect(highlight.copy(alpha=highlight.alpha*amount),cornerRadius=androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()))
        }
    }
}
