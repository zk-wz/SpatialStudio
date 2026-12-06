package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import kotlin.math.abs
import kotlin.math.roundToInt

/** U is azimuth; V crosses the filament from dark edge to hot centre and back. */
internal object AudioDiscPalette {
    const val WIDTH = 128
    const val HEIGHT = 32
    private const val FIRST = WIDTH / 8
    private const val LAST = WIDTH - FIRST - 1
    // Use actual smoothed crest height, after amplitude and radial attenuation, in model metres.
    fun excitation(rise: Float) = (rise * 44f).coerceIn(0f, 1f)

    fun ridgeV(excitation: Float) = .24f + .26f * excitation

    private val exposure = FloatArray(HEIGHT) { row ->
        val d = (abs(2*row - (HEIGHT-1)) - 1).toFloat() / (HEIGHT-2)
        val shoulder = 1f - d
        .28f * shoulder + .72f * shoulder * shoulder * shoulder
    }

    fun u(station: Int, stations: Int): Float {
        val mix = 2f * minOf(station, stations-station) / stations
        return (FIRST + .5f + (LAST-FIRST)*mix) / WIDTH
    }

    fun pixels(start: Int, end: Int): IntArray {
        val result = IntArray(WIDTH*HEIGHT)
        val a = DiscHsv.fromArgb(start)
        val b = DiscHsv.fromArgb(end)
        val h0 = if (a.saturation == 0f) b.hue else a.hue
        val h1 = if (b.saturation == 0f) h0 else b.hue
        val delta = h1 - h0
        val arc = when {
            delta > 180f -> delta - 360f
            delta < -180f -> delta + 360f
            else -> delta
        }
        for (x in 0 until WIDTH) {
            val t = (x-FIRST).coerceIn(0, LAST-FIRST).toFloat() / (LAST-FIRST)
            val color = DiscHsv((h0 + arc*t + 360f) % 360f,
                a.saturation + (b.saturation-a.saturation)*t, a.value + (b.value-a.value)*t).argb
            val red = color ushr 16 and 255
            val green = color ushr 8 and 255
            val blue = color and 255
            // Only high-value ink rolls toward white, and only at the very centre.
            val value = maxOf(red, green, blue)
            val hot = ((value - 184f) / 71f).coerceAtLeast(0f)
            for (y in exposure.indices) {
                val e = exposure[y]
                val white = .09f * hot * hot * e * e * e
                fun emit(c: Int) = ((c + (value-c)*white)*e).roundToInt()
                result[y*WIDTH+x] = (255 shl 24) or (emit(red) shl 16) or (emit(green) shl 8) or emit(blue)
            }
        }
        return result
    }
}

/** Native resources shared by the Full stage and its portal draws. */
internal class AudioDiscGeometry(private val aperture: WidgetApertureMaterials) : AutoCloseable {
    private val paints = ArrayList<UnlitMaterial>(2)
    private var strip: TextureResource? = null
    lateinit var wires: AudioDiscFilaments; private set
    lateinit var materials: Array<Material>; private set

    private fun texture(style: AudioDiscStyle): TextureResource {
        val bitmap = Bitmap.createBitmap(AudioDiscPalette.pixels(style.startColor, style.endColor),
            AudioDiscPalette.WIDTH, AudioDiscPalette.HEIGHT, Bitmap.Config.ARGB_8888)
        return try { TextureResource.create(bitmap).also { it.toGlobal() } } finally { bitmap.recycle() }
    }

    fun prepare(style: AudioDiscStyle) {
        val ink = texture(style).also { strip = it }
        val line = UnlitMaterial.create(BlendingMode.OPAQUE).also(paints::add).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f)); setBaseColorTexture(ink)
            setDepthTest(true); setDepthWrite(true); setApplyToneMapping(false); toGlobal()
        }
        val glow = localLightSpill(ink, depthTest = true).also(paints::add).apply {
            setBaseColor(Color4(.95f, .95f, .95f, 1f))
        }
        materials = arrayOf(line, glow)
        wires = AudioDiscFilaments(style)
    }

    fun recolor(style: AudioDiscStyle) {
        val previous = strip!!
        val next = texture(style)
        try {
            paints.forEach { aperture.setBaseMap(it, next) }
        } catch (failure: Throwable) {
            try { paints.forEach { aperture.setBaseMap(it, previous) } } finally { next.close() }
            throw failure
        }
        strip = next
        previous.close()
    }

    fun resize(style: AudioDiscStyle, bind: (MeshResource) -> Unit) {
        val previous = wires
        val next = AudioDiscFilaments(style)
        try {
            bind(next.mesh)
        } catch (failure: Throwable) {
            try { bind(previous.mesh) } finally { next.close() }
            throw failure
        }
        wires = next
        previous.close()
    }

    override fun close() {
        if (::wires.isInitialized) wires.close()
        paints.forEach { it.close() }
        strip?.close()
    }
}
