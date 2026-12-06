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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.Icon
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
internal fun DeskWidgetMenu(menu: WidgetMenuTarget, removeWidget: (String) -> Unit,
    audioSettingsExpanded: Boolean, onToggleAudioSettings: () -> Unit, content: @Composable () -> Unit) {
    DeskWidgetMenuFrame({ removeWidget(menu.widgetId) }, {
        Text(stringResource(menu.kind.menuTitle), modifier = Modifier.weight(1f),
            style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
        if (menu.kind == DeskWidgetKind.AUDIO_VISUALIZER) {
            val expandedState = stringResource(if (audioSettingsExpanded) R.string.audio_widget_expanded else R.string.audio_widget_collapsed)
            WorkspaceIconButton(onClick = onToggleAudioSettings, modifier = Modifier.size(44.dp).semantics { stateDescription = expandedState },
                colors = widgetGlassButtonColors(audioSettingsExpanded)) {
                Icon(painterResource(R.drawable.ic_navigation_settings), stringResource(R.string.audio_widget_settings), Modifier.size(20.dp))
            }
            ModelPresentationFrame(audioSettingsExpanded)
        }
    }, content)
}

@Composable
internal fun WidgetMenuTarget.ToolContent(audioSettingsExpanded: Boolean) {
    when (kind) {
        DeskWidgetKind.CLOCK -> ClockWidgetMenu()
        DeskWidgetKind.CALENDAR -> CalendarWidgetMenu(widgetId)
        DeskWidgetKind.AUDIO_VISUALIZER -> GuestAudioWidgetMenu(audioSettingsExpanded)
        DeskWidgetKind.NOTEBOOK -> error("Notebook uses its draft editor")
    }
}

@Composable
internal fun DeskWidgetMenuFrame(onRemove: () -> Unit, heading: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    WidgetMenuSurface { surface ->
        Column(surface) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = heading)
                WorkspaceToolbarIconButton(painterResource(R.drawable.ic_model_delete),
                    stringResource(R.string.placement_widget_remove), onClick = onRemove)
            }
            Box(Modifier.fillMaxWidth().weight(1f)) { content() }
        }
    }
}
