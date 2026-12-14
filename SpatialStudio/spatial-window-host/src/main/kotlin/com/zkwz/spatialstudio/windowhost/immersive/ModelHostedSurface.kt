package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Captured together by one producer; a late draw never borrows the current resize ticket. */
internal data class HostBodyFrame(val window: ModelWindow,val raster: ModelGeometry,val logical: ShellContentSize,val ticket: Long)

/** Raw UI recording; the final hardware canvas applies one mask/opacity to all child layers. */
internal val LocalModelHostFrameRequest=androidx.compose.runtime.staticCompositionLocalOf<()->Unit> {{}}

@Composable
internal fun ModelHostedSurface(scene: ImmersiveScene, window: ModelWindow) {
    remember(window) {window.hostBodyInitializations++}
    val view=LocalView.current
    DisposableEffect(window,view) {
        window.hostUiView=view
        onDispose {if(window.hostUiView===view)window.hostUiView=null}
    }
    val density=LocalDensity.current
    val renderDensity by remember(window,density) {derivedStateOf(structuralEqualityPolicy()) {
        androidx.compose.ui.unit.Density(window.producerDensity(density.density),density.fontScale)
    }}
    val raster=rememberModelHostRaster(scene,scene.contentKey(window.id),window.id)
    val layer=rememberGraphicsLayer()
    ModelRasterEffects(raster,window.occlusion,alpha={window.contentAlpha},edge={window.desktopEdgeFade})
    DisposableEffect(raster,layer) {onDispose {raster.releaseSource(layer)}}
    val sourceRevision=remember(window) {androidx.compose.runtime.mutableLongStateOf(0L)}
    val requestFrame: ()->Unit=remember(window) {{sourceRevision.longValue++;Unit}}
    val source=remember(window) {ModelPanelSourceSpace(scene.contentKey(window.id))}
    val panelContext=remember(window) {ModelPanelContext(scene.panels,window.id,window,source=source)}
    // A ticket or physical-scale change can need a fresh draw, not a new business layout.
    val pixels by remember(window) {derivedStateOf(structuralEqualityPolicy()) {
        val g=window.hostFrame.raster
        androidx.compose.ui.unit.IntSize(g.widthPx,g.heightPx)
    }}
    ModelRasterScope(raster) {
        CompositionLocalProvider(LocalDensity provides renderDensity,LocalHostDragScrollEnabled provides scene.dragScrollEnabled,LocalModelHostFrameRequest provides requestFrame,LocalModelPanelContext provides panelContext) {
            Box(Modifier.modelMeasureTrace("ss.host.body.measure").layout { measurable, constraints ->
                val size=pixels
                val width=size.width.coerceIn(constraints.minWidth,constraints.maxWidth)
                val height=size.height.coerceIn(constraints.minHeight,constraints.maxHeight)
                val body=measurable.measure(Constraints.fixed(width,height))
                layout(width,height) {body.place(0,0)}
            }.onGloballyPositioned {source.update(it);raster.inputOrigin=it.positionInRoot()}.pointerInput(scene, window.id) {
                awaitPointerEventScope {
                    // The press this surface already accepted owns its own Move/Up: a readiness or
                    // exposure flip must never consume the terminal event of a live click.
                    var ownedPointer: Long?=null
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if(event.changes.any {it.isConsumed})continue
                        val owned=ownedPointer
                        val ownedChange=owned?.let {id ->event.changes.firstOrNull {it.id.value==id}}
                        if(ownedChange!=null) {
                            if(!ownedChange.pressed)ownedPointer=null
                            if(event.changes.any {it.pressed && !it.previousPressed})scene.panels.dismissOutside(window.id,null)
                            continue
                        }
                        if (scene.panels.modal(window.id) || window.resizePhase!=ModelResizeMotion.Phase.IDLE || !window.contentInteractive) {
                            if(event.changes.any {it.pressed && !it.previousPressed})
                                scene.inputRejected("host_body_blocked",window.id,
                                    "modal=${scene.panels.modal(window.id)},phase=${window.resizePhase}," +
                                        "ready=${window.contentInteractive},visible=${window.hostBodyVisible}")
                            event.changes.forEach { it.consume() }
                        }
                        else if (event.changes.any { it.pressed && !it.previousPressed }) {
                            ownedPointer=event.changes.first {it.pressed && !it.previousPressed}.id.value
                            scene.activate(window.id)
                        }
                        if(event.changes.any {it.pressed && !it.previousPressed})scene.panels.dismissOutside(window.id,null)
                    }
                }
            }) {
                Box(Modifier.fillMaxSize().drawWithContent {
                    // ViewLink forwards the proxy's pose, not ECS opacity. Fade the actual recorded UI.
                    // Record even at zero opacity; the matching content display-list must exist before reveal.
                    sourceRevision.longValue // A GPU-producing child can invalidate presentation without recomposing business UI.
                    ModelRenderTrace.section("ss.host.source") {layer.record {this@drawWithContent.drawContent()}}
                    val frame=window.hostFrame
                    val width=size.width.toInt();val height=size.height.toInt()
                    window.hostDrawWidth=width;window.hostDrawHeight=height
                    if(width==frame.raster.widthPx && height==frame.raster.heightPx)
                        raster.draw(layer,width,height,this,layoutDirection,bodyFrame=frame)
                }) {
                    ModelEditorContent(scene,window.id,source,requestFrame) {window.hostContent?.invoke()}
                }
            }
        }
    }
}
