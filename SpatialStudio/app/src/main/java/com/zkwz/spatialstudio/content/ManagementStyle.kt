package com.zkwz.spatialstudio.content

import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spring
import androidx.compose.foundation.Image
import com.pico.spatial.ui.design.SideNavigation
import com.pico.spatial.ui.design.SideNavigationItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.ProvideTextStyle
import com.pico.spatial.ui.design.LocalTextStyle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R

/** One palette for the management window; PICO retains interaction and disabled-state handling. */
val ManagementInk = Color(0xFF243548) // design-style: fixed-figma-color management-ink
val ManagementCaption = Color(0xFF536171) // design-style: fixed-figma-color management-caption
val ManagementSurface = Color(0x203E4E60) // design-style: fixed-figma-color management-surface
val ManagementOutline = Color(0x243E4E60) // design-style: fixed-figma-color management-outline
val ManagementSelected = Color(0xBFD5E2EF) // design-style: fixed-figma-color management-selected

object ManagementTypography {
    val PageHeading = TextStyle(color = Color.Black, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
    val Heading = TextStyle(color = ManagementInk, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
    val Subheading = TextStyle(color = ManagementInk, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(color = ManagementCaption, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
}

@Composable
fun ManagementTextStyle(content: @Composable () -> Unit) = ProvideTextStyle(ManagementTypography.Body, content)

@Composable
fun ManagementControlText(text: String, maxLines: Int = Int.MAX_VALUE) {
    Text(text, style = ManagementTypography.Body.copy(color = Color.Unspecified), maxLines = maxLines)
}

@Composable
fun ManagementBody(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip, fontFamily: FontFamily? = null) {
    Text(text, modifier = modifier, style = ManagementTypography.Body, maxLines = maxLines,
        overflow = overflow, fontFamily = fontFamily)
}

@Composable
fun ManagementSubheading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = ManagementTypography.Subheading)
}

fun Modifier.managementNavigationHover(): Modifier = spatialHoverEffect { context ->
    animation(spring(dampingRatio = 0.65f, stiffness = 400f)) {
        scale(if (context.isActive) 1.04f else 1f)
        offset(x = 0.dp, y = if (context.isActive) (-2).dp else 0.dp)
    }
}

/** Shared compact navigation for App Center and Settings. */
@Composable
fun <T> ManagementNavigationPanel(entries: List<T>, selected: T, onSelect: (T) -> Unit,
    icon: (T) -> Int, label: @Composable (T) -> String) {
    Column(Modifier.width(130.dp).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SideNavigation(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp)) {
            for (item in entries) {
                SideNavigationItem(selected = selected == item,
                    modifier = Modifier.width(104.dp).managementNavigationHover().clickable { onSelect(item) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    leading = { Image(painterResource(icon(item)), contentDescription = null, modifier = Modifier.size(20.dp)) },
                ) { ManagementControlText(label(item), maxLines = 1) }
            }
        }
    }
}

enum class ManagementButtonTone { SECONDARY, PRIMARY, DANGER }

@Composable
fun ManagementButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ManagementButtonTone = ManagementButtonTone.SECONDARY,
    content: @Composable RowScope.() -> Unit,
) {
    val fill = when (tone) {
        ManagementButtonTone.PRIMARY -> ManagementSelected
        ManagementButtonTone.SECONDARY -> ManagementSurface
        ManagementButtonTone.DANGER -> Color(0x24AD514C) // design-style: fixed-figma-color danger-surface
    }
    val ink = if (tone == ManagementButtonTone.DANGER) Color(0xFF813A35) else ManagementInk // design-style: fixed-figma-color danger-ink
    val colors = when (tone) {
        ManagementButtonTone.PRIMARY -> ButtonDefaults.buttonColors()
        ManagementButtonTone.SECONDARY -> ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)
        ManagementButtonTone.DANGER -> ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)
    }
    Button(onClick = onClick, modifier = modifier.heightIn(min = 42.dp), enabled = enabled,
        size = ButtonDefaults.Small, shape = RoundedCornerShape(10.dp),
        colors = colors,
    ) {
        CompositionLocalProvider(LocalTextStyle provides ManagementTypography.Body.copy(color = Color.Unspecified)) { content() }
    }
}

@Composable
fun ManagementPageHeading(title: String) {
    Text(title, style = ManagementTypography.PageHeading, maxLines = 1)
}

@Composable
fun ManagementSectionHeading(title: String) {
    Text(title, style = ManagementTypography.Heading)
}
