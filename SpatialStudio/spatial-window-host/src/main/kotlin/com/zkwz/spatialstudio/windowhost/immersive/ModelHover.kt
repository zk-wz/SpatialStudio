package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spring as hoverSpring

/** Only the actual native hit's own raster publishes local mouse proximity. */
internal val LocalModelHoverRaster=staticCompositionLocalOf<ModelHostRaster?> {null}
internal class ModelHoverRegion(private val raster: ModelHostRaster?) {
    private var bounds by mutableStateOf(Rect.Zero)
    val localPosition get()=raster?.let {target ->
        val point=if(target.scene.host.workspace.inputSource==WorkspaceInputSource.POINTER)target.hoverPosition else target.gazePosition
        point?.takeIf(bounds::contains)?.minus(bounds.topLeft)
    }
    val hovered: Boolean by derivedStateOf {localPosition!=null}
    fun update(coordinates: LayoutCoordinates) {bounds=Rect(coordinates.positionInRoot(),androidx.compose.ui.geometry.Size(coordinates.size.width.toFloat(),coordinates.size.height.toFloat()))}
}
@Composable
internal fun rememberModelHoverRegion(): ModelHoverRegion {
    val raster=LocalModelHoverRaster.current
    return remember(raster) {ModelHoverRegion(raster)}
}

/** Native declarations for Shared; draw-recordable feedback for the Full Stage GPU counterpart. */
@Composable
fun Modifier.workspaceNavigationHover(enabled: Boolean=true,nativeEffect: Boolean=true): Modifier {
    val native=if(nativeEffect)spatialHoverEffect {context ->
        animation(hoverSpring(dampingRatio=.65f,stiffness=400f)) {
            scale(if(context.isActive)1.04f else 1f)
            offset(x=0.dp,y=if(context.isActive)(-2).dp else 0.dp)
        }
    }else this
    if(LocalModelHoverRaster.current==null)return native
    val region=rememberModelHoverRegion()
    val progress by animateFloatAsState(if(enabled && region.hovered)1f else 0f,spring(dampingRatio=.65f,stiffness=400f),label="model-navigation-hover")
    var pressed by remember {mutableStateOf(false)}
    val press by animateFloatAsState(if(enabled && pressed)1f else 0f,tween(90),label="model-control-press")
    ModelPresentationFrame(progress,press)
    val highlight=workspaceComponentColors().lightenHover
    return native.onGloballyPositioned(region::update).pointerInput(enabled) {
        pressed=false
        awaitPointerEventScope {while(true) {
            val event=awaitPointerEvent(PointerEventPass.Initial)
            pressed=enabled && event.type!=PointerEventType.Exit && event.changes.any {it.pressed}
        }}
    }.drawWithContent {
        val amount=progress.coerceIn(0f,1f)
        if(nativeEffect) {
            val lift=2.dp.toPx()
            withTransform({translate(top=-lift*amount);scale(1f+.04f*amount-.06f*press,1f+.04f*amount-.06f*press)}) {
                this@drawWithContent.drawContent()
                drawRect(highlight.copy(alpha=highlight.alpha*maxOf(amount,press)))
            }
        } else {
            // Inherit the business surface's real clip. Feedback must not resize or lift
            // the pixels independently of the original layout and native hit geometry.
            drawContent()
            drawRect(highlight.copy(alpha=highlight.alpha*maxOf(amount,press)))
        }
    }
}

/** One stable hit region and one timeline can drive multiple visual parts of a control. */
class WorkspaceCardMotion internal constructor(val hitRegion: Modifier, private val hover: Float, private val press: Float) {
    val hoverProgress get() = hover.coerceIn(0f, 1f)
    fun transform(hoverScale: Float = .04f, hoverLift: Dp = 0.dp, pressScale: Float = .07f): Modifier =
        Modifier.drawWithContent {
            val amount=hover.coerceIn(0f,1f)
            val factor=1f+hoverScale*amount-pressScale*press
            val lift=hoverLift.toPx()*amount
            withTransform({translate(top=-lift);scale(factor,factor)}) {this@drawWithContent.drawContent()}
        }

    internal fun highlight(color: androidx.compose.ui.graphics.Color): Modifier = Modifier.drawWithContent {
        drawContent()
        drawRect(color.copy(alpha=color.alpha*maxOf(hover.coerceIn(0f,1f),press)))
    }
}

@Composable
fun rememberWorkspaceCardMotion(interactions: InteractionSource, enabled: Boolean = true): WorkspaceCardMotion {
    val region=rememberModelHoverRegion()
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val hover by animateFloatAsState(if(enabled && (hovered || region.hovered))1f else 0f,
        spring(dampingRatio=.75f,stiffness=420f),label="workspace-card-hover")
    val press by animateFloatAsState(if(enabled && pressed)1f else 0f,tween(if(pressed)65 else 120),
        label="workspace-card-press")
    ModelPresentationFrame(hover,press)
    return WorkspaceCardMotion(Modifier.onGloballyPositioned(region::update),hover,press)
}

/** Pure drawing feedback on a preview; the caller's clickable is the sole input owner. */
@Composable
fun Modifier.workspaceCardFeedback(interactions: InteractionSource, scaleContent: Boolean = true): Modifier {
    val motion=rememberWorkspaceCardMotion(interactions)
    val effect=if(scaleContent)motion.transform() else motion.highlight(workspaceComponentColors().lightenHover)
    return this.then(motion.hitRegion).then(effect)
}
