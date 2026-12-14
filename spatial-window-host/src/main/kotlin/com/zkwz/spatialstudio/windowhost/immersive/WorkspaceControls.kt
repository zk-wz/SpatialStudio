@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.foundation.vibrant.isPureVibrant
import com.pico.spatial.ui.foundation.vibrant.containsVibrant
import com.pico.spatial.ui.foundation.vibrant.withVibrant
import com.pico.spatial.ui.foundation.vibrant.Vibrant

/** Native controls and semantics; only their final raster colors/feedback are adapted. */
private fun Color.rasterColor(fallback: Color): Color = when {
    this==Color.Unspecified -> fallback
    isPureVibrant() -> fallback.copy(alpha=fallback.alpha*alpha)
    // The SDK interaction/status colors include Display P3. Vibrant's encoder accepts
    // sRGB only; ordinary and wide-gamut colors must never be sent to that encoder.
    colorSpace==ColorSpaces.Srgb && containsVibrant() -> withVibrant(Vibrant.None)
    else -> this
}

@Composable
fun WorkspaceButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    size: ButtonSize=ButtonDefaults.Regular,colors: ButtonColors=ButtonDefaults.buttonColors(),
    shape: Shape=ButtonDefaults.shapeForButtonSize(size),
    contentPadding: PaddingValues=ButtonDefaults.paddingForButtonSize(size,false),
    content: @Composable RowScope.()->Unit) {
    val raster=workspaceUsesRaster()
    val palette=workspaceComponentColors()
    val resolved=if(raster)colors.copy(containerColor=colors.containerColor.rasterColor(palette.fillPrimary),
        contentColor=colors.contentColor.rasterColor(palette.labelPrimaryLight))else colors
    ModelButtonIndication(enabled) {
        Button(onClick=onClick,modifier=modifier,enabled=enabled,size=size,
            colors=resolved,shape=shape,contentPadding=contentPadding,content=content)
    }
}

@Composable
fun WorkspaceIconButton(onClick: ()->Unit,modifier: Modifier=Modifier,
    colors: ButtonColors=IconButtonDefaults.iconButtonColors(),size: ButtonSize=IconButtonDefaults.Regular,
    enabled: Boolean=true,shape: Shape=IconButtonDefaults.DefaultShape,content: @Composable ()->Unit) {
    val palette=workspaceComponentColors()
    val resolved=if(workspaceUsesRaster())colors.copy(containerColor=colors.containerColor.rasterColor(palette.fillPrimary),
        contentColor=colors.contentColor.rasterColor(palette.labelPrimaryLight))else colors
    ModelButtonIndication(enabled) {
        IconButton(onClick=onClick,modifier=modifier,colors=resolved,size=size,
            enabled=enabled,shape=shape,content=content)
    }
}

/** Shared list/widget header action; only the glyph (not its hit target) may animate. */
@Composable
fun WorkspaceToolbarIconButton(painter: Painter, contentDescription: String, onClick: () -> Unit,
    enabled: Boolean = true, iconModifier: Modifier = Modifier) {
    val palette = workspaceComponentColors()
    WorkspaceIconButton(onClick = onClick, modifier = Modifier.size(44.dp), enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(containerColor = palette.fillTertiary,
            contentColor = if (LocalWidgetGlass.current) WidgetGlass.ink else palette.labelPrimary)) {
        Icon(painter, contentDescription, modifier = Modifier.size(20.dp).then(iconModifier))
    }
}

@Composable
fun WorkspaceSwitch(checked: Boolean,onCheckedChange: ((Boolean)->Unit)?,modifier: Modifier=Modifier,
    enabled: Boolean=true,colors: SwitchColors=SwitchDefaults.switchColors(),
    interactionSource: MutableInteractionSource=remember {MutableInteractionSource()}) {
    val palette=workspaceComponentColors()
    val resolved=if(workspaceUsesRaster())SwitchDefaults.switchColors(
        checkedThumbColor=colors.checkedThumbColor.rasterColor(palette.labelPrimaryLight),
        checkedTrackColor=colors.checkedTrackColor.rasterColor(palette.interaction),
        uncheckedThumbColor=colors.uncheckedThumbColor.rasterColor(palette.labelPrimaryLight),
        uncheckedTrackColor=colors.uncheckedTrackColor.rasterColor(palette.fillTertiary))else colors
    Switch(checked=checked,onCheckedChange=onCheckedChange,modifier=modifier.workspaceControlFeedback(enabled),
        enabled=enabled,colors=resolved,interactionSource=interactionSource)
}

@Composable
fun WorkspaceCheckbox(checked: Boolean,onCheckedChange: ((Boolean)->Unit)?,modifier: Modifier=Modifier,
    enabled: Boolean=true,colors: CheckboxColor=CheckBoxDefaults.checkboxColors()) {
    val palette=workspaceComponentColors()
    val resolved=if(workspaceUsesRaster())colors.copy(backgroundColor=colors.backgroundColor.rasterColor(palette.labelPrimary),
        contentColor=colors.contentColor.rasterColor(palette.labelPrimaryLight),borderColor=colors.borderColor.rasterColor(palette.labelSecondary))else colors
    Checkbox(checked=checked,onCheckedChange=onCheckedChange,modifier=modifier.workspaceControlFeedback(enabled),
        enabled=enabled,colors=resolved)
}

@Composable
fun WorkspaceSlider(value: Float,onValueChange: (Float)->Unit,modifier: Modifier=Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,onValueChangeFinished: (()->Unit)?=null,
    enabled: Boolean=true,sliderSpec: SliderSpec=SliderDefaults.Regular,colors: SliderColors=SliderDefaults.sliderColors(),
    interactionSource: MutableInteractionSource=remember {MutableInteractionSource()}) {
    val palette=workspaceComponentColors()
    val region = if (workspaceUsesRaster()) rememberModelHoverRegion() else null
    val hovered = enabled && region?.hovered == true
    // Shared uses the SDK's clipped progress and thumb. In Full tint the same slider parts;
    // the larger row still handles drags and gaze, but is never painted as a hover rectangle.
    val resolved=if(region != null) {
        ModelPresentationFrame(hovered)
        val track = colors.trackColor.rasterColor(palette.fillTertiary)
        val progress = if (hovered) colors.progressHighColor else colors.progressColor
        colors.copy(trackColor=if (hovered) palette.lightenHover.compositeOver(track) else track,
        progressColor=progress.rasterColor(palette.fillSecondary),progressHighColor=colors.progressHighColor.rasterColor(palette.lightenPressed),
        thumbColor=colors.thumbColor.rasterColor(palette.labelPrimaryLight),thumbHighColor=colors.thumbHighColor.rasterColor(palette.labelPrimaryLight),
        segmentDotColor=colors.segmentDotColor.rasterColor(palette.labelPrimaryLight),symbolColor=colors.symbolColor.rasterColor(palette.labelPrimary))
    } else colors
    Slider(value=value,onValueChange=onValueChange,modifier=if (region != null) modifier.onGloballyPositioned(region::update) else modifier,valueRange=valueRange,
        onValueChangeFinished=onValueChangeFinished,enabled=enabled,sliderSpec=sliderSpec,colors=resolved,
        interactionSource=interactionSource)
}
