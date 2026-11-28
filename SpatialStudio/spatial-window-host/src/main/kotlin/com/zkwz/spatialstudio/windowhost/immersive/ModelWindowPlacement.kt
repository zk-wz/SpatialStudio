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
     * the same layout metre, independently of the window's distance-driven pose. */
    fun layoutPixelsPerMeter(reference: Float, logicalDensity: Float?): Float =
        reference * (logicalDensity ?: 1f)
    /** The complete ordinary window, including its chrome, has one distance-only pose scale. */
    fun poseScale(distanceM: Float): Float =
        ModelDistanceScale.normalizedFactor(distanceM,DISTANCE_M)

    /** Stage supplies its current pixel-to-meter mapping; do not assume dp is a millimeter. */
    fun pixelsPerMeter(pixelSpanInMeters: Vector3,pixels: Float): Float {
        val baseMetersPerPixel=sqrt(pixelSpanInMeters.x*pixelSpanInMeters.x+
            pixelSpanInMeters.y*pixelSpanInMeters.y+pixelSpanInMeters.z*pixelSpanInMeters.z)/pixels
        require(baseMetersPerPixel.isFinite() && baseMetersPerPixel>0f)
        val initialScale=(.8f*DISTANCE_M+.1f)/DEFAULT_ADSR_COEFFICIENT
        return 1f/(baseMetersPerPixel*initialScale)
    }
}
