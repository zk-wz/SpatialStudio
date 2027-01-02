package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.workspaceButtonColors
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import com.zkwz.spatialstudio.windowhost.workspaceControlFeedback
import com.zkwz.spatialstudio.windowhost.workspaceManagementPanelBackground
import com.zkwz.spatialstudio.windowhost.WorkspaceAugment
import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton
import com.zkwz.spatialstudio.windowhost.WorkspaceToolbarIconButton
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration
import kotlinx.coroutines.launch
import com.pico.spatial.ui.design.SideNavigationItemDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import com.pico.spatial.ui.design.SideNavigation
import com.pico.spatial.ui.design.SideNavigationItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ProvideTextStyle
import com.pico.spatial.ui.design.LocalTextStyle
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import com.zkwz.spatialstudio.R

/** Retained colors for Full's independent raster-backed window and environment artwork. */
val ManagementInk = Color(0xFF243548) // design-style: fixed-figma-color management-ink
val ManagementCaption = Color(0xFF536171) // design-style: fixed-figma-color management-caption
val ManagementSurface = Color(0x203E4E60) // design-style: fixed-figma-color management-surface
val ManagementOutline = Color(0x243E4E60) // design-style: fixed-figma-color management-outline
val ManagementSelected = Color(0xBFD5E2EF) // design-style: fixed-figma-color management-selected
val ManagementDangerSurface = Color(0x24AD514C) // design-style: fixed-figma-color danger-surface
val ManagementDangerInk = Color(0xFF813A35) // design-style: fixed-figma-color danger-ink

object ManagementTypography {
    val PageHeading = TextStyle(color = Color.Black, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
    val Heading = TextStyle(color = ManagementInk, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
    val Subheading = TextStyle(color = ManagementInk, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(color = ManagementCaption, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
}

@Composable
private fun managementBodyStyle(): TextStyle =
    ManagementTypography.Body.copy(color = if (workspaceUsesRaster()) ManagementInk else PicoTheme.colorScheme.labelSecondary)

@Composable
internal fun managementTitleStyle(style: TextStyle): TextStyle =
    if (workspaceUsesRaster()) style else style.copy(color = PicoTheme.colorScheme.labelPrimary)

@Composable
internal fun managementContentFill(): Color =
    if (workspaceUsesRaster()) ManagementSurface else PicoTheme.colorScheme.fillLight

@Composable
fun ManagementTextStyle(content: @Composable () -> Unit) = ProvideTextStyle(managementBodyStyle(), content)

@Composable
fun ManagementControlText(text: String, maxLines: Int = Int.MAX_VALUE) {
    Text(text, style = ManagementTypography.Body.copy(color = Color.Unspecified), maxLines = maxLines)
}

@Composable
fun ManagementBody(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip, fontFamily: FontFamily? = null) {
    Text(text, modifier = modifier, style = managementBodyStyle(), maxLines = maxLines,
        overflow = overflow, fontFamily = fontFamily)
}

internal val FeatureRowGap = 12.dp
internal val SettingsRowHeight = 36.dp
internal val SettingsGlyphSize = 18.dp
internal val SettingsIconDiameter = 36.dp
// Count the transparent edge of the circle towards the 12 dp text-to-glyph gap.
internal val SettingsIconGap = 12.dp - (SettingsIconDiameter - SettingsGlyphSize) / 2

@Composable
internal fun rememberSettingsNotice(durationMs: Long = 1_500L): (String) -> Unit {
    val snackbar = LocalWorkspaceSnackbarHostState.current
    val scope = rememberCoroutineScope()
    return { message -> scope.launch { snackbar.show(message, duration = WorkspaceSnackbarDuration.custom(durationMs)) } }
}

@Composable
internal fun FeatureRow(label: String? = null, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = SettingsRowHeight),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (label != null) ManagementBody(label, Modifier.width(156.dp))
        content()
    }
}

@Composable
internal fun FeatureGroupHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp), style = managementBodyStyle().copy(fontWeight = FontWeight.Bold))
}

@Composable
internal fun SettingsValueButton(enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit) {
    val body = managementBodyStyle()
    val height = with(LocalDensity.current) { body.lineHeight.toDp() + 8.dp }
    Button(onClick = onClick, modifier = modifier.height(height), enabled = enabled,
        size = ButtonDefaults.buttonSize(height = height), shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = workspaceComponentColors().fillTertiary, contentColor = body.color),
        contentPadding = PaddingValues(horizontal = 12.dp)) {
        CompositionLocalProvider(LocalTextStyle provides body.copy(color = Color.Unspecified)) {
            content()
        }
    }
}

@Composable
internal fun ManagementActionIconButton(
    painter: Painter,
    contentDescription: String,
    fromSettings: Boolean,
    enabled: Boolean = true,
    iconModifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (!fromSettings) {
        WorkspaceToolbarIconButton(painter, contentDescription, onClick, enabled, iconModifier)
        return
    }
    WorkspaceIconButton(
        onClick = onClick,
        modifier = Modifier.size(SettingsIconDiameter),
        size = IconButtonDefaults.iconButtonSize(SettingsIconDiameter, SettingsIconDiameter),
        shape = CircleShape,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent,
            contentColor = managementBodyStyle().color,
        ),
    ) {
        Icon(painter, contentDescription, modifier = Modifier.size(SettingsGlyphSize).then(iconModifier))
    }
}

@Composable
fun ManagementSubheading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = managementTitleStyle(ManagementTypography.Subheading))
}

@Composable
internal fun ManagementNavigationAugment(content: @Composable () -> Unit) {
    val modelHosted = workspaceUsesRaster()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    WorkspaceAugment(
        anchor = NormalizedPoint3D.Left,
        alignment = AugmentContentAlignment.CenterRight,
        offset = DpOffset3D(x = (-16).dp, y = 0.dp, z = 0.dp),
        cornerRadius = 20.dp,
        enableMaterialBackground = !modelHosted,
    ) {
        if (modelHosted) {
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration) {
                Box(Modifier.workspaceManagementPanelBackground()) { content() }
            }
        } else content()
    }
}

/** Shared compact navigation for App Center and Settings. */
@Composable
fun <T> ManagementNavigationPanel(entries: List<T>, selected: T, onSelect: (T) -> Unit,
    icon: (T) -> Int, label: @Composable (T) -> String,
    scrollState: ScrollState = rememberScrollState(),
    itemEnabled: (T)->Boolean = {true},itemModifier: @Composable (T)->Modifier = {Modifier}) {
    val raster = workspaceUsesRaster()
    val palette = workspaceComponentColors()
    val colors = if (raster) SideNavigationItemDefaults.colors(unselectedContentColor=palette.labelPrimary,
        unselectedContainerColor=Color.Transparent,selectedContentColor=palette.labelPrimary,
        selectedContainerColor=palette.fillSecondary)else SideNavigationItemDefaults.colors()
    Column(Modifier.width(130.dp).padding(vertical = 10.dp)) {
        SideNavigation(Modifier.fillMaxWidth(), scrollState = scrollState,
            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp)) {
            for ((index, item) in entries.withIndex()) {
                if (index > 0) Spacer(Modifier.height(6.dp))
                val active = selected == item
                val enabled = itemEnabled(item)
                val surface = Modifier.width(104.dp).heightIn(min = 48.dp)
                    .then(itemModifier(item)).clip(CircleShape)
                SideNavigationItem(selected = active,
                    colors = colors,
                    shape = CircleShape,
                    modifier = (if (raster) surface.workspaceControlFeedback(enabled)
                        else surface.spatialHoverEffect(style = SpatialHoverStyle.Highlight, enabled = enabled && !active))
                        .clickable(enabled = enabled) { onSelect(item) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    leading = {
                        val painter = painterResource(icon(item))
                        if (raster) Image(painter, contentDescription = null, modifier = Modifier.size(20.dp))
                        else Icon(painter, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                ) { ManagementControlText(label(item), maxLines = 1) }
            }
        }
    }
}

enum class ManagementButtonTone { SECONDARY, PRIMARY, DANGER, TEXT }

@Composable
fun ManagementButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ManagementButtonTone = ManagementButtonTone.SECONDARY,
    content: @Composable RowScope.() -> Unit,
) {
    val raster = workspaceUsesRaster()
    val palette = PicoTheme.colorScheme
    val colors = when (tone) {
        ManagementButtonTone.PRIMARY -> if (raster) workspaceButtonColors() else ButtonDefaults.buttonColors()
        ManagementButtonTone.SECONDARY -> ButtonDefaults.buttonColors(
            containerColor = if (raster) ManagementSurface else palette.fillSecondary,
            contentColor = if (raster) ManagementInk else palette.labelPrimary)
        ManagementButtonTone.DANGER -> ButtonDefaults.buttonColors(
            containerColor = if (raster) ManagementDangerSurface else palette.error,
            contentColor = if (raster) ManagementDangerInk else palette.labelPrimary)
        ManagementButtonTone.TEXT -> ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = managementBodyStyle().color)
    }
    Button(onClick = onClick, modifier = modifier.heightIn(min = 42.dp), enabled = enabled,
        size = ButtonDefaults.Small, shape = RoundedCornerShape(10.dp),
        colors = colors,
    ) {
        CompositionLocalProvider(LocalTextStyle provides ManagementTypography.Body.copy(color = Color.Unspecified)) { content() }
    }
}

/** Window-host transactions use the exact same controls as the other management pages. */
@Composable
internal fun WorkspaceManagementAction(label: String, modifier: Modifier, enabled: Boolean,
    tone: com.zkwz.spatialstudio.windowhost.WorkspaceManagementButtonTone, onClick: () -> Unit) {
    val style = when (tone) {
        com.zkwz.spatialstudio.windowhost.WorkspaceManagementButtonTone.PRIMARY -> ManagementButtonTone.PRIMARY
        com.zkwz.spatialstudio.windowhost.WorkspaceManagementButtonTone.SECONDARY -> ManagementButtonTone.SECONDARY
        com.zkwz.spatialstudio.windowhost.WorkspaceManagementButtonTone.DANGER -> ManagementButtonTone.DANGER
    }
    ManagementButton(onClick, modifier, enabled, style) { ManagementControlText(label) }
}

@Composable
fun ManagementPageHeading(title: String) {
    Text(title, style = managementTitleStyle(ManagementTypography.PageHeading), maxLines = 1)
}

@Composable
fun ManagementSectionHeading(title: String) {
    Text(title, style = managementTitleStyle(ManagementTypography.Heading))
}
