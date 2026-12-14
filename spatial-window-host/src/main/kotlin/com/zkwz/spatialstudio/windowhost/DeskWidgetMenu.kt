package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.SliderDefaults

/** Same smoked glass and bright foregrounds as the Full Shell's text-bearing notices. */
internal object WidgetGlass {
    val ink = ShellWindowControlAppearance.contentColor
    val caption = ShellNotificationColors.Message
    val accent = ShellWindowControlAppearance.selectedColor
    val track = ink.copy(alpha = .30f)
    val textShadow = Shadow(Color.Black, Offset(0f, 1f), 2f)
}

internal val LocalWidgetGlass = staticCompositionLocalOf { false }

/** Small type uses the same shadow as a Shell notice when bright scenery shows through. */
@Composable
internal fun TextStyle.onWidgetGlass(): TextStyle =
    if (LocalWidgetGlass.current) remember(this) { copy(shadow = WidgetGlass.textShadow) } else this

@Composable
internal fun widgetGlassSliderColors() = SliderDefaults.sliderColors().copy(
    trackColor = WidgetGlass.track, progressColor = WidgetGlass.accent, progressHighColor = WidgetGlass.ink,
    thumbColor = WidgetGlass.ink, thumbHighColor = WidgetGlass.ink,
)

@Composable
internal fun widgetGlassButtonColors(selected: Boolean) = ButtonDefaults.buttonColors(
    containerColor = if (selected) WidgetGlass.accent else Color.Transparent,
    contentColor = if (selected) workspaceComponentColors().labelPrimary else WidgetGlass.ink,
)

@Composable
internal fun WidgetMenuSurface(content: @Composable (Modifier) -> Unit) {
    val corner = WORKSPACE_MANAGEMENT_CORNER_DP.dp
    PicoTheme {
        CompositionLocalProvider(LocalWidgetGlass provides true, LocalContentColor provides WidgetGlass.ink) {
            content(Modifier.fillMaxSize().clip(RoundedCornerShape(corner))
                .workspaceClearGlassBackground(corner, style = WorkspaceGlassStyle.NOTICE))
        }
    }
}

/** Instance management stays outside the widget's tabs, scrolling content and business actions. */
@Composable
internal fun DeskWidgetMenu(menu: WidgetMenuTarget, content: @Composable () -> Unit) {
    DeskWidgetMenuFrame({
        Text(stringResource(menu.kind.menuTitle), modifier = Modifier.weight(1f),
            style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
    }, content)
}

@Composable
internal fun WidgetMenuTarget.ToolContent() {
    when (kind) {
        DeskWidgetKind.CLOCK -> ClockWidgetMenu()
        DeskWidgetKind.CALENDAR -> CalendarWidgetMenu(widgetId)
        DeskWidgetKind.AUDIO_VISUALIZER -> GuestAudioWidgetMenu()
        DeskWidgetKind.NOTEBOOK -> error("Notebook uses its draft editor")
    }
}

@Composable
internal fun DeskWidgetMenuFrame(heading: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    WidgetMenuSurface { surface -> DeskWidgetMenuPage(surface, heading, content) }
}

/** A complete page, shared by normal widget frames and the speaker's in-card navigation. */
@Composable
internal fun DeskWidgetMenuPage(modifier: Modifier, heading: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            heading()
        }
        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
    }
}
