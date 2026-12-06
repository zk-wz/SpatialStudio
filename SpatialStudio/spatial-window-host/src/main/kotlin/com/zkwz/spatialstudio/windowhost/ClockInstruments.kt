package com.zkwz.spatialstudio.windowhost

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.LocalTime
import java.util.Locale

/** Reduce before converting to Float: a long-running stopwatch must not lose subsecond precision. */
internal fun sweepDegrees(ms: Long) = (ms % 60_000L) * (360f / 60_000f)
internal fun hourDegrees(time: LocalTime) = (time.hour % 12) * 30f + time.minute * .5f

@Composable
private fun ClockStencil(@DrawableRes id: Int, ink: Color, modifier: Modifier) {
    Image(painterResource(id), contentDescription = null, modifier = modifier, colorFilter = ColorFilter.tint(ink))
}

/** The decorative graduations stay recorded; only the hand layer reads the live sample. */
@Composable
internal fun StopwatchDial(elapsed: () -> Long, locale: Locale, modifier: Modifier = Modifier) {
    val numerals = remember(locale) { listOf(0, 15, 30, 45).map { String.format(locale, "%02d", it) } }
    Box(modifier.aspectRatio(1f).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        ClockStencil(R.drawable.clock_dial_seconds, WidgetGlass.caption, Modifier.matchParentSize())
        ClockStencil(R.drawable.clock_dial_hours, WidgetGlass.ink, Modifier.matchParentSize())
        Box(Modifier.fillMaxSize(.69f)) {
            numerals.forEachIndexed { index, text ->
                Text(text, modifier = Modifier.align(when (index) {
                    0 -> Alignment.TopCenter; 1 -> androidx.compose.ui.AbsoluteAlignment.CenterRight
                    2 -> Alignment.BottomCenter; else -> androidx.compose.ui.AbsoluteAlignment.CenterLeft
                }), style = PicoTheme.typography.bodySmall, color = WidgetGlass.caption)
            }
        }
        ClockStencil(R.drawable.clock_sweep_hand, WidgetGlass.accent,
            Modifier.matchParentSize().graphicsLayer { rotationZ = sweepDegrees(elapsed()) })
    }
}

/** Civil time does not need a seconds ticker; the short hand includes the current minute. */
@Composable
internal fun WorldDial(time: LocalTime, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(1f)) {
        Canvas(Modifier.matchParentSize()) { drawCircle(WidgetGlass.track) }
        ClockStencil(R.drawable.clock_dial_hours, WidgetGlass.caption, Modifier.matchParentSize())
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension / 2
            rotate(hourDegrees(time)) {
                drawLine(WidgetGlass.ink, center, center - Offset(0f, radius * .46f), radius * .10f, StrokeCap.Round)
            }
            rotate(time.minute * 6f) {
                drawLine(WidgetGlass.accent, center + Offset(0f, radius * .12f), center - Offset(0f, radius * .70f), radius * .065f, StrokeCap.Round)
            }
            drawCircle(WidgetGlass.ink, radius * .07f)
        }
    }
}

/** Remaining phase time, clockwise from twelve. The center is reserved for the accessible readout. */
@Composable
internal fun FocusRing(fraction: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * .047f
        val radius = (size.minDimension - stroke) / 2f
        val topLeft = center - Offset(radius, radius)
        drawCircle(WidgetGlass.track, radius, style = Stroke(stroke))
        if (fraction > 0f) {
            drawArc(WidgetGlass.accent, -90f, 360f * fraction, false, topLeft, Size(radius * 2, radius * 2),
                style = Stroke(stroke, cap = StrokeCap.Round))
            rotate(360f * fraction) { drawCircle(WidgetGlass.ink, stroke * .22f, center - Offset(0f, radius)) }
        }
    }
}
