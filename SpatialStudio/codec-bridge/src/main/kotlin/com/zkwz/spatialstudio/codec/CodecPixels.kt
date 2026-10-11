package com.zkwz.spatialstudio.codec

import android.media.Image
import java.io.IOException
import java.nio.ByteBuffer

internal object CodecPixels {
    init { System.loadLibrary("spatial_codec_pixels") }

    private external fun pack(y: ByteBuffer, u: ByteBuffer, v: ByteBuffer,
        rows: IntArray, pixels: IntArray, starts: IntArray, limits: IntArray,
        width: Int, height: Int, output: ByteArray): Boolean

    fun pack(image: Image, output: ByteArray) {
        val crop = image.cropRect
        val planes = image.planes
        val rows = IntArray(3) { planes[it].rowStride }
        val pixels = IntArray(3) { planes[it].pixelStride }
        val starts = IntArray(3) {
            val divisor = if (it == 0) 1 else 2
            planes[it].buffer.position() + crop.top / divisor * rows[it] + crop.left / divisor * pixels[it]
        }
        val limits = IntArray(3) { planes[it].buffer.limit() }
        if (!pack(planes[0].buffer, planes[1].buffer, planes[2].buffer,
                rows, pixels, starts, limits, crop.width(), crop.height(), output)) throw IOException("plane_bounds")
    }
}
