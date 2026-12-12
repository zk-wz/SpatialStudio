package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stage-local material leases. Meshes (including live skins), components and draw groups stay in place. */
internal class WidgetApertureMaterials : AutoCloseable {
    private var templates: Result<AssetBundle>? = null
    private var loading: Job? = null

    /** Read templates off the presentation thread, only when a built-in prop or widget and an opening coexist. */
    fun prepare(scope: CoroutineScope): Boolean {
        templates?.let { it.getOrThrow(); return true }
        if (loading == null) loading = scope.launch {
            var acquired: AssetBundle? = null
            try {
                withContext(Dispatchers.IO) { acquired = AssetBundle.load("asset://materials/WidgetAperture.bundle") }
                templates = Result.success(checkNotNull(acquired))
                acquired = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { templates = Result.failure(failure) }
            finally { acquired?.close() }
        }
        return false
    }
    private val white = lazy(LazyThreadSafetyMode.NONE) {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        try {
            pixel.eraseColor(Color.WHITE)
            TextureResource.create(pixel).also { it.toGlobal() }
        } finally { pixel.recycle() }
    }
    private class Paint(val donor: Material, val graph: ShaderGraphMaterial, val keeper: Entity?) {
        var users = 0
    }
    private class Slot(val model: ModelComponent, val index: Int, val paint: Paint)
    private val paints = mutableMapOf<Material, Paint>()
    private val leases = mutableSetOf<Lease>()
    private val printed = mutableSetOf<PhysicallyBasedMaterial>()
    private var count = 0
    private var map: TextureResource? = null
    private var coverage: TextureResource? = null
    private var first: WidgetApertureProjection? = null

    /** Runtime ink is owned by the asset, not by this mask. Re-inking also changes the donor restored on detach. */
    fun setBaseMap(donor: PhysicallyBasedMaterial, ink: MaterialTextureParameter) {
        donor.setBaseColorTextureParameter(ink)
        printed.add(donor)
        paints[donor]?.graph?.setParameter("baseMap", ink)
    }
    fun forgetBaseMap(donor: PhysicallyBasedMaterial) { printed.remove(donor) }

    fun setBaseMap(donor: UnlitMaterial, texture: TextureResource) {
        donor.setBaseColorTexture(texture)
        paints[donor]?.graph?.setParameter("baseMap", texture)
    }

    /** All material instances sample the same two resources. Only a change of resource/projection crosses the SDK. */
    fun update(count: Int, planes: TextureResource?, coverage: TextureResource?, first: WidgetApertureProjection?) {
        val nextMap = planes
        val mapChanged = map !== nextMap
        val coverageChanged = this.coverage !== coverage
        val firstChanged = this.first != first
        val countChanged = this.count != count
        if (!mapChanged && !coverageChanged && !firstChanged && !countChanged) return
        for (paint in paints.values) {
            val graph = paint.graph
            if (mapChanged) graph.setParameter("apertureMap", nextMap ?: white.value)
            if (coverageChanged) graph.setParameter("apertureCoverage", coverage ?: white.value)
            if (firstChanged && first != null) graph.setFirst(first)
            if (countChanged) graph.setParameter("apertureCount", count)
        }
        this.count = count; map = nextMap; this.coverage = coverage; this.first = first
    }

    private fun ShaderGraphMaterial.setFirst(projection: WidgetApertureProjection) {
        setParameter("plane0", projection.plane)
        setParameter("u0", projection.u)
        setParameter("v0", projection.v)
    }
    private fun ShaderGraphMaterial.bindMask() {
        setParameter("apertureMap", map ?: white.value)
        setParameter("apertureCoverage", coverage ?: white.value)
        first?.let { setFirst(it) }
        setParameter("apertureCount", count)
    }

    fun bind(root: Entity, excluded: Entity? = null): AutoCloseable {
        val lease = Lease(excluded)
        leases.add(lease)
        try {
            lease.attach(root)
            return lease
        } catch (failure: Throwable) { lease.close(); throw failure }
    }

    private inner class Lease(private val excluded: Entity?) : AutoCloseable {
        private val slots = ArrayList<Slot>()
        fun attach(entity: Entity) {
            if (entity != excluded) entity.components.get<ModelComponent>()?.let { model ->
                val materials = model.materials
                for (i in 0 until materials.size) {
                    val donor = materials[i]
                    val paint = paints[donor] ?: createPaint(donor, model)?.also { paints[donor] = it } ?: continue
                    paint.users++
                    slots.add(Slot(model, i, paint))
                    if (paint.keeper != null) materials[i] = paint.graph
                }
            }
            entity.getChildren().forEach(::attach)
        }
        override fun close() {
            if (!leases.remove(this)) return
            for (slot in slots.asReversed()) {
                val p = slot.paint
                if (p.keeper != null) slot.model.materials[slot.index] = p.donor
                if (--p.users == 0) {
                    paints.remove(p.donor)
                    if (p.keeper != null) {
                        p.graph.close(); p.keeper.destroy()
                    } else {
                        // Authored note and prop glass stay in place; unbind their atlas on the last lease.
                        p.graph.setParameter("apertureCount", 0)
                        p.graph.setParameter("apertureMap", white.value)
                        p.graph.setParameter("apertureCoverage", white.value)
                    }
                }
            }
            slots.clear()
        }
    }

    private fun createPaint(donor: Material, model: ModelComponent): Paint? {
        if (donor is ShaderGraphMaterial) {
            donor.bindMask()
            return Paint(donor, donor, null)
        }
        val template = when (donor) {
            is PhysicallyBasedMaterial -> "Pbr"
            is UnlitMaterial -> "Unlit"
            else -> return null
        }
        val graph = ShaderGraphMaterial.loadFromAssetBundle(templates!!.getOrThrow(), "Scenes/WidgetAperture/Root/$template")
        var keeper: Entity? = null
        try {
            graph.toGlobal()
            when (donor) {
                is PhysicallyBasedMaterial -> graph.apply {
                    setBlendingMode(donor.getBlendingMode().apertureMode()); setCullingMode(donor.getCullingMode())
                    setDepthTest(donor.getDepthTest()); setDepthWrite(donor.getDepthWrite())
                    setPolygonFillMode(donor.getPolygonFillMode())
                    val textured = donor in printed || donor.getName().substringAfterLast('/') in TEXTURED_PBR
                    base(donor.getBaseColor(), donor.getOpacity(), if (textured) donor.getBaseColorTextureParameter() else null)
                    setParameter("metallic", donor.getMetallic()); setParameter("roughness", donor.getRoughness())
                    setParameter("occlusion", donor.getAmbientOcclusion()); setParameter("emissive", donor.getEmissiveColor().rgba())
                }
                is UnlitMaterial -> graph.apply {
                    // The procedural unlit surfaces are the clock digit spill and both audio filament layers, all textured.
                    setBlendingMode(donor.getBlendingMode().apertureMode()); setCullingMode(donor.getCullingMode())
                    setDepthTest(donor.getDepthTest()); setDepthWrite(donor.getDepthWrite())
                    setPolygonFillMode(donor.getPolygonFillMode())
                    base(donor.getBaseColor(), donor.getOpacity(), donor.getBaseColorTextureParameter())
                }
            }
            graph.bindMask()
            // The last real slot may drop an imported donor's native reference. A detached, never rendered owner
            // retains it without toggling global ownership of stock shared with another face or asset manager.
            keeper = Entity()
            keeper.components.set(ModelComponent(model.mesh, donor))
            return Paint(donor, graph, keeper)
        } catch (failure: Throwable) { keeper?.destroy(); graph.close(); throw failure }
    }

    // MASKED keeps opaque stock opaque but runs the aperture discard during the depth pass as well.
    private fun BlendingMode.apertureMode() = if (this == BlendingMode.OPAQUE) BlendingMode.MASKED else this

    private fun ShaderGraphMaterial.base(color: Color4, opacity: Float, ink: MaterialTextureParameter?) {
        setParameter("baseColor", color.rgba()); setParameter("opacity", opacity)
        if (ink == null) setParameter("baseMap", white.value) else setParameter("baseMap", ink)
        setParameter("hasBaseMap", if (ink != null) 1 else 0)
    }
    private fun Color4.rgba() = Vector4(red, green, blue, alpha)

    override fun close() {
        leases.toList().forEach { it.close() }
        map = null; coverage = null; first = null; printed.clear()
        if (white.isInitialized()) white.value.close()
        loading?.cancel()
        templates?.getOrNull()?.close()
    }

    companion object {
        // 6.2.8 has no optional texture getter. Only query slots with a baseColor texture record in the
        // bundled material instance. In particular none of the prop ClockMetals or WritingBoard_Finish_001 has one.
        private val TEXTURED_PBR = setOf("B_Outer", "B_Inner", "F_Outer", "F_Inner", "Material_006", "Rear_Register",
            "Underlay_Next", "paper_2_001", "HousingEnamel", "CrystalEdge_Cube_008", "Crystal_Cube_008",
            "CrystalEdge_Cube_011", "Crystal_Cube_011", "Notepaper", "FrostedCover", "TearOff_ActivePaper",
            "PedestalTable_FrostedAcrylic", "Tablecloth_Finish", "WritingBoard_Finish", "BoardClip_FrostedAcrylic")
    }
}
