package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/** One bounded analysis of the explicitly captured frame; no continuous screen observation. */
internal object ScreenshotSnap {
    fun detect(frame: Bitmap): List<ScreenshotCrop> {
        check(OpenCVLoader.initLocal()) { "opencv_unavailable" }
        val scale = minOf(1.0, 1024.0 / maxOf(frame.width, frame.height))
        val sample = Bitmap.createScaledBitmap(frame, (frame.width * scale).roundToInt().coerceAtLeast(1),
            (frame.height * scale).roundToInt().coerceAtLeast(1), true)
        val rgba = Mat()
        val gray = Mat()
        val edges = Mat()
        val hierarchy = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val contours = mutableListOf<MatOfPoint>()
        val points = MatOfPoint2f()
        val polygon = MatOfPoint2f()
        try {
            Utils.bitmapToMat(sample, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.Canny(gray, edges, 40.0, 100.0)
            Imgproc.morphologyEx(edges, edges, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val results = mutableListOf<ScreenshotCrop>()
            for (index in 0 until minOf(contours.size, 4096)) {
                val contour = contours[index]
                val rect = Geometry.boundingRect(contour)
                if (rect.width < 20 * scale || rect.height < 16 * scale || rect.area() < 600 * scale * scale) continue
                if (Geometry.contourArea(contour) / rect.area() < 0.8) continue
                contour.convertTo(points, CvType.CV_32F)
                Geometry.approxPolyDP(points, polygon, Geometry.arcLength(points, true) * 0.025, true)
                if (polygon.total() !in 4L..8L) continue
                val left = (rect.x / scale).roundToInt().coerceIn(0, frame.width - 1)
                val top = (rect.y / scale).roundToInt().coerceIn(0, frame.height - 1)
                val right = ((rect.x + rect.width) / scale).roundToInt().coerceIn(left + 1, frame.width)
                val bottom = ((rect.y + rect.height) / scale).roundToInt().coerceIn(top + 1, frame.height)
                results += ScreenshotCrop(left, top, right - left, bottom - top)
            }
            return results.distinct().sortedBy { it.area }.take(256) + ScreenshotCrop(0, 0, frame.width, frame.height)
        } finally {
            contours.forEach { it.release() }
            points.release()
            polygon.release()
            rgba.release()
            gray.release()
            edges.release()
            hierarchy.release()
            kernel.release()
            if (sample !== frame) sample.recycle()
        }
    }
}
