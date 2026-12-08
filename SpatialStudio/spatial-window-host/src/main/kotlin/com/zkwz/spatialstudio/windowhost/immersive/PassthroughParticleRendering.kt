package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** One static color/age/shimmer texture, shared by both ordinary particle meshes. */
internal class PassthroughParticleTextures : AutoCloseable {
    private val particleTexture = lazy {
        val width = TRAIL_TEXTURE_WIDTH
        val height = TRAIL_AGE_STEPS
        val pixels = IntArray(width * height) { index ->
            val column = index % width
            val row = index / width
            if (column >= TRAIL_CORE_TEXTURE_WIDTH) {
                val x = column - TRAIL_CORE_TEXTURE_WIDTH
                val strength = (x / TRAIL_HALO_TILE).toFloat() / (TRAIL_HALO_STEPS - 1)
                val dx = 2f * (x % TRAIL_HALO_TILE + .5f) / TRAIL_HALO_TILE - 1f
                val dy = 2f * (row % TRAIL_HALO_TILE + .5f) / TRAIL_HALO_TILE - 1f
                val r2 = dx * dx + dy * dy
                val falloff = (1f - sqrt(r2)).coerceAtLeast(0f) * exp(-3f * r2)
                Color.argb((255f * .58f * strength * falloff).toInt(), 76, 191, 255)
            } else {
                val decorative = column >= TRAIL_TEXTURE_VARIANT_WIDTH
                val x = column % TRAIL_TEXTURE_VARIANT_WIDTH
                val seed = (x % TRAIL_COLOR_STEPS).toFloat() / (TRAIL_COLOR_STEPS - 1)
                val shimmer = (x / TRAIL_COLOR_STEPS).toFloat() / (TRAIL_SHIMMER_STEPS - 1)
                val age = abs(2f * (row + .5f) / height - 1f)
                passthroughParticleColor(seed, shimmer, age, decorative)
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try { TextureResource.create(bitmap).also { it.toGlobal() } } finally { bitmap.recycle() }
    }
    val particle get() = particleTexture.value

    override fun close() { if (particleTexture.isInitialized()) particle.close() }
}

internal fun passthroughParticleMaterial(texture: TextureResource) = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
    setBaseColor(Color4(1f, 1f, 1f, 1f))
    setBaseColorTexture(texture)
    setApplyToneMapping(false)
    setCullingMode(MaterialCullingMode.BACK)
    setDepthTest(false)
    setDepthWrite(false)
    toGlobal()
}
