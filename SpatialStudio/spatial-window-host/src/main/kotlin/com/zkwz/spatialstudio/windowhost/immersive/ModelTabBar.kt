package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.LocalTextStyle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.windows.TabBarDefaults
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

// Recovered from SDK 6.1.9 TabBar/MotionTokens; local highlight timing is a project parameter.
private val TabExpansionCurve=CubicBezierEasing(.3f,0f,.2f,1f)
private const val TabExpansionMillis=420

/** Fixed maximum canvas: hovering changes recorded clips/alpha, never the Surface dimensions. */
@Composable
internal fun ModelTabBarContent(tabs: List<WorkspaceTab>) {
    val region=rememberModelHoverRegion()
    val hasSupport=tabs.any {it.support!=null}
    val mainHeight=if(hasSupport)TabBarDefaults.MainExpandHeight else TabBarDefaults.OnlyMainHeight
    val extraHeight=if(tabs.any {it.extra!=null})TabBarDefaults.ExpandedContentHeight else 0.dp
    val expansion by animateFloatAsState(if(region.hovered)1f else 0f,
        tween(TabExpansionMillis,TabBarDefaults.HoverDelayMillis,TabExpansionCurve),label="model-tab-expansion")
    val extraAlpha by animateFloatAsState(if(region.hovered)1f else 0f,
        tween(TabExpansionMillis,if(region.hovered)TabBarDefaults.ExpandedAlphaShowDelayMillis else TabBarDefaults.ExpandedAlphaHideDelayMillis,TabExpansionCurve),label="model-tab-extra")
    ModelPresentationFrame(expansion,extraAlpha)
    val background=rememberWorkspaceManagementPanelBrush()
    val extra=tabs.firstOrNull {it.selected}?.extra
    Column(Modifier.height(mainHeight+extraHeight).onGloballyPositioned(region::update).spatialHoverEffect()
        .drawWithContent {
            val visible=TabBarDefaults.OnlyMainHeight.toPx()+(mainHeight-TabBarDefaults.OnlyMainHeight).toPx()*expansion+extraHeight.toPx()*extraAlpha
            val radius=TabBarDefaults.TabBarCornerRadius.toPx()
            val clip=Path().apply {addRoundRect(RoundRect(Rect(0f,0f,size.width,visible),CornerRadius(radius)))}
            clipPath(clip) {
                drawRoundRect(brush=background,cornerRadius=CornerRadius(radius),size=androidx.compose.ui.geometry.Size(size.width,visible))
                this@drawWithContent.drawContent()
            }
        },horizontalAlignment=Alignment.CenterHorizontally) {
        // The native component has two 4dp padding layers around its 48/72dp items.
        Row(Modifier.height(mainHeight).padding(TabBarDefaults.TabBarPadding*2),horizontalArrangement=Arrangement.spacedBy(TabBarDefaults.ItemSpace)) {
            tabs.forEach {tab ->ModelTabItem(tab,expansion)}
        }
        if(extraHeight>0.dp)Box(Modifier.height(extraHeight).drawWithContent {
            drawContext.canvas.saveLayer(Rect(0f,0f,size.width,size.height),androidx.compose.ui.graphics.Paint().apply {alpha=extraAlpha})
            drawContent();drawContext.canvas.restore()
        }) {extra?.invoke()}
    }
}

@Composable
private fun ModelTabItem(tab: WorkspaceTab,expansion: Float) {
    val region=rememberModelHoverRegion()
    val interaction=remember {MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val hover by animateFloatAsState(if(region.hovered)1f else 0f,tween(120),label="model-tab-hover")
    val press by animateFloatAsState(if(pressed)1f else 0f,tween(90),label="model-tab-press")
    val colors=workspaceComponentColors()
    val foreground=if(tab.selected)colors.labelPrimaryLight else colors.labelPrimary
    val fill by animateColorAsState(if(tab.selected)colors.fillPrimary else Color.Transparent,tween(180),label="model-tab-selection")
    val highlight=colors.lightenHover
    val contentScale by animateFloatAsState(if(pressed).94f else if(region.hovered)1f+.04f*expansion else 1f,
        spring(dampingRatio=.7f,stiffness=400f),label="model-tab-scale")
    ModelPresentationFrame(hover,press,fill,contentScale,tab.selected)
    val textStyle=LocalTextStyle.current.copy(color=Color.Unspecified)
    Box(tab.modifier.widthIn(min=TabBarDefaults.ItemMinWidth).height(TabBarDefaults.ItemExpandHeight)
        .onGloballyPositioned(region::update).semantics {selected=tab.selected}
        .spatialHoverEffect().clickable(interactionSource=interaction,indication=null,role=Role.Tab,onClick=tab.click)
        .drawWithContent {
            val height=(TabBarDefaults.ItemNormalHeight+(TabBarDefaults.ItemExpandHeight-TabBarDefaults.ItemNormalHeight)*expansion).toPx()
            val radius=TabBarDefaults.ItemCornerRadius.toPx()
            val shape=Path().apply {addRoundRect(RoundRect(Rect(0f,0f,size.width,height),CornerRadius(radius)))}
            clipPath(shape) {
                drawRoundRect(fill,cornerRadius=CornerRadius(radius),size=androidx.compose.ui.geometry.Size(size.width,height))
                drawRoundRect(highlight.copy(alpha=highlight.alpha*maxOf(hover*.5f,press*.7f)),cornerRadius=CornerRadius(radius),size=androidx.compose.ui.geometry.Size(size.width,height))
                withTransform({scale(contentScale,contentScale)}) {this@drawWithContent.drawContent()}
            }
        },contentAlignment=Alignment.TopCenter) {
        CompositionLocalProvider(LocalContentColor provides foreground,LocalTextStyle provides textStyle) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.height(TabBarDefaults.ItemNormalHeight).padding(horizontal=TabBarDefaults.ItemHorizontalPadding),contentAlignment=Alignment.Center) {
                    Box(contentAlignment=Alignment.Center) {tab.main();tab.badge?.invoke()}
                }
                // Keep labels measured and mounted, including their maximum horizontal padding.
                Box(Modifier.height(TabBarDefaults.ItemTextHeight).padding(horizontal=TabBarDefaults.ItemExpandedHorizontalPadding)
                    .drawWithContent {
                        drawContext.canvas.saveLayer(Rect(0f,0f,size.width,size.height),androidx.compose.ui.graphics.Paint().apply {alpha=expansion})
                        drawContent();drawContext.canvas.restore()
                    },contentAlignment=Alignment.Center) {tab.support?.invoke()}
            }
        }
    }
}
