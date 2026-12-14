package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Icon
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

private val shelfWidth = WINDOW_FOCUS_SHELF_WIDTH_DP.dp
private val shelfHeight = WINDOW_FOCUS_SHELF_HEIGHT_DP.dp
private val shelfRow = 38.dp
private val rowGap = 3.dp
private val iconSize = 28.dp
private const val iconHoverScale = 1.14f
private val shelfSurface = Color(0xFF30343A) // design-style: fixed-figma-color focus shelf backplate
private val shelfInk = Color(0xFFF2F4F5) // design-style: fixed-figma-color focus shelf arrow and outline

internal fun focusShelfRowAfterInsertion(index: Int, from: Int, to: Int): Int = when {
    index == from -> to
    from < index && index <= to -> index - 1
    to <= index && index < from -> index + 1
    else -> index
}

private data class ShelfRows(
    val rowSize: Float,
    val stride: Float,
    val contentHeight: Float,
    val firstCenter: Float,
    val viewportHeight: Float,
    val centerX: Float,
    val count: Int,
) {
    fun center(index: Int, scroll: Int) = Offset(centerX, firstCenter + index * stride - scroll)
    fun rowAt(y: Float, scroll: Int): Int =
        ((y + scroll - firstCenter) / stride).roundToInt().coerceIn(0, count - 1)
}

private class ShelfDrag(
    val window: WindowId, val grabOffset: Offset, center: Offset, destination: Int,
) {
    var center by mutableStateOf(center)
    var destination by mutableStateOf(destination)
    var settling by mutableStateOf(false)
    var moved = false
        private set

    fun follow(position: Offset, rows: ShelfRows, scroll: Int) {
        val next = position + grabOffset
        if (next == center) return
        center = next
        moved = true
        updateDestination(rows, scroll)
    }

    fun updateDestination(rows: ShelfRows, scroll: Int) {
        if (rows.count > 0) destination = rows.rowAt(center.y, scroll)
    }
}

@Composable
internal fun WindowFocusShelf(
    scene: ImmersiveScene,
    group: ShellWindowFocus.Group,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,
) {
    ModelPanel(ModelPanelAnchor.LEFT, widthM = WINDOW_FOCUS_SHELF_WIDTH_M, semanticKey = WINDOW_FOCUS_SHELF_KEY,
        motion = WorkspacePanelMotion(0, 0, 1f, 0f), ownerKey = group) {
        val region = rememberModelHoverRegion()
        val model = scene.windowFocus
        val reduced = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        val moveMillis = if (reduced) 0 else 155
        val highlight by animateFloatAsState(if (model.moving(group)) 1f else 0f, tween(moveMillis), label = "focus-shelf-tint")
        val raster = LocalModelHoverRaster.current
        val requestFrame: () -> Unit = remember(raster) { { raster?.requestFrame() } }
        val scroll = rememberScrollState()
        var drag by remember(group) { mutableStateOf<ShelfDrag?>(null) }
        val shelfCoordinates = remember(group) { mutableStateOf<LayoutCoordinates?>(null) }
        val density = LocalDensity.current
        val members = group.order.windows
        val count = members.size
        val rows = with(density) {
            val row = shelfRow.toPx()
            val stride = row + rowGap.toPx()
            val viewport = shelfHeight.toPx()
            val used = stride * count - rowGap.toPx()
            val content = maxOf(viewport, used + 12.dp.toPx())
            ShelfRows(row, stride, content, (content - used + row) / 2f, viewport, shelfWidth.toPx() / 2f, count)
        }
        val latestRows by rememberUpdatedState(rows)
        val hoverEnabled = drag == null && region.hovered

        fun finishDrag(window: WindowId, commit: Boolean) {
            val held = drag?.takeIf { it.window == window && !it.settling } ?: return
            if (commit) group.order.reorder(held.window, held.destination)
            held.settling = true
        }

        val held = drag
        val from = if (held == null || held.settling) -1 else members.indexOf(held.window)
        LaunchedEffect(held, held?.settling, count) {
            if (held == null) return@LaunchedEffect
            if (held.window !in members) {
                if (drag === held) drag = null
                return@LaunchedEffect
            }
            if (held.settling) return@LaunchedEffect
            if (scroll.maxValue == 0) return@LaunchedEffect
            var previous = withFrameNanos { it }
            while (drag === held && !held.settling) {
                val now = withFrameNanos { it }
                val layout = latestRows
                val edge = layout.rowSize
                val fraction = when {
                    held.center.y < edge -> (held.center.y - edge) / edge
                    held.center.y > layout.viewportHeight - edge ->
                        (held.center.y - layout.viewportHeight + edge) / edge
                    else -> 0f
                }.coerceIn(-1f, 1f)
                if (held.moved && fraction != 0f) {
                    val dt = ((now - previous) / 1_000_000_000f).coerceAtMost(.05f)
                    scroll.scrollBy(fraction * layout.stride * 6f * dt)
                    held.updateDestination(layout, scroll.value)
                }
                previous = now
            }
        }
        ModelPresentationFrame(highlight)

        Box(Modifier.requiredSize(shelfWidth, shelfHeight)
            .onGloballyPositioned { coordinates ->
                shelfCoordinates.value = coordinates
                region.update(coordinates)
            }
            .clip(RoundedCornerShape(8.dp))
            .drawBehind {
                drawRect(shelfSurface.copy(alpha = .18f))
                drawRect(ShellPreviewAppearance.fill.copy(alpha = .12f * highlight))
                drawRoundRect(shelfInk.copy(alpha = .17f + .19f * highlight),
                    cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
            }) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(with(density) { rows.contentHeight.toDp() })) {
                    val destination = held?.destination ?: 0
                    val insertionAlpha by animateFloatAsState(if (from >= 0) .65f else 0f,
                        tween(moveMillis), label = "focus-shelf-insertion")
                    val insertionY by animateFloatAsState(rows.center(destination, 0).y - rows.rowSize / 2f,
                        tween(moveMillis), label = "focus-shelf-insertion-position")
                    ModelPresentationFrame(insertionAlpha, insertionY)
                    if (insertionAlpha > 0f) {
                        Box(Modifier.align(Alignment.TopCenter).offset { IntOffset(0, insertionY.roundToInt()) }
                            .size(shelfRow).drawBehind {
                                drawRoundRect(ShellPreviewAppearance.rim.copy(alpha = insertionAlpha),
                                    cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx() *
                                        ShellPreviewAppearance.rimWidthScale))
                            })
                    }
                    members.forEachIndexed { index, window ->
                        key(window) {
                            val target = if (from < 0) index else focusShelfRowAfterInsertion(index, from, destination)
                            val y by animateFloatAsState(rows.center(target, 0).y - rows.rowSize / 2f,
                                tween(moveMillis), label = "focus-shelf-slot")
                            ModelPresentationFrame(y)
                            val rowCoordinates = remember { mutableStateOf<LayoutCoordinates?>(null) }
                            val carrying = held?.window == window
                            FocusShelfRow(scene, window, moveMillis, hoverEnabled, appIcon, requestFrame,
                                Modifier.align(Alignment.TopCenter).offset { IntOffset(0, y.roundToInt()) }
                                    .onGloballyPositioned { rowCoordinates.value = it }
                                    .pointerInput(group, window) {
                                        fun shelfPoint(position: Offset): Offset? {
                                            val shelf = shelfCoordinates.value?.takeIf { it.isAttached } ?: return null
                                            val row = rowCoordinates.value?.takeIf { it.isAttached } ?: return null
                                            return shelf.localPositionOf(row, position)
                                        }
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { position ->
                                                val row = rowCoordinates.value
                                                val source = group.order.windows.indexOf(window)
                                                if (!scene.onboarding.active && drag == null && row != null && source >= 0) {
                                                    val pointer = shelfPoint(position)
                                                    val center = shelfPoint(Offset(row.size.width / 2f, row.size.height / 2f))
                                                    if (pointer != null && center != null)
                                                        drag = ShelfDrag(window, center - pointer, center, source)
                                                }
                                            },
                                            onDragEnd = { finishDrag(window, true) },
                                            onDragCancel = { finishDrag(window, false) },
                                            onDrag = { change, _ ->
                                                val current = drag?.takeIf { it.window == window && !it.settling }
                                                if (current != null) shelfPoint(change.position)?.let { point ->
                                                    current.follow(point, latestRows, scroll.value)
                                                }
                                            },
                                        )
                                    }
                                    .graphicsLayer { alpha = if (carrying) 0f else 1f },
                                active = window == group.main)
                        }
                    }
                }
            }
            if (held != null && held.window in members) {
                val settle = remember(held) { Animatable(0f) }
                LaunchedEffect(held, held.settling) {
                    if (held.settling) {
                        settle.animateTo(1f, tween(moveMillis))
                        if (drag === held) drag = null
                    }
                }
                val target = rows.center(members.indexOf(held.window), scroll.value)
                val center = if (held.settling) held.center + (target - held.center) * settle.value else held.center
                val scale = iconHoverScale + .05f - .05f * settle.value
                ModelPresentationFrame(center, scale)
                ShelfIcon(scene, held.window, scale, appIcon, requestFrame,
                    Modifier.offset {
                        IntOffset((center.x - shelfWidth.toPx() / 2f).roundToInt(),
                            (center.y - shelfRow.toPx() / 2f).roundToInt())
                    }, active = held.window == group.main)
            }
        }
    }
}

@Composable
private fun FocusShelfRow(
    scene: ImmersiveScene, id: WindowId,
    moveMillis: Int, hoverEnabled: Boolean, appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,
    requestFrame: () -> Unit, modifier: Modifier, active: Boolean,
) {
    val region = rememberModelHoverRegion()
    val hoveredScale by animateFloatAsState(if (hoverEnabled && region.hovered) iconHoverScale else 1f,
        tween(moveMillis), label = "focus-shelf-icon-hover")
    ModelPresentationFrame(hoveredScale, active)
    val label = navigationTitle(scene.host.registry.windows.value[id], stringResource(R.string.model_application_window))
    val interaction = if (active || !scene.onboarding.canSelectFocus(id)) Modifier else Modifier.clickable(remember { MutableInteractionSource() },
        indication = null, role = Role.Button) { if(scene.onboarding.canSelectFocus(id))scene.windowFocus.select(id) }
    ShelfIcon(scene, id, hoveredScale, appIcon, requestFrame,
        modifier.onGloballyPositioned(region::update).then(interaction)
            .semantics { contentDescription = label; if (active) selected = true }, active)
}

@Composable
private fun ShelfIcon(
    scene: ImmersiveScene, id: WindowId, scale: Float,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit, requestFrame: () -> Unit,
    modifier: Modifier, active: Boolean,
) {
    Box(modifier.size(shelfWidth, shelfRow), contentAlignment = Alignment.Center) {
        Box(Modifier.size(iconSize).graphicsLayer { scaleX = scale; scaleY = scale }
            .onGloballyPositioned {if(scene.onboarding.active)scene.onboarding.recordFocusIcon(id,it.boundsInRoot())}) {
            appIcon(scene.host.registry.windows.value[id], requestFrame)
        }
        if (active) Icon(painterResource(R.drawable.ic_window_side_arrow), contentDescription = null,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp).size(11.dp), tint = shelfInk)
    }
}
