package com.zkwz.spatialstudio.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Drawn over the scroll container so the indicator follows its viewport and never takes input. */
@Composable
internal fun Modifier.managementScrollbar(state: ScrollState, horizontal: Boolean = false): Modifier = managementScrollbar(state.isScrollInProgress, horizontal) { viewport ->
    val content = viewport + state.maxValue
    (viewport / content) to (if (state.maxValue > 0) state.value.toFloat() / state.maxValue else 0f)
}

@Composable
internal fun Modifier.managementScrollbar(state: LazyStaggeredGridState, columns: Int): Modifier = managementScrollbar(state.isScrollInProgress) { height ->
    val layout = state.layoutInfo
    val visible = layout.visibleItemsInfo
    if (visible.isEmpty() || !state.canScrollBackward && !state.canScrollForward) return@managementScrollbar 1f to 0f
    var heights = 0
    var indices = 0L
    var offsets = 0L
    for (item in visible) {
        heights += item.size.height
        indices += item.index
        offsets += item.offset.y
    }
    val stride = heights.toFloat() / visible.size + layout.mainAxisItemSpacing
    val content = (layout.totalItemsCount.toFloat() / columns * stride - layout.mainAxisItemSpacing + layout.beforeContentPadding + layout.afterContentPadding).coerceAtLeast(height + 1f)
    // Staggered lanes advance independently; estimate progress from actual item offsets.
    val position = (indices.toDouble() / columns * stride - offsets).toFloat() / visible.size
    (height / content) to when {
        !state.canScrollBackward -> 0f
        !state.canScrollForward -> 1f
        else -> (position / (content - height)).coerceIn(0f, 1f)
    }
}

@Composable
internal fun Modifier.managementScrollbar(state: LazyListState): Modifier = managementScrollbar(state.isScrollInProgress) { height ->
    val layout = state.layoutInfo
    val visible = layout.visibleItemsInfo
    val average = visible.map { it.size }.average().toFloat()
    val stride = average + layout.mainAxisItemSpacing
    val content = layout.totalItemsCount * stride - layout.mainAxisItemSpacing + layout.beforeContentPadding + layout.afterContentPadding
    val position = state.firstVisibleItemIndex * stride + state.firstVisibleItemScrollOffset
    if (visible.isEmpty() || content <= height) 1f to 0f
    else (height / content) to when {
        !state.canScrollBackward -> 0f
        !state.canScrollForward -> 1f
        else -> (position / (content - height)).coerceIn(0f, 1f)
    }
}

@Composable
private fun Modifier.managementScrollbar(scrolling: Boolean, horizontal: Boolean = false, fractions: (Float) -> Pair<Float, Float>): Modifier {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) visible = true else {
            delay(900)
            visible = false
        }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "management-scrollbar")
    return drawWithContent {
        drawContent()
        val viewport = if (horizontal) size.width else size.height
        if (alpha <= 0f || viewport <= 0f) return@drawWithContent
        val (extent, progress) = fractions(viewport)
        if (!extent.isFinite() || extent <= 0f || extent >= 1f) return@drawWithContent
        val width = 4.dp.toPx()
        val track = (viewport - 8.dp.toPx()).coerceAtLeast(0f)
        val thumb = (track * extent).coerceIn(28.dp.toPx().coerceAtMost(track), track)
        val leading = 4.dp.toPx()
        val radius = CornerRadius(width / 2)
        if (horizontal) {
            val y = size.height - width - 2.dp.toPx()
            val position = if (layoutDirection == LayoutDirection.Rtl) 1f - progress else progress
            drawRoundRect(ManagementCaption.copy(alpha = 0.14f * alpha), Offset(leading, y), Size(track, width), radius)
            drawRoundRect(ManagementCaption.copy(alpha = 0.7f * alpha),
                Offset(leading + (track - thumb) * position, y), Size(thumb, width), radius)
        } else {
            val x = if (layoutDirection == LayoutDirection.Rtl) 2.dp.toPx() else size.width - width - 2.dp.toPx()
            drawRoundRect(ManagementCaption.copy(alpha = 0.14f * alpha), Offset(x, leading), Size(width, track), radius)
            drawRoundRect(ManagementCaption.copy(alpha = 0.7f * alpha),
                Offset(x, leading + (track - thumb) * progress), Size(width, thumb), radius)
        }
    }
}
