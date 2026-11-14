package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.max
import kotlin.math.min

/** One snapped target span on the shared row lattice; [topM] is the row-local body top edge. */
internal data class ShellGridHighlight(
    val widthCells: Int,
    val heightCells: Int,
    val topM: Float,
    val windowId: WindowId? = null,
)

/**
 * The resize lattice of one gesture: a flat 8 cm grid whose origin is the fixed corner of the
 * window being resized. It is frozen when the gesture starts, so the moving edge lands on whole
 * steps while the opposite corner never drifts.
 */
internal data class ShellResizeGrid(
    val pose: ShellPose,
    val x0: Double,
    val x1: Double,
    val y0: Double,
    val y1: Double,
)

/**
 * One real curved snap surface. The lattice is drawn as continuous horizontal and vertical lines on
 * the same [ShellCurvedViewport] used by the windows, so every line lies on the shared surface
 * instead of on a single tangent-plane approximation. It owns no AttachmentPanel or input; only two
 * scene visuals registered first in the shared draw stack.
 */
internal class ShellSnapSurface(private val scene: ImmersiveScene) : AutoCloseable {
    val stackId = scene.nextRegionId()
    private val root = Entity().also { scene.owner.addChild(it) }
    private val baseVisual = Entity().also { root.addChild(it) }
    private val highlightVisual = Entity().also { root.addChild(it) }
    private val baseMaterial = material(GRID_BASE_COLOR, .34f)
    private val highlightMaterial = material(GRID_HIGHLIGHT_COLOR, .92f)
    private val baseLease = scene.drawLayers.register(baseVisual, stackId, { null }) { 0L }
    private val highlightLease = scene.drawLayers.register(highlightVisual, stackId, { null }) { 1L }
    private var baseMesh: MeshResource? = null
    private var highlightMesh: MeshResource? = null
    private var lastRoot: ShellPose? = null
    private var lastBaseKey: SurfaceKey? = null
    private var lastHighlightKey: SurfaceKey? = null
    private var closed = false
    var visible = false
        private set

    /** Everything a lattice mesh depends on; a stable key never rebuilds it. */
    private sealed interface SurfaceKey {
        data class Row(
            val distanceM: Float, val horizontal: Float, val vertical: Float,
            val rowId: ShellWorkspaceId, val fold: ShellRowFold, val focusU: Double,
            val u0: Double, val u1: Double, val y0: Double, val y1: Double,
            val step: Double, val width: Float,
        ) : SurfaceKey

        data class Resize(
            val pose: ShellPose, val x0: Double, val x1: Double, val y0: Double, val y1: Double,
            val step: Double, val width: Float,
        ) : SurfaceKey
    }

    init {
        root.components.set(TransformComponent())
        baseVisual.enabled = false
        highlightVisual.enabled = false
    }

    /**
     * [resizeGrid] replaces the row lattice for the duration of one size gesture: the same mesh
     * pipeline then draws a flat grid anchored at the fixed corner instead of the curved row.
     */
    fun update(plan: ShellDesktopPlan?, enabled: Boolean, highlight: ShellGridHighlight?,
        targetPlan: ShellDesktopPlan?, resizeGrid: ShellResizeGrid? = null) {
        if (closed) return
        visible = enabled
        if (plan == null) {
            baseVisual.enabled = false
            highlightVisual.enabled = false
            lastRoot = null
            lastBaseKey = null
            lastHighlightKey = null
            return
        }
        val nextBase = if (resizeGrid != null) resizeKey(resizeGrid) else baseKey(plan)
        if (nextBase != lastBaseKey) {
            lastBaseKey = nextBase
            setBase(nextBase?.let { key ->
                mesh(key)?.let { resource("snap-surface", it) } ?: run { logBudget(); null }
            })
        }
        val nextHighlight = if (resizeGrid != null) null
            else highlight?.let { highlightKey(targetPlan ?: plan, it) }
        if (nextHighlight != lastHighlightKey) {
            lastHighlightKey = nextHighlight
            setHighlight(nextHighlight?.let { key ->
                mesh(key)?.let { resource("snap-highlight", it) } ?: run { logBudget(); null }
            })
        }
        val rootPose = resizeGrid?.pose ?: plan.reference
        if (rootPose != lastRoot) {
            lastRoot = rootPose
            applyReference(rootPose)
        }
        baseVisual.enabled = enabled && baseMesh != null
        highlightVisual.enabled = enabled && highlightMesh != null
    }

    private fun mesh(key: SurfaceKey): ShellSnapMesh? = when (key) {
        is SurfaceKey.Row -> ShellSnapGrid.lines(viewport(key.distanceM, key.horizontal, key.vertical),
            key.fold, key.focusU, key.u0, key.u1, key.y0, key.y1, key.step, key.width.toDouble())
        is SurfaceKey.Resize -> ShellSnapGrid.lines(FLAT, FLAT_FOLD, 0.0,
            key.x0, key.x1, key.y0, key.y1, key.step, key.width.toDouble())
    }

    private fun resizeKey(grid: ShellResizeGrid): SurfaceKey.Resize? {
        if (!(grid.x0 < grid.x1) || !(grid.y0 < grid.y1)) return null
        return SurfaceKey.Resize(grid.pose, grid.x0, grid.x1, grid.y0, grid.y1,
            ShellDesktopDefaults.SNAP_STEP_M, SNAP_LINE_WIDTH_M)
    }

    /** Visible column envelope plus one snap step, so an opaque body cannot hide the whole lattice. */
    private fun baseKey(plan: ShellDesktopPlan): SurfaceKey.Row? {
        val rowId = plan.topology.activeRow ?: return null
        val rowIndex = plan.topology.topology.rowPositions[rowId] ?: return null
        val row = plan.topology.rows.getOrNull(rowIndex) ?: return null
        val geometry = plan.tiledGeometry?.rows?.get(rowId) ?: return null
        val fold = plan.tiledGeometry?.folds?.get(rowId)
            ?: ShellFoldLayout.layout(plan.topology.rows.size, rowIndex,
                plan.preferences.distanceM.toDouble()).getOrNull(rowIndex)
            ?: return null
        if (!fold.comfortable) return null
        var u0 = Double.POSITIVE_INFINITY
        var u1 = Double.NEGATIVE_INFINITY
        for (column in row.columns) {
            val first = column.members.firstOrNull { plan.windows[it.id]?.interactive == true } ?: continue
            val position = geometry.positions[first.id] ?: continue
            val rect = geometry.rects[position]
            val arc = geometry.arcs[position]
            u0 = min(u0, arc - rect.width / 2)
            u1 = max(u1, arc + rect.width / 2)
        }
        if (!(u0 < u1)) return null
        val margin = ShellDesktopDefaults.SNAP_STEP_M
        return SurfaceKey.Row(plan.preferences.distanceM, plan.preferences.horizontalCurvature,
            plan.preferences.verticalCurvature, rowId, fold, row.focusU,
            u0 - margin, u1 + margin, -fold.height / 2, fold.height / 2,
            ShellDesktopDefaults.SNAP_STEP_M, SNAP_LINE_WIDTH_M)
    }

    private fun highlightKey(target: ShellDesktopPlan, highlight: ShellGridHighlight): SurfaceKey.Row? {
        val id = highlight.windowId ?: return null
        if (highlight.widthCells <= 0 || highlight.heightCells <= 0) return null
        val rowId = target.topology.activeRow ?: return null
        val rowIndex = target.topology.topology.rowPositions[rowId] ?: return null
        val row = target.topology.rows.getOrNull(rowIndex) ?: return null
        val geometry = target.tiledGeometry?.rows?.get(rowId) ?: return null
        val arc = geometry.positions[id]?.let { geometry.arcs.getOrNull(it) } ?: return null
        val fold = target.tiledGeometry?.folds?.get(rowId)
            ?: ShellFoldLayout.layout(target.topology.rows.size, rowIndex,
                target.preferences.distanceM.toDouble()).getOrNull(rowIndex)
            ?: return null
        if (!fold.comfortable) return null
        val cell = ShellDesktopDefaults.CELL_M
        val half = highlight.widthCells * cell / 2
        val top = highlight.topM.toDouble()
        return SurfaceKey.Row(target.preferences.distanceM, target.preferences.horizontalCurvature,
            target.preferences.verticalCurvature, rowId, fold, row.focusU,
            arc - half, arc + half, top - highlight.heightCells * cell, top,
            ShellDesktopDefaults.SNAP_STEP_M, SNAP_LINE_WIDTH_M)
    }

    private fun viewport(distanceM: Float, horizontal: Float, vertical: Float) =
        ShellCurvedViewport(DesktopPreferences(
            distanceM = distanceM, horizontalCurvature = horizontal, verticalCurvature = vertical))

    private fun resource(name: String, mesh: ShellSnapMesh): MeshResource =
        MeshResource.createWithMeshModel(MeshModel(mesh.positions, mesh.indices), name = name)
            .also { it.toGlobal() }

    /** A bounded, once-per-build diagnostic; the lattice is simply absent rather than half drawn. */
    private fun logBudget() {
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "desktop_grid",
            fields = mapOf("stage" to "budget", "limit" to ShellSnapGrid.MAX_QUADS.toString()))
    }

    private fun applyReference(reference: ShellPose) {
        val transform = root.components.get<TransformComponent>() ?: return
        transform.position = reference.position
        transform.quaternion = reference.rotation
        transform.scaleVector = Vector3(reference.scale)
    }

    private fun setBase(mesh: MeshResource?) {
        val old = baseMesh
        baseMesh = mesh
        if (mesh == null) {
            baseVisual.enabled = false
            old?.close()
            return
        }
        baseVisual.components.set(ModelComponent(mesh, baseMaterial))
        scene.drawLayers.refresh(baseVisual)
        old?.close()
    }

    private fun setHighlight(mesh: MeshResource?) {
        val old = highlightMesh
        highlightMesh = mesh
        if (mesh == null) {
            highlightVisual.enabled = false
            old?.close()
            return
        }
        highlightVisual.components.set(ModelComponent(mesh, highlightMaterial))
        scene.drawLayers.refresh(highlightVisual)
        old?.close()
    }

    private fun material(color: Color4, opacity: Float): UnlitMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(color)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setDepthTest(false)
        setOpacity(opacity)
        toGlobal()
    }

    override fun close() {
        if (closed) return
        closed = true
        baseVisual.enabled = false
        highlightVisual.enabled = false
        baseLease.close()
        highlightLease.close()
        baseMesh?.close(); baseMesh = null
        highlightMesh?.close(); highlightMesh = null
        baseMaterial.close()
        highlightMaterial.close()
        baseVisual.destroy()
        highlightVisual.destroy()
        root.destroy()
    }

    private companion object {
        const val SNAP_LINE_WIDTH_M = .0015f
        val GRID_BASE_COLOR = Color4(.48f, .50f, .53f, .34f)
        val GRID_HIGHLIGHT_COLOR = Color4(.92f, .94f, .98f, .92f)
        /** Flat limit of the shared viewport: `foldPoint` then returns exactly `(u, y, 0)`. */
        val FLAT = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f))
        val FLAT_FOLD = ShellRowFold(lowerY = -.5, lowerZ = 0.0, pitch = 0.0, height = 1.0)
    }
}
