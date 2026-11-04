package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.foundation.tooltip

internal val PlayerChromeBackground = Color(0x80151B24)
internal val PlayerPanelBackground = Color(0xF2151B24)
internal val PlayerSecondaryText = Color(0xFFB7C2D1)

internal enum class PlayerSymbol { PLAY, PAUSE, FOLDER, MORE, CLOSE, UP, VIDEO, HOME, GO }

@Composable
internal fun PlayerButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled, size = ButtonDefaults.Small,
        colors = ButtonDefaults.buttonColors(containerColor = Color(0x1AFFFFFF), contentColor = Color.White),
        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), content = content)
}

@Composable
internal fun PlayerIconButton(symbol: PlayerSymbol, description: String, enabled: Boolean = true, selected: Boolean = false,
    dark: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val foreground = if (dark) Color.White else Color(0xFF293341)
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(40.dp).tooltip(text = description).semantics { contentDescription = description },
        size = ButtonDefaults.Small, shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (selected) Color(0x40FFFFFF) else Color.Transparent, contentColor = foreground)) {
        PlayerGlyph(symbol, foreground.copy(alpha = if (enabled) 1f else .35f))
    }
}

@Composable
internal fun PlayerGlyph(symbol: PlayerSymbol, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(color, point(x, y), point(x2, y2), 1.8f * u, StrokeCap.Round)
        when (symbol) {
            PlayerSymbol.PLAY -> drawPath(Path().apply { moveTo(8*u, 5*u); lineTo(19*u, 12*u); lineTo(8*u, 19*u); close() }, color)
            PlayerSymbol.PAUSE -> { drawRoundRect(color, point(6f, 5f), Size(4*u, 14*u), androidx.compose.ui.geometry.CornerRadius(u)); drawRoundRect(color, point(14f, 5f), Size(4*u, 14*u), androidx.compose.ui.geometry.CornerRadius(u)) }
            PlayerSymbol.MORE -> listOf(5f, 12f, 19f).forEach { drawCircle(color, 1.7f*u, point(it, 12f)) }
            PlayerSymbol.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            PlayerSymbol.UP -> { line(12f, 19f, 12f, 5f); line(6f, 11f, 12f, 5f); line(18f, 11f, 12f, 5f) }
            PlayerSymbol.HOME -> { line(3f, 11f, 12f, 3f); line(12f, 3f, 21f, 11f); line(6f, 9f, 6f, 21f); line(6f, 21f, 18f, 21f); line(18f, 21f, 18f, 9f); line(10f, 21f, 10f, 14f); line(10f, 14f, 14f, 14f); line(14f, 14f, 14f, 21f) }
            PlayerSymbol.GO -> { line(4f, 12f, 20f, 12f); line(14f, 6f, 20f, 12f); line(20f, 12f, 14f, 18f) }
            PlayerSymbol.FOLDER -> drawPath(Path().apply { moveTo(3*u, 7*u); lineTo(3*u, 5*u); lineTo(10*u, 5*u); lineTo(12*u, 8*u); lineTo(21*u, 8*u); lineTo(21*u, 19*u); lineTo(3*u, 19*u); close() }, color, style = Stroke(1.7f*u, cap = StrokeCap.Round))
            PlayerSymbol.VIDEO -> { drawRoundRect(color, point(3f, 5f), Size(18*u, 14*u), androidx.compose.ui.geometry.CornerRadius(2*u), style = Stroke(1.7f*u)); drawPath(Path().apply { moveTo(10*u, 8*u); lineTo(16*u, 12*u); lineTo(10*u, 16*u); close() }, color) }
        }
    }
}

/** Absolute local coordinates retain overshoot and make track presses jump under the pointer. */
@Composable
internal fun PlayerTimeline(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    enabled: Boolean, modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onValueChangeFinished)
    Canvas(modifier.height(36.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
        if (enabled) setProgress { change(it.coerceIn(0f, 1f)); finish(); true }
    }.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val inset = 6.dp.toPx()
            val span = (size.width - inset * 2).coerceAtLeast(1f)
            fun update(x: Float) { change(((x - inset) / span).coerceIn(0f, 1f)) }
            down.consume()
            update(down.position.x)
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    update(pointer.position.x)
                    pointer.consume()
                    if (!pointer.pressed) break
                }
            } finally { finish() }
        }
    }) {
        val inset = 6.dp.toPx()
        val start = Offset(inset, size.height/2)
        val end = Offset((size.width-inset).coerceAtLeast(inset), start.y)
        val thumb = Offset(start.x+(end.x-start.x)*value.coerceIn(0f, 1f), start.y)
        drawLine(Color.White.copy(alpha = .24f), start, end, 3.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White.copy(alpha = if (enabled) .95f else .4f), start, thumb, 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = if (enabled) 1f else .4f), 6.dp.toPx(), thumb)
    }
}
