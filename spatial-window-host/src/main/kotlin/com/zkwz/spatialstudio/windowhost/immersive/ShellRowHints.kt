package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

internal data class ShellRowHint(val workspace: ShellWorkspaceId, val relativeRow: Int,
    val pose: ShellPose, val direction: Float)

/** A parked window still belongs to its row even when its content is unloaded. */
internal fun shellRowHints(plan: ShellDesktopPlan?): List<ShellRowHint> {
    if (plan == null || plan.topology.mode != ShellDesktopMode.TILED) return emptyList()
    val state = plan.topology
    val active = state.activeRow?.let(state.topology.rowPositions::get) ?: return emptyList()
    val tracks = plan.tiledGeometry?.tracks ?: return emptyList()
    val viewport = ShellCurvedViewport(plan.preferences)
    return listOf(2, -1).mapNotNull { relative ->
        val row = state.rows.getOrNull(active - relative) ?: return@mapNotNull null
        if (row.columns.isEmpty()) return@mapNotNull null
        val track = tracks[row.id]?.takeIf { it.comfortable } ?: return@mapNotNull null
        val direction = if (relative > 0) 1f else -1f
        val localY = -direction * track.height / 2
        ShellRowHint(row.id, relative, plan.reference.compose(viewport.trackPoint(0.0, localY, 0.0, track)), direction)
    }
}

/** Two tiny, input-free GPU strips. No Surface, attachment, business window or guest content. */
internal class ShellRowHintPresentation(private val scene: ImmersiveScene) : AutoCloseable {
    companion object {
        const val HEIGHT_M = .025f
        private const val BANDS = 8
        private val WIDTH_M = (ShellDesktopDefaults.DEFAULT_COLUMN_CELLS * ShellDesktopDefaults.CELL_M).toFloat()
    }

    private val mesh = MeshResource.createWithMeshModel(MeshModel(listOf(
        Vector3(-.5f, -.5f, 0f), Vector3(.5f, -.5f, 0f),
        Vector3(.5f, .5f, 0f), Vector3(-.5f, .5f, 0f)), listOf(0, 1, 2, 0, 2, 3)),
        name = "workspace-boundary-hint").also { it.toGlobal() }
    // Reuse the shared glass grid colour. Alpha falls towards zero outwards in eight tiny bands.
    private val materials = List(BANDS) { band ->
        val remaining = 1f - (band + .5f) / BANDS
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            val color = ShellPreviewAppearance.grid
            setBaseColor(Color4(color.red, color.green, color.blue, 1f))
            setApplyToneMapping(false)
            setOpacity(ShellPreviewAppearance.gridAlpha * remaining * remaining); setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false); setDepthTest(false); toGlobal()
        }
    }

    private inner class Strip {
        val id = scene.nextRegionId()
        val target = ShellTargetId.Region(id)
        val root = Entity().also { scene.owner.addChild(it); it.components.set(TransformComponent()); it.enabled = false }
        val visuals = List(BANDS) { band ->
            Entity().also { leaf ->
                root.addChild(leaf)
                leaf.components.set(TransformComponent())
                leaf.components.set(ModelComponent(mesh, materials[band]))
                leaf.components.get<TransformComponent>()!!.scaleVector = Vector3(
                    WIDTH_M * (1f - .15f * band / BANDS), HEIGHT_M / BANDS, 1f)
            }
        }
        val draws = visuals.map { scene.drawLayers.register(it, id, { null }) { 0L } }
        val binding = scene.scheduler.bind(target, ShellPose(Vector3.ZERO)) { position, rotation, scale, _ ->
            root.components.get<TransformComponent>()!!.apply {
                this.position = position; quaternion = rotation; scaleVector = Vector3(scale)
            }
        }
        var hint: ShellRowHint? = null

        fun update(value: ShellRowHint?) {
            root.enabled = value != null
            if (value == null) { hint = null; return }
            if (hint?.direction != value.direction) visuals.forEachIndexed { band, leaf ->
                leaf.components.get<TransformComponent>()!!.position = Vector3(
                    0f, value.direction * (band + .5f) * HEIGHT_M / BANDS, 0f)
            }
            if (hint?.pose != value.pose) scene.scheduler.submit(ShellTransitionBatch(
                listOf(ShellTransitionTarget(target, value.pose)),
                reducedMotion = hint == null || planReducedMotion))
            hint = value
        }

        fun close() {
            root.enabled = false
            binding.close(); draws.forEach { it.close() }
            visuals.forEach { it.destroy() }; root.destroy()
        }
    }

    private val strips = List(2) { Strip() }
    private var planReducedMotion = false
    private var closed = false
    val visibleIds get() = strips.filter { it.hint != null }.mapTo(hashSetOf()) { it.id }

    fun update(plan: ShellDesktopPlan?) {
        if (closed) return
        planReducedMotion = plan?.preferences?.reducedMotion ?: false
        val hints = shellRowHints(plan)
        // Keep each side's identity when the other boundary enters or leaves the topology.
        listOf(2, -1).forEachIndexed { index, relative ->
            strips[index].update(hints.firstOrNull { it.relativeRow == relative })
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        strips.forEach { it.close() }; materials.forEach { it.close() }; mesh.close()
    }
}
