package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

/** Root-space pointer and grab offset are retained throughout the gesture, even across rows. */
internal data class ShellCanopyCardDrag(val id: WindowId, val source: ShellCanopyWorkspace,
    val pointer: Offset,val grabOffset: Offset,val size: IntSize) {
    val center get() = pointer + grabOffset
    fun follow(point: Offset) = copy(pointer = point)
    fun destination(rows: Map<ShellCanopyWorkspace,Rect>): ShellCanopyWorkspace? =
        ShellCanopyWorkspace.entries.firstOrNull { it != source && rows[it]?.contains(pointer) == true }
}

/** Three compact desktop rows. Only application cards are interactive; headers are labels. */
@Composable
internal fun ShellCanopyOverview(scene: ImmersiveScene, state: ShellDesktopSnapshot,
    records: Map<WindowId,WindowRecord>, requestFrame: () -> Unit,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<ShellCanopyCardDrag?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val rows = remember { mutableStateMapOf<ShellCanopyWorkspace,Rect>() }
    val destination = drag?.destination(rows)
    ModelPresentationFrame(state.revision, drag, rootOrigin, destination, records)
    fun finish(id: WindowId, commit: Boolean) {
        val held = drag?.takeIf { it.id == id } ?: return
        val target = held.destination(rows)
        drag = null
        if (commit && target != null) scene.shell.request(ShellDesktopCommand.Move(listOf(id),
            ShellDestination.Canopy(workspace = target),keepViewport = true))
    }
    LaunchedEffect(state.revision) {
        val held = drag
        if (held != null && state.membership[held.id] != ShellMembership.Canopy(held.source)) drag = null
    }
    Box(modifier.fillMaxWidth().onGloballyPositioned {rootOrigin = it.positionInRoot()}) {
        Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (workspace in ShellCanopyWorkspace.entries) {
                val members = state.topology.canopyByWorkspace[workspace].orEmpty()
                val scroll = rememberLazyListState()
                ModelPresentationFrame(scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset)
                val highlighted = if (drag == null) workspace == state.activeCanopy else destination == workspace
                Row(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { rows[workspace] = it.boundsInRoot() }
                    .clip(RoundedCornerShape(12.dp)).workspaceClearGlassBackground(12.dp,highlighted)
                    .padding(horizontal = 5.dp,vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    // Read-only desktop number. No button, hit target, press or gaze feedback.
                    Box(Modifier.width(72.dp).fillMaxHeight(),contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.desktop_canopy_number,workspace.ordinal+1),
                            style = PicoTheme.typography.bodySmall,color = Color.White,maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (members.isEmpty()) Box(Modifier.weight(1f).fillMaxHeight(),contentAlignment = Alignment.CenterStart) {
                        Text(stringResource(R.string.desktop_canopy_empty),style = PicoTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = .7f),maxLines = 1)
                    } else LazyRow(Modifier.weight(1f).fillMaxHeight(),state = scroll,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),verticalAlignment = Alignment.CenterVertically) {
                        items(members,key = { it.id.raw }) { member ->
                            CanopyOverviewCard(member.id,workspace,records[member.id],drag?.id == member.id,
                                requestFrame,appIcon,
                                onStart = {held -> if (drag == null) drag = held},
                                onMove = {point -> drag?.takeIf { it.id == member.id }?.let {drag = it.follow(point)}},
                                onEnd = {finish(member.id,true)},onCancel = {finish(member.id,false)})
                        }
                    }
                }
            }
        }
        drag?.let { held ->
            // Input stays captured by the original card. Only this lifted visual follows the
            // absolute pointer, outside the LazyRow's clipping and without changing layout.
            val density = LocalDensity.current
            val width = with(density) {held.size.width.toDp()}
            val height = with(density) {held.size.height.toDp()}
            val topLeft = held.center - rootOrigin - Offset(held.size.width/2f,held.size.height/2f)
            CanopyOverviewCardFace(records[held.id],requestFrame,appIcon,
                Modifier.zIndex(2f).offset {IntOffset(topLeft.x.roundToInt(),topLeft.y.roundToInt())}
                    .size(width,height).graphicsLayer {scaleX=1.06f;scaleY=1.06f},lifted = true)
        }
    }
}

@Composable
private fun CanopyOverviewCard(id: WindowId,workspace: ShellCanopyWorkspace,record: WindowRecord?,
    carrying: Boolean,requestFrame: () -> Unit,appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,
    onStart: (ShellCanopyCardDrag) -> Unit,onMove: (Offset) -> Unit,onEnd: () -> Unit,onCancel: () -> Unit) {
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    ModelPresentationFrame(record,carrying)
    CanopyOverviewCardFace(record,requestFrame,appIcon,
        Modifier.width(64.dp).fillMaxHeight().onGloballyPositioned {coordinates=it}
            .workspaceControlFeedback(!carrying)
            .pointerInput(id,workspace) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        coordinates?.takeIf {it.isAttached}?.let {c ->
                            val point = c.localToRoot(position)
                            val center = c.localToRoot(Offset(c.size.width/2f,c.size.height/2f))
                            start(ShellCanopyCardDrag(id,workspace,point,center-point,c.size))
                        }
                    },
                    onDrag = { change,_ ->
                        coordinates?.takeIf {it.isAttached}?.let { move(it.localToRoot(change.position)) }
                        change.consume()
                    },
                    onDragEnd = {end()},
                    onDragCancel = {cancel()})
            }
            .graphicsLayer {alpha=if(carrying) .24f else 1f})
}

@Composable
private fun CanopyOverviewCardFace(record: WindowRecord?,requestFrame: () -> Unit,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,modifier: Modifier,lifted: Boolean = false) {
    val title = navigationTitle(record,stringResource(R.string.model_application_window))
    Column(modifier.navigationCardSurface(lifted).padding(horizontal = 3.dp,vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(26.dp),contentAlignment = Alignment.Center) { appIcon(record,requestFrame) }
        Text(title,style = PicoTheme.typography.labelSmall,color = Color.White,maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
}
