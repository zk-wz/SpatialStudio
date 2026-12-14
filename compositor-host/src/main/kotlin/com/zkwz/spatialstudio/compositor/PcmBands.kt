package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin

/** One complex FFT measures two real channels without cancelling opposite-phase stereo. */
internal class PcmBands {
    companion object {
        const val FRAMES = 2048
        const val BYTES = FRAMES * 4

        // These tables are independent of the PCM and survive periods with no subscribers.
        private val window = DoubleArray(FRAMES) { (0.5 - 0.5 * cos(2 * PI * it / FRAMES)) / 32768 }
        private val c = DoubleArray(FRAMES / 2) { cos(-2 * PI * it / FRAMES) }
        private val s = DoubleArray(FRAMES / 2) { sin(-2 * PI * it / FRAMES) }
        private val reverse = IntArray(FRAMES) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(FRAMES)) }
        private val bands = IntArray(FRAMES / 2) { k ->
            // The first independent frequency is one bin above DC.
            (ln(1 + (k - 1).coerceAtLeast(0) / 7.0) / ln(1 + 768.0 / 7) * GuestSpectrum.BANDS)
                .toInt().coerceAtMost(GuestSpectrum.BANDS - 1)
        }
    }

    private val re = DoubleArray(FRAMES)
    private val im = DoubleArray(FRAMES)
    private val power = DoubleArray(GuestSpectrum.BANDS)
    val levels = FloatArray(GuestSpectrum.BANDS)

    fun transform(pcm: ByteArray) {
        // A running PipeWire sink may still send zero PCM. Preserve the zero frame without an FFT.
        var firstSignal = 0
        while (firstSignal < BYTES && pcm[firstSignal] == 0.toByte()) firstSignal++
        if (firstSignal == BYTES) {
            levels.fill(0f)
            return
        }
        for (i in 0 until FRAMES) {
            val p = i * 4; val j = reverse[i]
            re[j] = ((pcm[p].toInt() and 255) or (pcm[p + 1].toInt() shl 8)) * window[i]
            im[j] = ((pcm[p + 2].toInt() and 255) or (pcm[p + 3].toInt() shl 8)) * window[i]
        }
        var n = 2
        while (n <= FRAMES) {
            val half = n / 2; val stride = FRAMES / n
            for (start in 0 until FRAMES step n) for (i in 0 until half) {
                val a = start + i; val b = a + half; val w = i * stride
                val x = re[b] * c[w] - im[b] * s[w]; val y = re[b] * s[w] + im[b] * c[w]
                re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y
            }
            n *= 2
        }
        power.fill(0.0)
        for (k in 1 until FRAMES / 2) {
            val j = FRAMES - k
            val p = re[k]*re[k] + im[k]*im[k] + re[j]*re[j] + im[j]*im[j]
            val band = bands[k]; if (p > power[band]) power[band] = p
        }
        for (i in levels.indices) {
            val p = power[i] * (4.0 / (FRAMES * FRAMES))
            levels[i] = if (p < 0.000001) 0f else ((60 + 10 * log10(p)) / 60).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
