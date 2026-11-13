package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * One workspace segment in the vertical fold. [lowerY]/[lowerZ] are the centre of its bottom
 * boundary in the fixed work reference; [pitch] is the uniform row pitch (positive above the
 * active row, negative below). [height] is the workspace maximum height, never the current
 * content height.
 */
internal data class ShellRowFold(
    val lowerY: Double,
    val lowerZ: Double,
    val pitch: Double,
    val height: Double,
    val comfortable: Boolean = true,
) {
    val upperY get() = lowerY + height * cos(pitch)
    val upperZ get() = lowerZ + height * sin(pitch)
}

/** One visible member participating in a band-fold animation. */
internal data class ShellFoldMember(
    val id: WindowId,
    val rowIndex: Int,
    val rect: ShellRect,
    val arc: Double,
    val focusU: Double,
    val offsetX: Float,
    val offsetY: Float,
    val visibility: Float,
)

/**
 * A whole folded band expressed by one anchor and one pitch per row. Interpolating this state
 * (rather than independent row boundaries) keeps every shared boundary continuous while the
 * active row changes.
 */
internal data class ShellFoldBandState(
    val anchorY: Double,
    val anchorZ: Double,
    val pitches: List<Double>,
) {
    fun folds(heights: List<Double>): List<ShellRowFold> {
        if (pitches.size != heights.size) return emptyList()
        val result = ArrayList<ShellRowFold>(heights.size)
        var y = anchorY
        var z = anchorZ
        for (index in heights.indices) {
            val fold = ShellRowFold(y, z, pitches[index], heights[index])
            result += fold
            y = fold.upperY
            z = fold.upperZ
        }
        return result
    }

    fun lerp(target: ShellFoldBandState, fraction: Float): ShellFoldBandState {
        if (pitches.size != target.pitches.size) return target
        val t = fraction.coerceIn(0f, 1f).toDouble()
        return ShellFoldBandState(
            anchorY + (target.anchorY - anchorY) * t,
            anchorZ + (target.anchorZ - anchorZ) * t,
            pitches.mapIndexed { index, pitch -> pitch + (target.pitches[index] - pitch) * t },
        )
    }

    companion object {
        fun from(folds: List<ShellRowFold>): ShellFoldBandState? {
            val first = folds.firstOrNull() ?: return null
            return ShellFoldBandState(first.lowerY, first.lowerZ, folds.map { it.pitch })
        }
    }
}

/**
 * Vertical fold geometry for the unbounded desktop. The active row is centred at y=0 and faces
 * forward; each row above is generated from the previous row's top boundary and each row below
 * from the previous row's bottom boundary. The pitch solves the row centre toward the fixed eye
 * point, so adjacent rows share their full horizontal boundary instead of rotating around their
 * own centres.
 */
internal object ShellFoldLayout {
    val HEIGHT_M: Double = ShellDesktopDefaults.ROW_HEIGHT * ShellDesktopDefaults.CELL_M
    private val MAX_PITCH = 75.0 * PI / 180.0

    fun layout(rowCount: Int, activeIndex: Int, eyeDistanceM: Double,
        heightM: Double = HEIGHT_M): List<ShellRowFold> =
        layout(List(rowCount) { heightM }, activeIndex, eyeDistanceM)

    fun layout(heights: List<Double>, activeIndex: Int, eyeDistanceM: Double): List<ShellRowFold> {
        if (heights.isEmpty() || activeIndex !in heights.indices ||
            !eyeDistanceM.isFinite() || eyeDistanceM <= 0.0) return emptyList()
        val folds = arrayOfNulls<ShellRowFold>(heights.size)
        val activeHeight = heights[activeIndex]
        folds[activeIndex] = ShellRowFold(-activeHeight / 2, 0.0, 0.0, activeHeight)
        // Above: this row's bottom is the previous (lower) row's top.
        for (index in activeIndex - 1 downTo 0) {
            val below = folds[index + 1] ?: return emptyList()
            val height = heights[index]
            val raw = pitch(below.upperY, below.upperZ, eyeDistanceM, height / 2, 1.0)
            val pitch = raw?.coerceIn(-MAX_PITCH, MAX_PITCH) ?: MAX_PITCH
            folds[index] = ShellRowFold(below.upperY, below.upperZ, pitch, height,
                comfortable = raw != null && abs(raw) <= MAX_PITCH)
        }
        // Below: this row's top is the previous (upper) row's bottom.
        for (index in activeIndex + 1 until heights.size) {
            val above = folds[index - 1] ?: return emptyList()
            val height = heights[index]
            val raw = pitch(above.lowerY, above.lowerZ, eyeDistanceM, height / 2, -1.0)
            val pitch = raw?.coerceIn(-MAX_PITCH, MAX_PITCH) ?: -MAX_PITCH
            folds[index] = ShellRowFold(
                above.lowerY - height * cos(pitch),
                above.lowerZ - height * sin(pitch),
                pitch, height, comfortable = raw != null && abs(raw) <= MAX_PITCH)
        }
        return folds.map { it ?: return emptyList() }
    }

    /** Solve `D sin p - y cos p = sigma * q`; null means no finite, forward-facing branch. */
    private fun pitch(boundaryY: Double, boundaryZ: Double, eyeDistanceM: Double,
        halfHeight: Double, sigma: Double): Double? {
        val depth = eyeDistanceM - boundaryZ
        val radius = hypot(depth, boundaryY)
        if (!depth.isFinite() || !radius.isFinite() || depth <= 1e-9 ||
            radius <= halfHeight + 1e-9) return null
        val beta = atan2(boundaryY, depth)
        val angle = asin((sigma * halfHeight / radius).coerceIn(-1.0, 1.0))
        return (beta + angle).takeIf { it.isFinite() }
    }
}
