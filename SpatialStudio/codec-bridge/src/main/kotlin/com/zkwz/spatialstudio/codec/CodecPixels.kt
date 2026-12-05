package com.zkwz.spatialstudio.codec

import android.graphics.Rect
import android.media.Image
import java.io.IOException
import java.nio.ByteBuffer

internal object CodecPixels {
    init { System.loadLibrary("spatial_codec_pixels") }

    private external fun pack(y: ByteBuffer, u: ByteBuffer, v: ByteBuffer,
        rows: IntArray, pixels: IntArray, starts: IntArray, limits: IntArray,
        width: Int, height: Int, output: ByteArray): Boolean

    /** Only stride metadata is reusable; never retain an Image, plane or decoder buffer. */
    class Layout {
        private val rows = IntArray(3)
        private val pixels = IntArray(3)
        private val starts = IntArray(3)
        private val limits = IntArray(3)

        fun pack(crop: Rect, planes: Array<Image.Plane>, output: ByteArray) {
            for (i in planes.indices) {
                val plane = planes[i]
                val divisor = if (i == 0) 1 else 2
                rows[i] = plane.rowStride
                pixels[i] = plane.pixelStride
                val buffer = plane.buffer
                starts[i] = buffer.position() + crop.top / divisor * rows[i] + crop.left / divisor * pixels[i]
                limits[i] = buffer.limit()
            }
            if (!CodecPixels.pack(planes[0].buffer, planes[1].buffer, planes[2].buffer,
                    rows, pixels, starts, limits, crop.width(), crop.height(), output)) throw IOException("plane_bounds")
        }
    }
}
