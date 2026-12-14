package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import kotlin.math.abs
import kotlin.math.min

internal enum class ShellPreviewFace { LANDING, RESIZE, MANAGED_RESIZE }

internal object ShellPreviewAppearance {
    val grid = Color(0xFFBAD6E5) // design-style: fixed-figma-color user-approved ice blue grid
    const val gridAlpha = .13f
    const val rimWidthScale = .28f
    const val gridLineWidth = .00085
    val rim = Color(0xFFE4F4FF) // design-style: fixed-figma-color user-approved preview rim
    val corner = Color(0xFFF6FBFF) // design-style: fixed-figma-color user-approved corner highlight
    val fill = Color(0xFFE6EEF3) // design-style: fixed-figma-color user-approved translucent preview
    val lowerFill = Color(0xFFCFDFEA) // design-style: fixed-figma-color shared navigation glass lower tint
    val darkRim = Color(0xFF485C70) // design-style: fixed-figma-color shared navigation glass bevel
    const val rimAlpha = .85f
    const val cornerAlpha = .95f

    /** Only the actual landing candidate owns a rim in a managed resize. */
    fun resizeFace(managed: Boolean) = if (managed) ShellPreviewFace.MANAGED_RESIZE else ShellPreviewFace.RESIZE

    fun fillTop(face: ShellPreviewFace) = fill.copy(alpha = if (face == ShellPreviewFace.LANDING) .15f else .35f)
    fun fillBottom(face: ShellPreviewFace) = lowerFill.copy(alpha = if (face == ShellPreviewFace.LANDING) .08f else .25f)

    /** Static UV-space sheen, translucent center, contrasting narrow rim and brighter corners. */
    fun sample(u: Float, v: Float, face: ShellPreviewFace): Color {
        val body = mix(fillTop(face), fillBottom(face), v)
        // The continuous resize silhouette has no second rim, bevel or glow.
        if (face == ShellPreviewFace.MANAGED_RESIZE) return body
        val dx = min(u, 1f - u)
        val dy = min(v, 1f - v)
        // Scale the bevel, rim and surrounding sheen together; corner segment lengths stay unchanged.
        val edge = min(dx, dy) / rimWidthScale
        val cornerWeight = 1f - smooth(.07f, .14f, maxOf(dx, dy))
        val sheen = 1f - smooth(.012f, .040f, edge)
        val glassBody = mix(body, rim.copy(alpha = .28f), sheen * .55f)
        // Thin dark outer bevel handles bright passthrough; the bright interior rim handles dark scenes.
        val bevel = 1f - smooth(.003f, .007f, edge)
        val underRim = mix(glassBody, darkRim.copy(alpha = .40f), bevel)
        val rimWeight = 1f - smooth(.0035f, .0075f, abs(edge - .009f))
        val light = mix(rim.copy(alpha = rimAlpha), corner.copy(alpha = cornerAlpha), cornerWeight)
        return mix(underRim, light, rimWeight)
    }

    private fun mix(a: Color, b: Color, weight: Float) = Color(
        a.red + (b.red - a.red) * weight,
        a.green + (b.green - a.green) * weight,
        a.blue + (b.blue - a.blue) * weight,
        a.alpha + (b.alpha - a.alpha) * weight)

    private fun smooth(start: Float, end: Float, value: Float): Float {
        val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Static textures are generated only once per Stage, not per gesture or frame. */
    fun texture(face: ShellPreviewFace): TextureResource {
        // Keep the narrower lines sampled at approximately their original texel resolution.
        val side = if (face == ShellPreviewFace.MANAGED_RESIZE) 64 else 512
        val pixels = IntArray(side * side) { index ->
            sample((index % side).toFloat() / (side - 1), (index / side).toFloat() / (side - 1), face).toArgb()
        }
        val bitmap = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        return try { TextureResource.create(bitmap).also { it.toGlobal() } } finally { bitmap.recycle() }
    }

    fun material(texture: TextureResource, depthTest: Boolean = false): UnlitMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setBaseColorTexture(texture)
        setOpacity(1f)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setDepthTest(depthTest)
        setApplyToneMapping(false)
        toGlobal()
    }
}
