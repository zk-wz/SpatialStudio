package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

/** Root-space pointer and grab offset are retained throughout the gesture, even across rows. */
internal data class ShellOverviewCardDrag(val id: WindowId, val source: ShellDestination,
    val pointer: Offset,val grabOffset: Offset,val size: IntSize) {
    val center get() = pointer + grabOffset
    fun follow(point: Offset) = copy(pointer = point)
    fun destination(rows: Map<ShellDestination,Rect>): ShellDestination? =
        rows.entries.firstOrNull { it.key != source && it.value.contains(pointer) }?.key
}

/** The accepted transition is the only temporary source of projected membership. */
internal fun overviewTopology(committed: ShellDesktopTopology, pending: ShellDesktopTopology?,
    acceptedId: Long?, transitionId: Long): ShellDesktopTopology =
    if(acceptedId!=null && acceptedId==transitionId) pending ?: committed else committed

internal data class ShellOverviewRow(val destination: ShellDestination, val members: List<WindowId>,
    val labelNumber: Int, val active: Boolean)

internal fun overviewMemberDestination(membership: ShellMembership?): ShellDestination? = when (membership) {
    is ShellMembership.Canopy -> ShellDestination.Canopy(workspace = membership.workspace)
    is ShellMembership.Tiled -> ShellDestination.Workspace(membership.workspace)
    else -> null
}

/** Virtual edge rows are destinations only: the Move transaction assigns real workspace IDs. */
internal fun shellOverviewRows(state: ShellDesktopSnapshot, topology: ShellDesktopTopology): List<ShellOverviewRow> {
    if(state.mode == ShellDesktopMode.CANOPY) return ShellCanopyWorkspace.entries.map { workspace ->
        ShellOverviewRow(ShellDestination.Canopy(workspace = workspace),topology.canopyByWorkspace[workspace].orEmpty().map {it.id},
            workspace.ordinal+1,workspace==state.activeCanopy)
    }
    val tracks=topology.rows
    val activeIndex=state.activeRow?.let {topology.rowPositions[it]} ?: 0
    return buildList {
        val first=tracks.firstOrNull()
        if(first!=null && first.columns.isNotEmpty()) add(ShellOverviewRow(ShellDestination.WorkspaceEdge(first.id,true),
            emptyList(),activeIndex+1,false))
        tracks.forEachIndexed {index,row ->
            add(ShellOverviewRow(ShellDestination.Workspace(row.id),row.columns.map {it.slot.id},activeIndex-index,row.id==state.activeRow))
        }
        val last=tracks.lastOrNull()
        if(last!=null && last.columns.isNotEmpty()) add(ShellOverviewRow(ShellDestination.WorkspaceEdge(last.id,false),
            emptyList(),activeIndex-tracks.size,false))
    }
}

private data class OverviewCardLanding(val held: ShellOverviewCardDrag,val transitionId: Long?)

/** Shared desktop/track overview with one capture, accepted plan and landing path. */
@Composable
internal fun ShellRegionOverview(scene: ImmersiveScene, state: ShellDesktopSnapshot,
    records: Map<WindowId,WindowRecord>, requestFrame: () -> Unit,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<ShellOverviewCardDrag?>(null) }
    var landing by remember { mutableStateOf<OverviewCardLanding?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val rows = remember { mutableStateMapOf<ShellDestination,Rect>() }
    val slots = remember { mutableStateMapOf<Pair<ShellDestination,WindowId>,Offset>() }
    val transitions=scene.shell.transitions
    val phase by transitions.phases.collectAsStateWithLifecycle()
    val committed=scene.shell.desktop.state.value
    val release=landing
    val pending=transitions.pendingPlan?.takeIf {release?.transitionId==transitions.transitionId}
    val topology=overviewTopology(committed.topology,pending?.topology?.topology,release?.transitionId,transitions.transitionId)
    val displayRows=remember(committed.mode,committed.activeRow,committed.activeCanopy,topology) {
        shellOverviewRows(committed,topology)
    }
    val canopy=committed.mode==ShellDesktopMode.CANOPY
    val landingWorkspace=release?.let {overviewMemberDestination(topology.membership[it.held.id])}
    val landingCenter=release?.let {held ->landingWorkspace?.let {slots[it to held.held.id]}}
    val reducedMotion=(scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    val motion=remember(release) {release?.let {Animatable(it.held.center,Offset.VectorConverter)}}
    var landedWorkspace by remember(release) {mutableStateOf<ShellDestination?>(null)}
    val settling=release!=null && landingWorkspace!=null && landedWorkspace!=landingWorkspace
    val landingScale by animateFloatAsState(if(drag!=null)1.06f else 1f,tween(if(reducedMotion)0 else 180),label="overview-card-lift")
    val destination = drag?.destination(rows) ?: landingWorkspace.takeIf {settling}
    val trackScroll=rememberLazyListState(initialFirstVisibleItemIndex=(displayRows.indexOfFirst {it.active}-2).coerceAtLeast(0))
    ModelPresentationFrame(state.revision,committed.revision,phase,drag,release,rootOrigin,destination,records,motion?.value,landingScale,settling,
        trackScroll.firstVisibleItemIndex,trackScroll.firstVisibleItemScrollOffset)
    LaunchedEffect(release,landingWorkspace,landingCenter) {
        if(release!=null && landingWorkspace!=null && landingCenter!=null && motion!=null) {
            if(landedWorkspace==landingWorkspace)motion.snapTo(landingCenter)
            else {
                motion.animateTo(landingCenter,tween(if(reducedMotion)0 else 180))
                landedWorkspace=landingWorkspace
            }
        }
    }
    LaunchedEffect(release,pending,settling,phase) {
        if(release!=null && pending==null && !settling)landing=null
    }
    LaunchedEffect(committed.activeRow,canopy) {
        if(!canopy && drag==null && release==null) {
            val index=displayRows.indexOfFirst {it.active}
            if(index>=0 && trackScroll.layoutInfo.visibleItemsInfo.none {it.index==index})
                trackScroll.scrollToItem((index-2).coerceAtLeast(0))
        }
    }
    LaunchedEffect(release,landingWorkspace,displayRows) {
        if(!canopy && release!=null && landingWorkspace!=null) {
            val index=displayRows.indexOfFirst {it.destination==landingWorkspace}
            if(index>=0 && trackScroll.layoutInfo.visibleItemsInfo.none {it.key==landingWorkspace.toString()})
                trackScroll.scrollToItem(index)
        }
    }
    fun finish(id: WindowId, commit: Boolean) {
        val held = drag?.takeIf { it.id == id } ?: return
        val target = held.destination(rows)
        val result=if(commit && target!=null) scene.shell.request(ShellDesktopCommand.Move(listOf(id),
            target,keepViewport = true,fromOverview = true)) else null
        if(result is ShellCommandResult.Accepted) landing=OverviewCardLanding(held,result.id)
        else if(landing==null)landing=OverviewCardLanding(held,null)
        drag = null
    }
    LaunchedEffect(state.revision) {
        val held = drag
        if (held != null && overviewMemberDestination(committed.membership[held.id]) != held.source) drag = null
    }
    @Composable fun OverviewRow(row: ShellOverviewRow, rowModifier: Modifier) {
        val workspace=row.destination
        val members=row.members
        val scroll = rememberLazyListState()
        ModelPresentationFrame(scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset)
        val highlighted=if(canopy && destination!=null)destination==workspace else row.active || destination==workspace
        DisposableEffect(workspace) {onDispose {rows.remove(workspace)}}
        LaunchedEffect(release,landingWorkspace,members) {
            if(release!=null && landingWorkspace==workspace) {
                val index=members.indexOf(release.held.id)
                if(index>=0 && scroll.layoutInfo.visibleItemsInfo.none {it.key==release.held.id.raw})
                    scroll.scrollToItem(index)
            }
        }
        Row(rowModifier.fillMaxWidth().onGloballyPositioned {rows[workspace]=it.boundsInRoot()}
            .padding(horizontal = 5.dp,vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.width(72.dp).fillMaxHeight(),contentAlignment = Alignment.Center) {
                val number=if(row.labelNumber>0)"+${row.labelNumber}" else row.labelNumber.toString()
                Text(if(canopy)stringResource(R.string.desktop_canopy_number,row.labelNumber)
                    else stringResource(R.string.desktop_track_number,number),
                    style=PicoTheme.typography.bodySmall,color=if(highlighted)ShellWindowControlAppearance.selectedColor else Color.White,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if(members.isEmpty()) Box(Modifier.weight(1f).fillMaxHeight(),contentAlignment=Alignment.CenterStart) {
                Text(stringResource(R.string.desktop_canopy_empty),style=PicoTheme.typography.bodySmall,
                    color=Color.White.copy(alpha=.7f),maxLines=1)
            } else LazyRow(Modifier.weight(1f).fillMaxHeight(),state=scroll,
                horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                items(members,key={it.raw}) {id ->
                    val key=workspace to id
                    DisposableEffect(key) {onDispose {slots.remove(key)}}
                    val hidden=settling && release?.held?.id==id
                    OverviewCard(id,workspace,records[id],drag?.id==id,requestFrame,appIcon,
                        modifier=Modifier.animateItem(fadeInSpec=null,fadeOutSpec=null,placementSpec=tween(if(reducedMotion)0 else 180)),
                        hidden=hidden,canDrag=!hidden && overviewMemberDestination(committed.membership[id])==workspace,
                        onSlot={slots[key]=it},onStart={held ->if(drag==null)drag=held},
                        onMove={point ->drag?.takeIf {it.id==id}?.let {drag=it.follow(point)}},
                        onEnd={finish(id,true)},onCancel={finish(id,false)})
                }
            }
        }
    }
    Box(modifier.fillMaxWidth().onGloballyPositioned {rootOrigin=it.positionInRoot()}) {
        if(canopy) Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            displayRows.forEach {row -> key(row.destination) {OverviewRow(row,Modifier.weight(1f))}}
        } else LazyColumn(Modifier.fillMaxSize(),state=trackScroll,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            items(displayRows,key={it.destination.toString()}) {row ->
                OverviewRow(row,Modifier.height(54.dp))
            }
        }
        fun floatingPosition(held:ShellOverviewCardDrag,center:Offset)=
            center-rootOrigin-Offset(held.size.width/2f,held.size.height/2f)
        val density=LocalDensity.current
        val floating=if(settling && motion!=null)listOf(release.held to motion.value) else emptyList()
        (floating+listOfNotNull(drag?.let {it to it.center})).forEach { (held,center) ->
            val width=with(density) {held.size.width.toDp()}
            val height=with(density) {held.size.height.toDp()}
            val topLeft=floatingPosition(held,center)
            OverviewCardFace(records[held.id],requestFrame,appIcon,
                Modifier.zIndex(2f).offset {IntOffset(topLeft.x.roundToInt(),topLeft.y.roundToInt())}
                    .size(width,height).graphicsLayer {scaleX=landingScale;scaleY=landingScale},lifted=true)
        }
    }
}

@Composable
private fun OverviewCard(id: WindowId,workspace: ShellDestination,record: WindowRecord?,
    carrying: Boolean,requestFrame: () -> Unit,appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,
    modifier:Modifier,hidden:Boolean,canDrag:Boolean,onSlot:(Offset)->Unit,
    onStart: (ShellOverviewCardDrag) -> Unit,onMove: (Offset) -> Unit,onEnd: () -> Unit,onCancel: () -> Unit) {
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    ModelPresentationFrame(record,carrying,hidden,canDrag)
    OverviewCardFace(record,requestFrame,appIcon,
        modifier.width(64.dp).fillMaxHeight().onGloballyPositioned {
            coordinates=it
            onSlot(it.localToRoot(Offset(it.size.width/2f,it.size.height/2f)))
        }.pointerInput(id,workspace,canDrag) {
                if(!canDrag)return@pointerInput
                awaitEachGesture {
                    val down=awaitFirstDown()
                    val c=coordinates?.takeIf {it.isAttached} ?: return@awaitEachGesture
                    val point=c.localToRoot(down.position)
                    val center=c.localToRoot(Offset(c.size.width/2f,c.size.height/2f))
                    // The card owns its press immediately; the surrounding row still receives
                    // scrolling that starts outside a card. No long-press dwell or delayed re-pick.
                    down.consume()
                    start(ShellOverviewCardDrag(id,workspace,point,center-point,c.size))
                    var released=false
                    try {
                        released=drag(down.id) { change ->
                            coordinates?.takeIf {it.isAttached}?.let {move(it.localToRoot(change.position))}
                            change.consume()
                        }
                    } finally {
                        if(released)end() else cancel()
                    }
                }
            }
            .graphicsLayer {alpha=if(hidden)0f else if(carrying).24f else 1f},interactive=canDrag,carrying=carrying)
}

@Composable
private fun OverviewCardFace(record: WindowRecord?,requestFrame: () -> Unit,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit,modifier: Modifier,lifted: Boolean = false,
    interactive: Boolean = false,carrying: Boolean = false) {
    val title = navigationTitle(record,stringResource(R.string.model_application_window))
    val fill=if(lifted) WorkspacePanelMaterial.clearGlassTopTint else WorkspacePanelMaterial.clearGlassMiddleTint
    // Only cards have a background. The clip must wrap both the content and the recorded hover.
    Column(modifier.clip(RoundedCornerShape(NavigationCardGeometry.Corner.dp)).background(fill)
        .then(if(interactive)Modifier.workspaceControlFeedback(!carrying) else Modifier)
        .padding(horizontal = 3.dp,vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(26.dp),contentAlignment = Alignment.Center) { appIcon(record,requestFrame) }
        Text(title,style = PicoTheme.typography.labelSmall,color = Color.White,maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
}
