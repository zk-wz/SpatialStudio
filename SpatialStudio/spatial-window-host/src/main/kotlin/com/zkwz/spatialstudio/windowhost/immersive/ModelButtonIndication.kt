package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.invalidateDraw
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** The native Button installs this at its own clickable node, inside its actual shape clip.
 * No extra measured box, fixed corner radius, content scaling or second hit region is added.
 */
@Composable
internal fun ModelButtonIndication(enabled: Boolean,content: @Composable ()->Unit) {
    val raster=LocalModelHoverRaster.current
    if(raster==null) {content();return}
    val colors=workspaceComponentColors()
    val indication=remember(raster,enabled,colors.lightenHover,colors.lightenPressed) {
        ModelButtonIndicationFactory(raster,enabled,colors.lightenHover,colors.lightenPressed)
    }
    CompositionLocalProvider(LocalIndication provides indication,content=content)
}

private class ModelButtonIndicationFactory(private val raster: ModelHostRaster,private val enabled: Boolean,
    private val hoverColor: Color,private val pressColor: Color): IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource)=ModelButtonIndicationNode(raster,enabled,hoverColor,pressColor,interactionSource)
    override fun equals(other: Any?)=this===other
    override fun hashCode()=java.lang.System.identityHashCode(this)
}

private class ModelButtonIndicationNode(private val raster: ModelHostRaster,private val enabled: Boolean,
    private val hoverColor: Color,private val pressColor: Color,private val interactions: InteractionSource):
    Modifier.Node(),DrawModifierNode,GlobalPositionAwareModifierNode {
    private val region=ModelHoverRegion(raster)
    private val hover=Animatable(0f)
    private val press=Animatable(0f)
    override fun onGloballyPositioned(coordinates: LayoutCoordinates)=region.update(coordinates)
    private fun frame() {if(isAttached){invalidateDraw();raster.requestFrame()}}
    override fun onAttach() {
        coroutineScope.launch {
            snapshotFlow {enabled && region.hovered}.collectLatest {active ->
                hover.animateTo(if(active)1f else 0f,tween(120)) {frame()}
            }
        }
        coroutineScope.launch {
            val held=mutableSetOf<PressInteraction.Press>()
            interactions.interactions.filter {it is PressInteraction}.collectLatest {event ->
                when(event) {
                    is PressInteraction.Press -> held+=event
                    is PressInteraction.Release -> held-=event.press
                    is PressInteraction.Cancel -> held-=event.press
                }
                press.animateTo(if(enabled && held.isNotEmpty())1f else 0f,tween(90)) {frame()}
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        // The enclosing native graphicsLayer clips both content and these overlays with
        // the same Shape and measured bounds, including size variants and custom corners.
        if(hover.value>0f)drawRect(hoverColor.copy(alpha=hoverColor.alpha*hover.value))
        if(press.value>0f)drawRect(pressColor.copy(alpha=pressColor.alpha*press.value))
    }
}
