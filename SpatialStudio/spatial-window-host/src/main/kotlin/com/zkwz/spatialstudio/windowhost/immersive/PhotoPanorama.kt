package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One 200° × 180° angular color image, independent of its eventual compositing mask. */
object PhotoPanorama {
    const val FILE_NAME = "panorama-v5.png"
    const val IMPORTED_FILE_NAME = "panorama-180.source"
    private const val WIDTH = 6144
    private const val HEIGHT = 4096
    private val horizontalHalfSpan = Math.toRadians(100.0).toFloat()
    private val verticalHalfSpan = (Math.PI * .5).toFloat()

    // Color generation, mask and mesh must use exactly the same angular domain and UVs.
    internal fun pitchAt(fraction: Double) = (2.0 * verticalHalfSpan * (.5 - fraction)).toFloat()

    internal class Projection(aspect: Float, val direct: Boolean = false) {
        // Match the visible horizontal silhouette as closely as the source aspect allows.
        val halfH = if (direct) verticalHalfSpan else minOf(Math.toRadians(95.0).toFloat(), Math.toRadians(75.0).toFloat() * aspect)
        val halfV = if (direct) verticalHalfSpan else halfH / aspect
        // Raise the source itself with the envelope. Leave a little angular room at the
        // pole for tall portraits, which already occupy most of the vertical domain.
        val centerPitch = if (direct) 0f else minOf(Math.toRadians(12.0).toFloat(), Math.toRadians(85.0).toFloat() - halfV)
        fun yawAt(fraction: Double) = (2.0 * outerH * (fraction - .5)).toFloat()
        fun photoX(yaw: Float) = yaw / halfH
        fun photoY(pitch: Float) = (pitch - centerPitch) / halfV
        val outerH = if (direct) verticalHalfSpan else horizontalHalfSpan
        val outerUp = minOf(halfV + Math.toRadians(8.0).toFloat(), Math.toRadians(89.0).toFloat() - centerPitch)
        val outerDown = minOf(halfV + Math.toRadians(5.0).toFloat(), Math.toRadians(89.0).toFloat() + centerPitch)
    }

    internal fun smoother(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * it * (10f + it * (6f * it - 15f)) }

    /** Approach the source edge with zero first/second derivative before reflecting into the blur. */
    internal fun sourceCoordinate(value: Float, edgeStart: Float = .92f): Float {
        val a = abs(value)
        val mapped = when {
            a <= edgeStart -> a
            a <= 1f -> {
                val band = 1f - edgeStart
                val t = (a - edgeStart) / band
                // Quintic Hermite: position, derivative and curvature match the unchanged inner sampling.
                edgeStart + band * (t + t * t * t * (4f + t * (3f * t - 7f)))
            }
            else -> 1f - .32f * smoother((a - 1f) / .90f)
        }
        return if (value < 0f) -mapped else mapped
    }

    private fun unblurredAxis(value: Float, start: Float, end: Float): Float =
        1f - smoother((abs(value) - start) / (end - start))

    private fun mix(a: Int, b: Int, t: Float): Int {
        val weight = (t * 256f).roundToInt().coerceIn(0, 256)
        val left = 256 - weight
        val rb = ((((a and 0x00ff00ff) * left + (b and 0x00ff00ff) * weight) ushr 8) and 0x00ff00ff)
        val g = ((((a and 0x0000ff00) * left + (b and 0x0000ff00) * weight) ushr 8) and 0x0000ff00)
        return 0xff000000.toInt() or rb or g
    }

    // All columns in an output scanline use the same two source rows. Consecutive
    // indices occupy different slots even when projection reflects or skips rows.
    private class Pixels(private val bitmap: Bitmap) {
        private val width = bitmap.width
        private val rows = Array(2) { IntArray(width) }
        private val indices = intArrayOf(-1, -1)
        private var upper = rows[0]
        private var lower = rows[1]
        private var fraction = 0f

        private fun row(y: Int): IntArray {
            val slot = y and 1
            if (indices[slot] != y) {
                bitmap.getPixels(rows[slot], 0, width, 0, y, width, 1)
                indices[slot] = y
            }
            return rows[slot]
        }

        fun seek(v: Float) {
            val py = v.coerceIn(0f, 1f) * (bitmap.height - 1)
            val y = py.toInt()
            upper = row(y)
            lower = row(minOf(y + 1, bitmap.height - 1))
            fraction = py - y
        }

        fun sample(u: Float): Int {
            val px = u.coerceIn(0f, 1f) * (width - 1)
            val x = px.toInt(); val nx = minOf(x + 1, width - 1)
            return mix(mix(upper[x], upper[nx], px - x), mix(lower[x], lower[nx], px - x), fraction)
        }
    }

    private inline fun <T> withProxy(source: Bitmap, longest: Int, block: (Pixels) -> T): T {
        val scale = minOf(1f, longest.toFloat() / maxOf(source.width, source.height))
        val bitmap = Bitmap.createScaledBitmap(source, (source.width * scale).roundToInt().coerceAtLeast(1),
            (source.height * scale).roundToInt().coerceAtLeast(1), true)
        return try { block(Pixels(bitmap)) } finally { if (bitmap !== source) bitmap.recycle() }
    }

    /** Generate the full opaque panorama from a single continuous source-color sampling function. */
    suspend fun create(source: Bitmap): Bitmap = withProxy(source, 384) { medium ->
        withProxy(source, 48) { soft -> generate(source, medium, soft) }
    }

    private suspend fun generate(source: Bitmap, medium: Pixels, soft: Pixels): Bitmap {
        val projection = Projection(source.width.toFloat() / source.height)
        val sharp = Pixels(source)
        // Sample pixel centers. Yaw spans 200°, pitch spans 180°, with separate pixel densities.
        // Equal angular steps wrap the photograph itself around the dome. The previous
        // pinhole projection kept straight planar picture lines when looking from center.
        val x = FloatArray(WIDTH) { column -> projection.photoX(projection.yawAt((column + .5) / WIDTH)) }
        val mappedU = FloatArray(WIDTH) { (sourceCoordinate(x[it], .96f) + 1f) * .5f }
        val nearX = FloatArray(WIDTH) { unblurredAxis(x[it], .94f, 1.24f) }
        val farX = FloatArray(WIDTH) { unblurredAxis(x[it], 1.12f, 1.82f) }
        val output = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        val row = IntArray(WIDTH)
        try {
            for (j in 0 until HEIGHT) {
                if (j % 32 == 0) currentCoroutineContext().ensureActive()
                val py = projection.photoY(pitchAt((j + .5) / HEIGHT))
                val v = (1f - sourceCoordinate(py)) * .5f
                val nearY = unblurredAxis(py, .88f, 1.18f)
                val farY = unblurredAxis(py, 1.12f, 1.82f)
                sharp.seek(v); medium.seek(v); soft.seek(v)
                for (i in 0 until WIDTH) {
                    val u = mappedU[i]
                    // Start softening just inside the image, blend independently on each axis,
                    // and continue into low frequencies without a straight reflected seam.
                    val nearBlur = 1f - nearX[i] * nearY
                    val farBlur = 1f - farX[i] * farY
                    row[i] = when {
                        farBlur >= 1f -> soft.sample(u)
                        nearBlur >= 1f -> if (farBlur == 0f) medium.sample(u) else mix(medium.sample(u), soft.sample(u), farBlur)
                        nearBlur == 0f -> sharp.sample(u)
                        else -> {
                            val color = mix(sharp.sample(u), medium.sample(u), nearBlur)
                            if (farBlur == 0f) color else mix(color, soft.sample(u), farBlur)
                        }
                    }
                }
                output.setPixels(row, 0, WIDTH, 0, j, WIDTH, 1)
            }
            return output
        } catch (failure: Throwable) { output.recycle(); throw failure }
    }

    /** Rounded angular envelope, not a cosine limited to the forward hemisphere. */
    private fun outlineRadius(p: Projection, yaw: Float, pitch: Float): Float {
        val x = yaw / p.outerH
        val relativePitch = pitch - p.centerPitch
        val y = relativePitch / if (relativePitch >= 0f) p.outerUp else p.outerDown
        val x2 = x * x; val y2 = y * y
        // A rounded fourth-power outline stays wide through the sides and narrows smoothly at corners.
        return sqrt(sqrt(x2 * x2 + y2 * y2))
    }

    /** Presentation-only alpha. Full 200° width includes directions beyond either 90° side. */
    internal fun opacity(p: Projection, yaw: Float, pitch: Float): Float =
        if (p.direct) smoother(cos(yaw) * cos(pitch) / sin(Math.toRadians(10.0).toFloat()))
        else 1f - smoother((outlineRadius(p, yaw, pitch) - .88f) / .12f)

    /** Keep a filtering margin around the visible mask, without writing depth over the rest of the world. */
    internal fun mayCover(p: Projection, yaw: Float, pitch: Float): Boolean =
        p.direct || outlineRadius(p, yaw, pitch) <= 1.035f

    /** Apply a small independently computed mask to a mutable display bitmap with filtered sampling. */
    internal fun applyDisplayMask(image: Bitmap, projection: Projection) {
        val width = 1024; val height = 768
        val row = IntArray(width)
        val yaw = FloatArray(width) { i -> projection.yawAt((i + .5) / width) }
        val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            for (j in 0 until height) {
                val pitch = pitchAt((j + .5) / height)
                for (i in 0 until width) {
                    val a = (opacity(projection, yaw[i], pitch) * 255f).roundToInt()
                    row[i] = (a shl 24) or 0x00ffffff
                }
                mask.setPixels(row, 0, width, 0, j, width, 1)
            }
            image.setHasAlpha(true)
            Canvas(image).drawBitmap(mask, null, Rect(0, 0, image.width, image.height), Paint(Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            })
        } finally { mask.recycle() }
    }
}
