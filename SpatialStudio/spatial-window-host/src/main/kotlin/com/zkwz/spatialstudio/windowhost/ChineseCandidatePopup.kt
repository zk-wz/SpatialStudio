@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceSpatialPopup as SpatialPopup

/** Cursor coordinates and popup offsets use the same parent-window pixels; z elevation belongs to PICO. */
internal class ChineseCandidatePosition(private val left: Int, private val top: Int, private val bottom: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val limit = if (anchorBounds.width > 1 && anchorBounds.height > 1) anchorBounds else IntRect(IntOffset.Zero, windowSize)
        val x = left.coerceIn(limit.left, (limit.right - popupContentSize.width).coerceAtLeast(limit.left))
        return IntOffset(x, bottom + gap)
    }
}

/** Compact input panel attached to the focused application's cursor, with no editor-focus transfer. */
@Composable
internal fun ChineseCandidatePopup(panel: ChineseCandidatePanel, cursor: RectF, input: ChineseInputController, scalePercent: Int,
    attach: (View) -> Unit, detach: (View) -> Unit, firstCandidateBounds: (RectF) -> Unit) {
    val density = LocalDensity.current
    // Guest cursor height is already in physical parent-window pixels, unlike Spatial UI dp/sp.
    val scale = scalePercent / 100f
    val fontPx = (cursor.height() * .9f).coerceIn(20f, 28f) * scale
    val candidateFont = with(density) { fontPx.toSp() }
    val labelFont = with(density) { (fontPx * .7f).toSp() }
    val captionFont = with(density) { (fontPx * .8f).toSp() }
    val horizontalPadding = with(density) { (8f * scale).toDp() }
    val verticalPadding = with(density) { (6f * scale).toDp() }
    val spacing = with(density) { (4f * scale).toDp() }
    val gap = with(density) { 8.dp.roundToPx() }
    val position = remember(cursor.left, cursor.top, cursor.bottom, gap) {
        ChineseCandidatePosition(cursor.left.toInt(), cursor.top.toInt(), cursor.bottom.toInt(), gap)
    }
    SpatialPopup(
        onDismissRequest = {}, popupPositionProvider = position,
        cornerRadius = 8.dp, defaultMinWidth = Dp.Unspecified, defaultMinHeight = Dp.Unspecified,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false,
            dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false),
    ) {
        val view = LocalView.current
        DisposableEffect(view) { attach(view.rootView); onDispose { detach(view.rootView) } }
        Column(Modifier.handProtectedContent().background(Color(0xF0202228), RoundedCornerShape(8.dp)).padding(horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing)) {
            if (panel.preedit.isNotEmpty()) Text(panel.preedit, color = Color(0xFF9DC8FF), fontSize = captionFont,
                lineHeight = captionFont * 1.25f, maxLines = 1, softWrap = false)
            val scroll = rememberScrollState()
            Row(Modifier.workspaceScrollMotion(scroll, horizontal = true).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                panel.candidates.forEachIndexed { index, candidate ->
                    Row(Modifier.background(if (index == panel.selected) Color(0xFF3E6092) else Color.Transparent, RoundedCornerShape(5.dp))
                        .onGloballyPositioned { coordinates ->
                            if (index == 0) coordinates.boundsInWindow().let { firstCandidateBounds(RectF(it.left, it.top, it.right, it.bottom)) }
                        }.clickable { input.select(panel, index) }.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        Text(candidate.label.ifEmpty { (index + 1).toString() }, color = Color(0xFFADB4C2), fontSize = labelFont,
                            lineHeight = labelFont * 1.25f, maxLines = 1, softWrap = false)
                        Text(candidate.text, color = Color.White, fontSize = candidateFont, fontWeight = FontWeight.Medium,
                            lineHeight = candidateFont * 1.25f, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (panel.previous) Text("‹", Modifier.clickable { input.page(panel, false) }.padding(horizontalPadding), color = Color.White,
                    fontSize = candidateFont, lineHeight = candidateFont * 1.25f)
                if (panel.next) Text("›", Modifier.clickable { input.page(panel, true) }.padding(horizontalPadding), color = Color.White,
                    fontSize = candidateFont, lineHeight = candidateFont * 1.25f)
            }
        }
    }
}
