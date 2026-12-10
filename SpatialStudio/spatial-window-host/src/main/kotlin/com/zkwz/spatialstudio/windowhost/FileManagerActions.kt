package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.pico.spatial.ui.design.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import com.pico.spatial.ui.foundation.tooltip

internal enum class FileActionSymbol { MULTI, NEW_FOLDER, NEW_FILE, REFRESH, DUPLICATE, COPY, CUT, DELETE }

@Composable
internal fun FileLinkGlyph(directory: Boolean) {
    Canvas(Modifier.size(22.dp).semantics { contentDescription = "Symbolic link" }) {
        val u = size.width / 24f
        val color = FileManagerColors.Ink
        val outline = Path().apply {
            if (directory) {
                moveTo(3*u, 11*u); lineTo(3*u, 5*u); lineTo(10*u, 5*u)
                lineTo(12*u, 8*u); lineTo(21*u, 8*u); lineTo(21*u, 20*u); lineTo(16*u, 20*u)
            } else {
                moveTo(7*u, 11*u); lineTo(7*u, 3*u); lineTo(15*u, 3*u)
                lineTo(21*u, 9*u); lineTo(21*u, 21*u); lineTo(16*u, 21*u)
                moveTo(15*u, 3*u); lineTo(15*u, 9*u); lineTo(21*u, 9*u)
            }
        }
        drawPath(outline, color, style = Stroke(1.7f*u))
        val arrow = Path().apply {
            moveTo(3*u, 22*u); lineTo(3*u, 19*u); quadraticTo(3*u, 15*u, 7*u, 15*u)
            lineTo(13*u, 15*u); moveTo(9*u, 11*u); lineTo(13*u, 15*u); lineTo(9*u, 19*u)
        }
        drawPath(arrow, color, style = Stroke(1.7f*u, cap = StrokeCap.Round))
    }
}

@Composable
internal fun FileActionButton(symbol: FileActionSymbol, description: String, danger: Boolean = false, modifier: Modifier = Modifier, size: Dp = 28.dp, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (danger) FileManagerColors.Danger else FileManagerColors.Ink
    IconButton(onClick, enabled = enabled, modifier = modifier.size(size).tooltip(text = description).semantics { contentDescription = description },
        size = ButtonDefaults.Small, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = ink)) {
        FileActionGlyph(symbol, if (enabled) ink else ink.copy(alpha = .38f))
    }
}

/** Standard action pictograms only; file names never generate badges. */
@Composable
private fun FileActionGlyph(symbol: FileActionSymbol, color: Color) {
    val vector = when (symbol) {
        FileActionSymbol.MULTI -> R.drawable.ic_list_checks
        FileActionSymbol.NEW_FILE -> R.drawable.ic_file_create
        FileActionSymbol.DUPLICATE -> R.drawable.ic_file_duplicate
        else -> null
    }
    if (vector != null) {
        Icon(painter = painterResource(vector), contentDescription = null, modifier = Modifier.size(22.dp), tint = color)
        return
    }
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        fun pt(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, a: Float, b: Float) = drawLine(color, pt(x,y), pt(a,b), 1.7f*u, StrokeCap.Round)
        fun page(x: Float, y: Float) { line(x,y,x+11,y); line(x+11,y,x+11,y+14); line(x+11,y+14,x,y+14); line(x,y+14,x,y) }
        fun plus(x: Float, y: Float) { line(x-3,y,x+3,y); line(x,y-3,x,y+3) }
        when(symbol) {
            FileActionSymbol.NEW_FOLDER -> { drawPath(Path().apply { moveTo(3*u,7*u); lineTo(3*u,5*u); lineTo(10*u,5*u); lineTo(12*u,8*u); lineTo(21*u,8*u); lineTo(21*u,20*u); lineTo(3*u,20*u); close() }, color, style=Stroke(1.7f*u)); plus(12f,14f) }
            FileActionSymbol.MULTI, FileActionSymbol.NEW_FILE, FileActionSymbol.DUPLICATE -> Unit
            FileActionSymbol.REFRESH -> { drawArc(color, 40f, 290f, false, pt(4f,4f), androidx.compose.ui.geometry.Size(16*u,16*u), style = Stroke(1.7f*u)); line(19f,3f,19f,9f); line(19f,9f,13f,9f) }
            FileActionSymbol.COPY -> { page(8f,7f); line(4f,17f,4f,3f); line(4f,3f,15f,3f) }
            FileActionSymbol.CUT -> { drawCircle(color, 3*u, pt(6f,18f), style=Stroke(1.7f*u)); drawCircle(color, 3*u, pt(18f,18f), style=Stroke(1.7f*u)); line(8f,16f,18f,3f); line(16f,16f,6f,3f) }
            FileActionSymbol.DELETE -> { line(4f,6f,20f,6f); line(9f,3f,15f,3f); line(6f,6f,7f,21f); line(7f,21f,17f,21f); line(17f,21f,18f,6f); line(10f,10f,10f,17f); line(14f,10f,14f,17f) }
        }
    }
}

/** Decorative square states; the file row owns the checkbox semantics and full click target. */
@Composable
internal fun FileSelectionIndicator(selected: Boolean) {
    // design-style: custom-component — SDK 6.1.9 Checkbox only offers circular content; this row uses square selection states.
    Icon(painter = painterResource(if (selected) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox),
        contentDescription = null, modifier = Modifier.size(20.dp), tint = FileManagerColors.Ink)
}

/** Center on the visible bottom edge with 60% of the actual action-bar height inside the content. */
internal class FileSelectionPosition(private val contentEdgePx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize) = IntOffset(
        anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2,
        anchorBounds.bottom - contentEdgePx - (popupContentSize.height * .6f).roundToInt(),
    )
}

/** A public SDK foreground popup; one owner and no Activity or focus switch. */
@Composable
internal fun FileSelectionActions(writable: Boolean, english: Boolean, contentEdge: Dp, visible: Boolean, duplicate: () -> Unit, copy: () -> Unit, cut: () -> Unit, delete: () -> Unit) {
    fun label(zh: String,en: String) = if (english) en else zh
    val edgePx = with(LocalDensity.current) { contentEdge.roundToPx() }
    val position = remember(edgePx) { FileSelectionPosition(edgePx) }
    var lastWritable by remember { mutableStateOf(writable) }
    if (visible) SideEffect { lastWritable = writable }
    val shownWritable = if (visible) writable else lastWritable
    WorkspaceAnimatedPopup(visible = visible, onDismiss = {}, position = position, cornerRadius = 12.dp,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false,
            clippingEnabled = false, usePlatformDefaultWidth = false)) {
        PicoTheme {
            // design-style: opaque-root — compact selection toolbar has its own distinct light surface.
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(FileManagerColors.Menu).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FileActionButton(FileActionSymbol.DUPLICATE,label("创建副本","Duplicate"), size = 40.dp, enabled = shownWritable, onClick = duplicate)
                FileActionButton(FileActionSymbol.COPY,label("拷贝","Copy"), size = 40.dp, onClick = copy)
                FileActionButton(FileActionSymbol.CUT,label("剪切","Cut"), size = 40.dp, enabled = shownWritable, onClick = cut)
                FileActionButton(FileActionSymbol.DELETE,label("删除","Delete"),danger=true,size=40.dp,enabled=shownWritable,onClick=delete)
            }
        }
    }
}
