package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs
import kotlin.math.sqrt

/** Privacy-preserving frame summary used by the Debug media-picture Gate. */
internal data class MediaFrameStatistics(
    val width: Int,
    val height: Int,
    val hash: String,
    val quantizedColors: Int,
    val lumaMin: Int,
    val lumaMax: Int,
    val lumaMean: Double,
    val uniqueRows: Int,
    val uniqueColumns: Int,
    val horizontalDelta: Double,
    val verticalDelta: Double,
) {
    val contentPass: Boolean
        get() = quantizedColors >= 64 &&
            lumaMax - lumaMin >= 40 &&
            uniqueRows >= (height / 3).coerceAtLeast(8) &&
            uniqueColumns >= (width / 3).coerceAtLeast(8) &&
            horizontalDelta >= 1.0 &&
            verticalDelta >= 1.0
}

internal data class MediaFrameSimilarity(
    val lumaCorrelation: Double,
    val rgbMeanAbsoluteError: Double,
) {
    val referencePass: Boolean
        get() = lumaCorrelation >= 0.80 && rgbMeanAbsoluteError <= 45.0
}

/** Operates on a small, row-major ARGB sampling grid; no frame pixels enter logs. */
internal object MediaFrameAnalyzer {
    fun statistics(pixels: IntArray, width: Int, height: Int): MediaFrameStatistics {
        require(width > 1 && height > 1 && pixels.size == width * height)
        val colors = HashSet<Int>()
        val rowHashes = HashSet<Long>()
        val columnHashes = LongArray(width) { FNV_OFFSET }
        var lumaMin = 255
        var lumaMax = 0
        var lumaSum = 0L
        var horizontalSum = 0L
        var verticalSum = 0L
        var frameHash = FNV_OFFSET

        for (y in 0 until height) {
            var rowHash = FNV_OFFSET
            for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val red = pixel ushr 16 and 0xff
                val green = pixel ushr 8 and 0xff
                val blue = pixel and 0xff
                val luma = luma(red, green, blue)
                lumaMin = minOf(lumaMin, luma)
                lumaMax = maxOf(lumaMax, luma)
                lumaSum += luma
                colors += ((red ushr 3) shl 10) or ((green ushr 3) shl 5) or (blue ushr 3)
                rowHash = fnv(rowHash, pixel)
                columnHashes[x] = fnv(columnHashes[x], pixel)
                frameHash = fnv(frameHash, pixel)
                if (x > 0) {
                    horizontalSum += abs(luma - lumaOf(pixels[y * width + x - 1]))
                }
                if (y > 0) {
                    verticalSum += abs(luma - lumaOf(pixels[(y - 1) * width + x]))
                }
            }
            rowHashes += rowHash
        }

        val pixelCount = width * height
        return MediaFrameStatistics(
            width = width,
            height = height,
            hash = frameHash.toULong().toString(16).padStart(16, '0'),
            quantizedColors = colors.size,
            lumaMin = lumaMin,
            lumaMax = lumaMax,
            lumaMean = lumaSum.toDouble() / pixelCount,
            uniqueRows = rowHashes.size,
            uniqueColumns = columnHashes.toSet().size,
            horizontalDelta = horizontalSum.toDouble() / (height * (width - 1)),
            verticalDelta = verticalSum.toDouble() / ((height - 1) * width),
        )
    }

    fun similarity(actual: IntArray, reference: IntArray): MediaFrameSimilarity {
        require(actual.size == reference.size && actual.isNotEmpty())
        val actualLuma = DoubleArray(actual.size)
        val referenceLuma = DoubleArray(reference.size)
        var actualMean = 0.0
        var referenceMean = 0.0
        var rgbError = 0L
        for (index in actual.indices) {
            actualLuma[index] = lumaOf(actual[index]).toDouble()
            referenceLuma[index] = lumaOf(reference[index]).toDouble()
            actualMean += actualLuma[index]
            referenceMean += referenceLuma[index]
            rgbError += abs((actual[index] ushr 16 and 0xff) - (reference[index] ushr 16 and 0xff))
            rgbError += abs((actual[index] ushr 8 and 0xff) - (reference[index] ushr 8 and 0xff))
            rgbError += abs((actual[index] and 0xff) - (reference[index] and 0xff))
        }
        actualMean /= actual.size
        referenceMean /= reference.size
        var covariance = 0.0
        var actualVariance = 0.0
        var referenceVariance = 0.0
        for (index in actual.indices) {
            val actualCentered = actualLuma[index] - actualMean
            val referenceCentered = referenceLuma[index] - referenceMean
            covariance += actualCentered * referenceCentered
            actualVariance += actualCentered * actualCentered
            referenceVariance += referenceCentered * referenceCentered
        }
        val denominator = sqrt(actualVariance * referenceVariance)
        return MediaFrameSimilarity(
            lumaCorrelation = if (denominator > 0.0) covariance / denominator else 0.0,
            rgbMeanAbsoluteError = rgbError.toDouble() / (actual.size * 3),
        )
    }

    private fun lumaOf(pixel: Int): Int = luma(
        pixel ushr 16 and 0xff,
        pixel ushr 8 and 0xff,
        pixel and 0xff,
    )

    private fun luma(red: Int, green: Int, blue: Int): Int =
        (77 * red + 150 * green + 29 * blue) ushr 8

    private fun fnv(hash: Long, pixel: Int): Long {
        var result = hash
        repeat(4) { byteIndex ->
            result = (result xor ((pixel ushr (byteIndex * 8)) and 0xff).toLong()) * FNV_PRIME
        }
        return result
    }

    private const val FNV_OFFSET = -3750763034362895579L
    private const val FNV_PRIME = 1099511628211L
}
