package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Candidate and task cards are bounded presentations, never WindowRecords: they own a small anchor
 * Entity, a scheduler target and at most one shared-protocol host raster. Current tiled members
 * retain their real bodies; only background focus tasks use interactive rack cards.
 */
internal enum class ShellDesktopCardKind { SNAP_GRID, GHOST, RACK }

/** One snapped target span on a column's dot lattice; [topM] is row-local. */
internal data class ShellGridHighlight(
    val column: ShellColumnId,
    val widthCells: Int,
    val heightCells: Int,
    val topM: Float,
    /** Target left edge relative to the grid card centre, so a wider backdrop keeps a cell-exact highlight. */
    val leftM: Float = 0f,
    /** Target member; the row card resolves its real slot in the preview plan. */
    val windowId: WindowId? = null,
)

/** Pure visibility model: which planned members need a spatial candidate at this boundary. */
internal data class ShellDesktopCardSpec(
    val windowId: WindowId,
    val kind: ShellDesktopCardKind,
    val pose: ShellPose,
    val widthM: Float,
    val heightM: Float,
    val contentSize: ShellContentSize,
    val taskId: ShellTaskId? = null,
    val key: String? = null,
    val gridHighlight: ShellGridHighlight? = null,
    /** Pre-attached during arrange; only the gesture phase makes the card visible. */
    val active: Boolean = true,
)

internal const val SHELL_DESKTOP_CARD_KEY_PREFIX = "desktop-card-"

internal fun shellDesktopCardKey(windowId: WindowId, kind: ShellDesktopCardKind, taskId: ShellTaskId? = null): String =
    "$SHELL_DESKTOP_CARD_KEY_PREFIX${kind.name.lowercase()}-${taskId?.raw ?: windowId.raw}"

/** Cheap key test for component routing before the presentation is touched. */
internal fun isShellDesktopCardKey(key: Any): Boolean =
    key is String && key.startsWith(SHELL_DESKTOP_CARD_KEY_PREFIX)


internal const val SHELL_GHOST_CARD_MAX_PX = 1536
/** Whole-cell margin around a column so the backdrop grid stays visible beside/under its window. */
internal const val SHELL_SNAP_GRID_PADDING_CELLS = 2
private const val SHELL_GRID_MAX_PX = 1024
private const val SHELL_THUMBNAIL_MAX_PX = 512

/** Quantizes only texture resolution; the physical face size always comes from the meter fields. */
internal fun shellDesktopCardPixelsPerMeter(scene: ImmersiveScene): Float = scene.defaultPixelsPerMeter()

/** Pixel budgets follow content: readable target labels are not low-resolution frozen thumbnails. */
internal fun shellDesktopCardPixels(kind: ShellDesktopCardKind, widthM: Float, heightM: Float, pixelsPerMeter: Float): ShellContentSize {
    require(widthM.isFinite() && heightM.isFinite() && widthM>0f && heightM>0f && pixelsPerMeter.isFinite() && pixelsPerMeter>0f)
    val rawWidth = widthM * pixelsPerMeter
    val rawHeight = heightM * pixelsPerMeter
    val maximum=when(kind) {
        ShellDesktopCardKind.GHOST ->SHELL_GHOST_CARD_MAX_PX
        ShellDesktopCardKind.SNAP_GRID ->SHELL_GRID_MAX_PX
        else ->SHELL_THUMBNAIL_MAX_PX
    }
    val fit = min(1f, min(maximum / rawWidth, maximum / rawHeight))
    return ShellContentSize((rawWidth * fit).roundToInt().coerceAtLeast(1), (rawHeight * fit).roundToInt().coerceAtLeast(1))
}
internal fun shellDesktopEnvelopePose(plan: ShellDesktopPlan,window: ShellPlannedWindow): ShellPose? {
    val body=window.pose?:return null
    val owner=plan.topology.membership[window.id]
    if(owner is ShellMembership.Tiled) {
        val row=plan.topology.rows.firstOrNull {it.id==owner.workspace}?:return null
        val geometry=plan.tiledGeometry?.rows?.get(row.id)?:return null
        val position=geometry.positions[window.id]?:return null
        val u=geometry.arcs.getOrNull(position)?:return null
        return ShellCurvedViewport(plan.preferences)
            .project(window.rect,u,row.focusU,plan.reference)?.pose
    }
    val z=plan.reference.relative(body).position.z
    val position=plan.reference.compose(ShellPose(Vector3(window.rect.x.toFloat(),window.rect.y.toFloat(),z))).position
    return ShellPose(position,body.rotation)
}

/**
 * A preview transaction shows semi-transparent target slots only for windows that are not already
 * expanded on the current desktop. An existing member moves as its real window instead, so it must
 * never get a duplicate grey copy at the same target.
 */
internal fun shellDesktopCandidateSpecs(preview: ShellDesktopPlan?,
    existing: Set<WindowId> = emptySet()): List<ShellDesktopCardSpec> {
    if (preview == null) return emptyList()
    val result = ArrayList<ShellDesktopCardSpec>()
    for (id in preview.affected) {
        val window=preview.windows[id]?:continue
        if(window.pose==null || id in existing)continue
        val pose = shellDesktopEnvelopePose(preview,window) ?: continue
        result += ShellDesktopCardSpec(window.id,ShellDesktopCardKind.GHOST,pose,
            window.rect.width.toFloat(), window.rect.height.toFloat(), window.size)
    }
    return result
}

internal fun shellDesktopSnapGridKey(row: ShellWorkspaceId) =
    "${SHELL_DESKTOP_CARD_KEY_PREFIX}snap-grid-row-${row.raw}"

internal fun shellDesktopDragGhostKey(window: WindowId) =
    "${SHELL_DESKTOP_CARD_KEY_PREFIX}drag-ghost-${window.raw}"

/** The dragged member's landing slot stays a grey candidate while its real body follows the hand. */
internal fun shellDesktopDragGhostSpec(preview: ShellDesktopPlan, id: WindowId): ShellDesktopCardSpec? {
    val window = preview.windows[id] ?: return null
    if (window.pose == null) return null
    val pose = shellDesktopEnvelopePose(preview, window) ?: return null
    return ShellDesktopCardSpec(
        windowId = id,
        kind = ShellDesktopCardKind.GHOST,
        pose = pose,
        widthM = window.rect.width.toFloat(),
        heightM = window.rect.height.toFloat(),
        contentSize = window.size,
        key = shellDesktopDragGhostKey(id),
    )
}

/**
 * One static dot lattice for the complete visible row. The card is solved from the committed plan
 * once per arrange/plan change; gesture previews only move its highlight, never its physical
 * width, pose or dot size. This keeps one continuous snap surface instead of a separate grid
 * behind every window, and avoids resizing an AttachmentPanel during a pinch.
 */
internal fun shellDesktopSnapGridSpecs(plan: ShellDesktopPlan, highlight: ShellGridHighlight?,
    targetPlan: ShellDesktopPlan? = null): List<ShellDesktopCardSpec> {
    val state = plan.topology
    val rowId = state.activeRow ?: return emptyList()
    val rowIndex = state.topology.rowPositions[rowId] ?: return emptyList()
    val row = state.rows.getOrNull(rowIndex) ?: return emptyList()
    val geometry = plan.tiledGeometry?.rows?.get(rowId) ?: return emptyList()
    val visible = row.columns.mapNotNull { column ->
        val first = column.members.firstOrNull { plan.windows[it.id]?.interactive == true } ?: return@mapNotNull null
        val position = geometry.positions[first.id] ?: return@mapNotNull null
        Triple(geometry.rects[position], geometry.arcs[position], first.id)
    }
    if (visible.isEmpty()) return emptyList()
    val left = visible.minOf { it.first.left }
    val right = visible.maxOf { it.first.right }
    val centerX = (left + right) / 2
    val centerArc = (visible.first().second + visible.last().second) / 2
    val widthM = ((right - left) + 2 * SHELL_SNAP_GRID_PADDING_CELLS * ShellDesktopDefaults.CELL_M).toFloat()
    val heightM = ((ShellDesktopDefaults.ROW_HEIGHT + 2 * SHELL_SNAP_GRID_PADDING_CELLS) *
        ShellDesktopDefaults.CELL_M).toFloat()
    val gridRect = ShellRect(centerX, 0.0, widthM.toDouble(), heightM.toDouble())
    val projection = ShellCurvedViewport(plan.preferences)
        .project(gridRect, centerArc, row.focusU, plan.reference) ?: return emptyList()
    val target = highlight?.windowId?.let { id ->
        targetPlan?.windows?.get(id)?.rect ?: plan.windows[id]?.rect
    }?.let { rect ->
        highlight.copy(windowId = highlight.windowId, leftM = (rect.left - centerX).toFloat(), topM = rect.top.toFloat())
    }
    return listOf(ShellDesktopCardSpec(
        windowId = visible.first().third,
        kind = ShellDesktopCardKind.SNAP_GRID,
        pose = projection.pose.compose(ShellPose(Vector3(0f, 0f, -.04f))),
        widthM = widthM,
        heightM = heightM,
        contentSize = ShellContentSize(0, 0),
        key = shellDesktopSnapGridKey(row.id),
        gridHighlight = target,
    ))
}

/**
 * One live card. [key] and [target] stay stable for a (WindowId, kind) pair, [content] is created
 * once, and only pose/size facts are refreshed on later plans. Release order is binding, raster,
 * occlusion, anchor; late GPU or component callbacks see a closed object and stay inert.
 */
internal class ShellDesktopCard internal constructor(
    private val scene: ImmersiveScene,
    val key: String,
    val kind: ShellDesktopCardKind,
    val windowId: WindowId,
    val id: ShellRegionId,
    val anchor: Entity,
    initialSize: IntSize,
    initialWidthM: Float,
    initialHeightM: Float,
    initialContentSize: ShellContentSize,
    initialPose: ShellPose,
    val taskId: ShellTaskId? = null,
    initialActive: Boolean = true,
) {
    val target: ShellTargetId.Region = ShellTargetId.Region(id)
    /** Candidates are visual-only; only a background task rack owns card input. */
    val interactive: Boolean = kind == ShellDesktopCardKind.RACK
    val occlusion = ModelOcclusionVisual()

    var size by mutableStateOf(initialSize)
        private set
    var widthM by mutableFloatStateOf(initialWidthM)
        private set
    var heightM by mutableFloatStateOf(initialHeightM)
        private set
    var contentSize by mutableStateOf(initialContentSize)
        private set
    var gridHighlight by mutableStateOf<ShellGridHighlight?>(null)
        private set
    var active by mutableStateOf(initialActive)
        private set
    var pose: ShellPose = initialPose
        private set
    var geometry: ModelGeometry = ModelGeometry(initialSize.width, initialSize.height, 1L, initialWidthM, initialHeightM)
        private set

    private var targetPose = initialPose
    private var geometryRevision = 1L
    private var closed = false
    private val bindLease: AutoCloseable

    /** Single stable composition identity: no per-frame lambda and no presentation lookup. */
    val content: @Composable () -> Unit = { ShellDesktopCardContent(scene, this) }

    init {
        anchor.components.set(TransformComponent())
        scene.owner.addChild(anchor)
        bindLease = scene.scheduler.bind(target, pose) { position, rotation, scale, _ ->
            applyAnchorPose(position, rotation, scale)
        }
        val lease=checkNotNull(scene.scheduler.acquire(target,ShellPoseDriver.DESKTOP))
        scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale)
        lease.close()
    }

    /** Returns true when the planned pose moved and the shared scheduler must retarget this card. */
    internal fun update(spec: ShellDesktopCardSpec, pixelsPerMeter: Float): Boolean {
        if (closed) return false
        if (!spec.widthM.isFinite() || spec.widthM <= 0f ||
            !spec.heightM.isFinite() || spec.heightM <= 0f) return false
        if (spec.active != active) active = spec.active
        val nextPixels = shellDesktopCardPixels(kind,spec.widthM, spec.heightM, pixelsPerMeter)
        if (nextPixels.width != size.width || nextPixels.height != size.height ||
            spec.widthM != widthM || spec.heightM != heightM) {
            size = IntSize(nextPixels.width, nextPixels.height)
            widthM = spec.widthM
            heightM = spec.heightM
            geometryRevision++
            geometry = ModelGeometry(size.width, size.height, geometryRevision, widthM, heightM)
        }
        if (spec.contentSize != contentSize) contentSize = spec.contentSize
        if (spec.gridHighlight != gridHighlight) gridHighlight = spec.gridHighlight
        if (spec.pose == targetPose) return false
        targetPose = spec.pose
        return true
    }

    private fun applyAnchorPose(position: Vector3, rotation: Quat, scale: Float) {
        if (closed) return
        val transform = anchor.components.get<TransformComponent>()!!
        if (transform.position != position) transform.position = position
        if (transform.quaternion != rotation) transform.quaternion = rotation
        if (transform.scaleVector.x != scale || transform.scaleVector.y != scale || transform.scaleVector.z != scale) {
            transform.scaleVector = Vector3(scale)
        }
        pose = ShellPose(position, rotation, scale)
    }

    private class Thumbnail(val image: ShellFrozenImage, val entity: Entity, val draw: AutoCloseable, val geometry: ModelGeometry)
    private val thumbnails = LinkedHashMap<WindowId, Thumbnail>()
    internal fun syncThumbnails(plan: ShellDesktopPlan?) {
        val task = taskId?.let { id -> plan?.topology?.tasks?.firstOrNull { it.id == id } }
        val wanted = LinkedHashSet<WindowId>()
        task?.members?.forEachIndexed { index, member ->
            val image = scene.frozenFrames.thumbnail(member.id)?.takeUnless { scene.frozenFrames.blocked(member.id) } ?: return@forEachIndexed
            wanted += member.id
            val slot = ShellFocusRack.member(task.members.size, index, image.width.toFloat(), image.height.toFloat())
            val geometry = ModelGeometry(image.width, image.height, 1, slot.widthM, slot.heightM)
            val old = thumbnails[member.id]
            val leaf = if (old?.image === image && old.geometry == geometry) old else {
                old?.let { it.draw.close(); it.entity.destroy(); scene.frozenFrames.retire(it.image) }
                val entity = Entity(); anchor.addChild(entity)
                entity.components.set(com.pico.spatial.core.ecs.VideoComponent(scene.resources.surfaceMesh, image.material))
                val unit=ModelGeometry(image.width,image.height,1,1f,1f)
                val draw = scene.drawLayers.register(entity, id, { unit }) { 2 }
                Thumbnail(image.retain(), entity, draw, geometry).also { thumbnails[member.id] = it }
            }
            leaf.entity.components.get<TransformComponent>()!!.apply {
                position = slot.position; scaleVector = Vector3(slot.widthM, slot.heightM, 1f)
            }
        }
        val iterator = thumbnails.iterator()
        while (iterator.hasNext()) {
            val (id, leaf) = iterator.next()
            if (id !in wanted) { leaf.draw.close(); leaf.entity.destroy(); scene.frozenFrames.retire(leaf.image); iterator.remove() }
        }
    }

    internal fun close() {
        if (closed) return
        closed = true
        thumbnails.values.forEach { it.draw.close(); it.entity.destroy(); scene.frozenFrames.retire(it.image) }
        thumbnails.clear()
        bindLease.close()
        scene.hostRasters.remove(key)?.close()
        occlusion.dispose()
        anchor.destroy()
    }
}

@Composable
internal fun ShellDesktopCardContent(scene: ImmersiveScene, card: ShellDesktopCard) {
    // The AttachmentPanel stays mounted for the whole arrange session, so no native window is
    // created inside a pinch. Only its content is composed while the card is active; an inactive
    // card contributes neither a raster nor a preview behind a resting window.
    if (!card.active) return
    val raster = rememberModelHostRaster(scene, card.key, null)
    val density=androidx.compose.ui.platform.LocalDensity.current
    ModelRasterScope(raster) {
        ModelPresentationFrame()
        Box(Modifier.size(with(density){card.size.width.toDp()},with(density){card.size.height.toDp()})) {
            when (card.kind) {
                ShellDesktopCardKind.SNAP_GRID -> ShellSnapGridContent(card, raster)
                ShellDesktopCardKind.GHOST -> ShellDesktopGhostContent(scene, card, raster)
                ShellDesktopCardKind.RACK -> RackCardBody(scene, card, raster)
            }
        }
    }
}



/** Real input face; immutable GPU children own the image area, not a live Compose thumbnail. */
@Composable
private fun RackCardBody(scene: ImmersiveScene, card: ShellDesktopCard, raster: ModelHostRaster) {
    val plan = scene.shell.currentPlan
    val task = plan?.topology?.tasks?.firstOrNull { it.id == card.taskId } ?: return
    val colors = workspaceComponentColors()
    Column(Modifier.fillMaxSize().modelOcclusionLayer(card.occlusion, raster) { 1f }
        .workspacePanelBackground(RoundedCornerShape(12.dp)).padding(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DesktopButton(R.string.desktop_rack_previous, { scene.desktopPresentation.pageRack(-1) }, Modifier.weight(1f))
            DesktopButton(R.string.desktop_rack_next, { scene.desktopPresentation.pageRack(1) }, Modifier.weight(1f))
        }
        val ready = task.members.any { scene.frozenFrames.thumbnail(it.id) != null }
        WorkspaceButton(onClick = { task.members.firstOrNull()?.let { scene.shell.request(ShellDesktopCommand.Select(it.id)) } },
            modifier=Modifier.weight(1f).fillMaxWidth(), colors=shellDockQuietButtonColors(),
            contentPadding=PaddingValues(0.dp)) {
            if (!ready) Text(stringResource(R.string.desktop_preview_not_ready),
                style = PicoTheme.typography.bodySmall)
        }
        val fallback = stringResource(R.string.model_application_window)
        val title = task.members.joinToString(" · ") {
            shellWindowTitle(scene, it.id, fallback)
        }
        WorkspaceButton(onClick = { task.members.firstOrNull()?.let { scene.shell.request(ShellDesktopCommand.Select(it.id)) } },
            modifier = Modifier.fillMaxWidth(), colors = shellDockQuietButtonColors(), size = ButtonDefaults.Small,
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(title, Modifier.weight(1f), style = PicoTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.desktop_rack_members, task.members.size), style = PicoTheme.typography.bodySmall)
        }
    }
}
