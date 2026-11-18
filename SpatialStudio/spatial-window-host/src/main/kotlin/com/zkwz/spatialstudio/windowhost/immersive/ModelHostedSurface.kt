package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Raw UI recording; the final hardware canvas applies one mask/opacity to all child layers. */
internal val LocalModelHostFrameRequest=androidx.compose.runtime.staticCompositionLocalOf<()->Unit> {{}}

@Composable
internal fun ModelHostedSurface(scene: ImmersiveScene, window: ModelWindow) {
    remember(window) {window.hostBodyInitializations++}
    val blocked by remember(scene,window) {androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
        scene.panels.modal(window.id) || window.resizePhase!=ModelResizeMotion.Phase.IDLE || !window.contentInteractive
    }}
    // A readiness flip must not restart the pointer stream: that cancels the press that caused it and
    // swallows the first click. The latest gate value is read per event instead.
    val blockedNow by rememberUpdatedState(blocked)
    val view=LocalView.current
    DisposableEffect(window,view) {
        window.hostUiView=view
        onDispose {if(window.hostUiView===view)window.hostUiView=null}
    }
    val density=LocalDensity.current
    val renderDensity=androidx.compose.ui.unit.Density(density.density*window.hostDensityScale,density.fontScale)
    val requested by rememberUpdatedState(window.contentGeometry)
    val raster=rememberModelHostRaster(scene,scene.contentKey(window.id),window.id)
    val layer=rememberGraphicsLayer()
    ModelRasterEffects(raster,window.occlusion,alpha={window.contentAlpha},edge={window.desktopEdgeFade})
    DisposableEffect(raster,layer) {onDispose {raster.releaseSource(layer)}}
    val sourceRevision=remember(window) {androidx.compose.runtime.mutableLongStateOf(0L)}
    val requestFrame: ()->Unit=remember(window) {{sourceRevision.longValue++;Unit}}
    val source=remember(window) {ModelPanelSourceSpace(scene.contentKey(window.id))}
    ModelRasterScope(raster,receivesKeyboardInput=true) {
        CompositionLocalProvider(LocalDensity provides renderDensity,LocalHostDragScrollEnabled provides window.sideScrollEnabled,LocalModelHostFrameRequest provides requestFrame,LocalModelPanelContext provides ModelPanelContext(scene.panels, window.id,window.contentGeometry,source=source)) {
            Box(Modifier.size(with(renderDensity){window.contentGeometry.widthPx.toDp()},with(renderDensity){window.contentGeometry.heightPx.toDp()}).onGloballyPositioned {source.update(it);raster.inputOrigin=it.positionInRoot()}.pointerInput(scene, window.id) {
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
                        if (blockedNow) {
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
                    val target=requested
                    val width=size.width.toInt();val height=size.height.toInt()
                    window.hostDrawWidth=width;window.hostDrawHeight=height
                    val ticket=window.resizeMotion.ticket
                    if(width==target.widthPx && height==target.heightPx)raster.draw(layer,width,height,this,layoutDirection) {
                        window.hostFrameReady(target.revision,ticket,width,height)
                    }
                }) {
                    ModelEditorContent(scene,window.id,source,requestFrame) {window.hostContent?.invoke()}
                }
            }
        }
    }
}
