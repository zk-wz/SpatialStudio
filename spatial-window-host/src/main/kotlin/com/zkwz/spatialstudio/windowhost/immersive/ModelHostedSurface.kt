package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Box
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
    val densityPx by remember(window,density.density) {derivedStateOf(structuralEqualityPolicy()) {
        window.producerDensity(density.density)
    }}
    val raster=rememberModelHostRaster(scene,scene.contentKey(window.id),window.id)
    val layer=rememberGraphicsLayer()
    ModelRasterEffects(raster,window.occlusion,alpha={window.contentAlpha},edge={window.desktopEdgeFade})
    DisposableEffect(raster,layer) {onDispose {raster.releaseSource(layer)}}
    val source=remember(window) {ModelPanelSourceSpace(scene.contentKey(window.id))}
    val panelContext=remember(window) {ModelPanelContext(scene.panels,window.id,window,source=source)}
    // A ticket or physical-scale change can need a fresh draw, not a new business layout.
    val pixels by remember(window) {derivedStateOf(structuralEqualityPolicy()) {
        val g=window.hostFrame.raster
        androidx.compose.ui.unit.IntSize(g.widthPx,g.heightPx)
    }}
    // The raster, input and recording share a single fixed-size Box. Keep the modifier
    // chain outside the static LocalDensity provider: changing density already invalidates
    // the actual business tree and need not also replace its layout and input callbacks.
    val bodyModifier=remember(scene,window,raster,source,layer) {
        Modifier
            .layout { measurable, constraints ->
                val size=pixels
                val width=size.width.coerceIn(constraints.minWidth,constraints.maxWidth)
                val height=size.height.coerceIn(constraints.minHeight,constraints.maxHeight)
                val body=ModelRenderTrace.section("ss.host.body.measure") {
                    measurable.measure(Constraints.fixed(width,height))
                }
                layout(width,height) {
                    ModelRenderTrace.section("ss.host.body.place") {body.place(0,0)}
                }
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
            }.drawWithContent {
                raster.drawBody(layer,this,window.hostFrame)
            }
    }
    ModelRasterScope(raster) {
        val requestFrame=LocalModelHostFrameRequest.current
        val scale=densityPx
        val renderDensity=remember(scale,density.fontScale) {
            androidx.compose.ui.unit.Density(scale,density.fontScale)
        }
        CompositionLocalProvider(LocalDensity provides renderDensity,LocalHostDragScrollEnabled provides scene.dragScrollEnabled,LocalModelPanelContext provides panelContext) {
            Box(bodyModifier) {
                ModelRenderTrace.section("ss.host.body.compose") {
                    ModelRenderTrace.counter("ss.host.body.density_milli",(scale*1000f).toLong())
                    ModelEditorContent(scene,window.id,source,requestFrame) {window.hostContent?.invoke()}
                }
            }
        }
    }
}
