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
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.floor

/** One snapped target span on the shared row lattice; [topM] is row-local. */
internal data class ShellGridHighlight(
    val widthCells: Int,
    val heightCells: Int,
    val topM: Float,
    val windowId: WindowId? = null,
)

/**
 * One real curved snap surface. The lattice is tessellated into small tangent quads on the same
 * [ShellCurvedViewport] used by the windows, so every window lies on the shared surface instead of
 * on a single tangent-plane approximation. It owns no AttachmentPanel or input; only two scene
 * visuals registered first in the shared draw stack.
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
    private var lastPlan: ShellDesktopPlan? = null
    private var lastHighlight: ShellGridHighlight? = null
    private var lastTargetPlan: ShellDesktopPlan? = null
    private var closed = false
    var visible = false
        private set

    init {
        root.components.set(TransformComponent())
        baseVisual.enabled = false
        highlightVisual.enabled = false
    }

    fun update(plan: ShellDesktopPlan?, enabled: Boolean, highlight: ShellGridHighlight?,
        targetPlan: ShellDesktopPlan?) {
        if (closed) return
        visible = enabled
        if (plan == null) {
            baseVisual.enabled = false
            highlightVisual.enabled = false
            lastPlan = null
            return
        }
        if (lastPlan !== plan) {
            lastPlan = plan
            applyReference(plan.reference)
            setBase(buildMesh(plan, null, null, highlightOnly = false))
        }
        if (lastHighlight != highlight || lastTargetPlan !== targetPlan) {
            lastHighlight = highlight
            lastTargetPlan = targetPlan
            setHighlight(highlight?.let { buildMesh(plan, targetPlan ?: plan, it, highlightOnly = true) })
        }
        baseVisual.enabled = enabled && baseMesh != null
        highlightVisual.enabled = enabled && highlightMesh != null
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

    /**
     * Build the dots on the actual surface. Base and highlight share one anchor/phase; a highlight
     * mesh is only built for the target cell range and keeps the same dot radius.
     */
    private fun buildMesh(plan: ShellDesktopPlan, target: ShellDesktopPlan?, highlight: ShellGridHighlight?,
        highlightOnly: Boolean): MeshResource? {
        val rowId = plan.topology.activeRow ?: return null
        val rowIndex = plan.topology.topology.rowPositions[rowId] ?: return null
        val row = plan.topology.rows.getOrNull(rowIndex) ?: return null
        val geometry = plan.tiledGeometry?.rows?.get(rowId) ?: return null
        val fold = plan.tiledGeometry?.folds?.get(rowId)
            ?: ShellFoldLayout.layout(plan.topology.rows.size, rowIndex,
                plan.preferences.distanceM.toDouble()).getOrNull(rowIndex)
            ?: return null
        if (!fold.comfortable) return null
        val columns = row.columns.mapNotNull { column ->
            val first = column.members.firstOrNull { plan.windows[it.id]?.interactive == true } ?: return@mapNotNull null
            val position = geometry.positions[first.id] ?: return@mapNotNull null
            geometry.rects[position] to geometry.arcs[position]
        }
        if (columns.isEmpty()) return null
        val viewport = ShellCurvedViewport(plan.preferences)
        var u0 = columns.minOf { it.second - it.first.width / 2 }
        var u1 = columns.maxOf { it.second + it.first.width / 2 }
        var y0 = -fold.height / 2
        var y1 = -y0
        if (highlightOnly) {
            val id = highlight?.windowId ?: return null
            val targetRow = target?.topology?.activeRow?.let { target.topology.topology.rowPositions[it] }
                ?.let { target.topology.rows.getOrNull(it) } ?: return null
            val targetGeometry = target?.tiledGeometry?.rows?.get(targetRow.id) ?: return null
            val position = targetGeometry.positions[id] ?: return null
            val arc = targetGeometry.arcs[position]
            val cell = ShellDesktopDefaults.CELL_M
            u0 = arc - highlight.widthCells * cell / 2
            u1 = arc + highlight.widthCells * cell / 2
            y1 = highlight.topM.toDouble()
            y0 = y1 - highlight.heightCells * cell
        }
        val cell = ShellDesktopDefaults.CELL_M
        val positions = ArrayList<Vector3>()
        val indices = ArrayList<Int>()
        val radius = SNAP_DOT_RADIUS_M
        var u = floor(u0 / cell) * cell + cell / 2
        while (u <= u1) {
            var y = floor(y0 / cell) * cell + cell / 2
            while (y <= y1) {
                val local = viewport.foldPoint(u, y, row.focusU, fold)
                val tx = local.rotation.rotateVector(Vector3(radius, 0f, 0f))
                val ty = local.rotation.rotateVector(Vector3(0f, radius, 0f))
                val center = local.position
                val first = positions.size
                positions += center - tx - ty
                positions += center + tx - ty
                positions += center + tx + ty
                positions += center - tx + ty
                indices += first; indices += first + 1; indices += first + 2
                indices += first; indices += first + 2; indices += first + 3
                y += cell
            }
            u += cell
        }
        if (positions.isEmpty()) return null
        return MeshResource.createWithMeshModel(
            MeshModel(positions, indices), name = if (highlightOnly) "snap-highlight" else "snap-surface",
        ).also { it.toGlobal() }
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
        const val SNAP_DOT_RADIUS_M = .0045f
        val GRID_BASE_COLOR = Color4(.48f, .50f, .53f, .34f)
        val GRID_HIGHLIGHT_COLOR = Color4(.92f, .94f, .98f, .92f)
    }
}
