package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt

/** Ordinary Shared Space Planar defaults recovered from the supplied WorldSpace firmware. */
internal object ModelWindowPlacement {
    const val DISTANCE_M=1.75f
    const val ENTRY_DEPTH_M=2.25f
    val ENVIRONMENT_ENTRY_OFFSET=Vector3(0f,0f,-2.5f)
    private const val DEFAULT_ADSR_COEFFICIENT=.839f

    fun position(eye: Vector3,forward: Vector3): Vector3 = eye+forward*DISTANCE_M

    /** Raster density is not physical UI size. A Host dp and a 100%-scale Linux unit share
     * the same layout metre; the free pose may retain the original apparent body size. */
    fun layoutPixelsPerMeter(reference: Float, logicalDensity: Float?): Float =
        reference * (logicalDensity ?: 1f)
    /** Notes use their logical dimensions in space. Raster density must not enlarge their sheet or frame. */
    fun initialFreeScale(logicalDensity: Float?, source: WindowContentSource?): Float = when (source) {
        WindowContentSource.HOST_NOTE_EDITOR, WindowContentSource.HOST_NOTE_PAPER -> 1f
        else -> logicalDensity ?: 1f
    }

    /** Stage supplies its current pixel-to-meter mapping; do not assume dp is a millimeter. */
    fun pixelsPerMeter(pixelSpanInMeters: Vector3,pixels: Float): Float {
        val baseMetersPerPixel=sqrt(pixelSpanInMeters.x*pixelSpanInMeters.x+
            pixelSpanInMeters.y*pixelSpanInMeters.y+pixelSpanInMeters.z*pixelSpanInMeters.z)/pixels
        require(baseMetersPerPixel.isFinite() && baseMetersPerPixel>0f)
        val initialScale=(.8f*DISTANCE_M+.1f)/DEFAULT_ADSR_COEFFICIENT
        return 1f/(baseMetersPerPixel*initialScale)
    }
}
