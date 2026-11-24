package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Procedural edge texture, shared by apertures and drawing sessions in one Stage. */
internal class PassthroughRiftTextures : AutoCloseable {
    private val edgeTexture = lazy { texture(512, 64, ::edgePixel) }
    val edge get() = edgeTexture.value

    override fun close() {
        if (edgeTexture.isInitialized()) edge.close()
    }

    private fun edgePixel(x: Int, y: Int, width: Int, height: Int): Int {
        val column = x % (width - 1)
        val phase = 2f * PI.toFloat() * column / (width - 1)
        val distance = abs(2f * y / (height - 1) - 1f)
        val crest = .18f + .08f * sin(7f * phase) + .04f * cos(17f * phase)
        val fine = sin(23f * phase + 24f * distance) * sin(11f * phase - 29f * distance)
        val light = falloff((distance - crest) / .14f) * (.84f + .16f * fine)
        val envelope = (1f - distance) * (1f - distance)
        val halo = envelope * (.36f + .14f * sin(5f * phase + 10f * distance))
        val rim = .66f * falloff(distance / .20f)
        val grain = ((column * 1619 + y * 31337) xor (column * y * 6971)) and 63
        val fleck = if (grain == 12 && distance in .27f..0.68f) .65f * envelope else 0f
        val brightness = maxOf(light, fleck)
        return rgba(maxOf(rim, light * .98f, halo + fleck), 8f + brightness * 168f,
            59f + 31f * envelope + brightness * 162f, 138f + brightness * 82f)
    }

    private fun texture(width: Int, height: Int, pixel: (Int, Int, Int, Int) -> Int): TextureResource {
        val pixels = IntArray(width * height) { pixel(it % width, it / width, width, height) }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return TextureResource.create(bitmap).also { it.toGlobal() }
    }

    private fun rgba(alpha: Float, red: Float, green: Float, blue: Float): Int =
        Color.argb((alpha * 255).toInt().coerceIn(0, 255), red.toInt(), green.toInt(), blue.toInt())

    private fun falloff(value: Float) = exp(-value * value)
}

internal fun passthroughGlowMaterial(texture: TextureResource) = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
    setBaseColor(Color4(1f, 1f, 1f, 1f))
    setBaseColorTexture(texture)
    setApplyToneMapping(false)
    setCullingMode(MaterialCullingMode.NONE)
    setDepthTest(false)
    setDepthWrite(false)
    toGlobal()
}

/** One input-free dynamic mesh on the ordinary Stage draw stack. */
internal class PassthroughRiftSurface(private val scene: ImmersiveScene, family: Any,
    private val name: String, order: Long) : AutoCloseable {
    private val material = passthroughGlowMaterial(scene.resources.passthroughRiftTextures.edge)
    val entity = Entity().also { it.enabled = false; scene.owner.addChild(it) }
    private val layer = scene.drawLayers.register(entity, family) { order }
    private var mesh: MeshResource? = null
    private var alpha = 1f

    fun replace(model: MeshModel) {
        val previous = mesh
        val component = entity.components.get<ModelComponent>()
        if (previous != null && previous.replaceWithMeshModel(model)) {
            checkNotNull(component).mesh = previous
        } else {
            val next = MeshResource.createWithMeshModel(model, name = name).also { it.toGlobal() }
            try {
                if (component == null) entity.components.set(ModelComponent(next, material)) else component.mesh = next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
            mesh = next
            previous?.close()
        }
        scene.drawLayers.refresh(entity)
    }

    fun opacity(value: Float) {
        if (alpha == value) return
        alpha = value
        material.setOpacity(value)
    }

    override fun close() {
        layer.close()
        entity.destroy()
        mesh?.close()
        material.close()
    }
}

internal class PassthroughRiftBorder(scene: ImmersiveScene, family: PassthroughDebugAperture) : AutoCloseable {
    private val surface = PassthroughRiftSurface(scene, family, "passthrough-rift-border", -1L)
    private val transform = checkNotNull(surface.entity.components.get<TransformComponent>())
    private var previous: EnvironmentCutoutOpening? = null
    private var shownAt: Long? = null

    fun present(opening: EnvironmentCutoutOpening, time: Long, reducedMotion: Boolean) {
        val last = previous
        if (last?.widthDegrees != opening.widthDegrees || last?.heightDegrees != opening.heightDegrees) {
            val halfWidth = opening.halfWidth / opening.distance
            val halfHeight = opening.halfHeight / opening.distance
            val boundary = opening.outline.map { Vector3(it.x * halfWidth, it.y * halfHeight, 0f) }
            val width = minOf(.040f, minOf(halfWidth, halfHeight) * .64f)
            surface.replace(passthroughRiftBorderMesh(boundary, width))
        }
        if (last != opening) {
            transform.position = opening.center
            transform.quaternion = opening.rotation
            transform.scaleVector = Vector3(opening.distance)
        }
        val start = shownAt ?: time.also { shownAt = it }
        val elapsed = (time - start).coerceAtLeast(0L)
        val pulse = if (reducedMotion) .92f else {
            val phase = (elapsed % 2_400_000_000L) * (2f * PI.toFloat() / 2_400_000_000f)
            val entrance = (elapsed / 290_000_000f).coerceAtMost(1f)
            .86f + .10f * cos(phase) + .04f * (1f - entrance)
        }
        surface.opacity(pulse)
        surface.entity.enabled = true
        previous = opening
    }

    override fun close() = surface.close()
}
