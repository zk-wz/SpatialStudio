package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * One workspace segment in the vertical fold. [lowerY]/[lowerZ] are the centre of its bottom
 * boundary in the fixed work reference; [pitch] is the uniform row pitch (positive above the
 * active row, negative below). [height] is the workspace maximum height, never the current
 * content height.
 */
internal data class ShellRowTrack(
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
internal data class ShellTrackMember(
    val id: WindowId,
    val rowIndex: Int,
    val rect: ShellRect,
    val arc: Double,
    val focusU: Double,
    val offsetX: Float,
    val offsetY: Float,
    val visibility: Float,
    val startU: Double = arc - focusU,
    val startY: Double = rect.y,
    val startVisibility: Float = visibility,
)

internal fun ShellTrackMember.presentedPose(viewport: ShellCurvedViewport, reference: ShellPose,
    track: ShellRowTrack, fraction: Float): ShellPose {
    val t = fraction.coerceIn(0f, 1f).toDouble()
    val u = startU + (arc - focusU - startU) * t
    val y = startY + (rect.y - startY) * t
    val body = viewport.trackPoint(u, y, 0.0, track).compose(
        ShellPose(com.pico.spatial.core.math.Vector3(-offsetX, -offsetY, 0f)))
    return reference.compose(body)
}

internal fun ShellTrackMember.presentedAlpha(fraction: Float): Float = when {
    fraction<=0f -> startVisibility
    fraction>=1f -> visibility
    else -> startVisibility + (visibility - startVisibility) * fraction
}

/**
 * A top-to-bottom track stack expressed by its first upper boundary and each row's pitch. Interpolating this state
 * (rather than independent row boundaries) keeps every shared boundary continuous while the
 * active row changes.
 */
internal data class ShellTrackState(
    val anchorY: Double,
    val anchorZ: Double,
    val pitches: List<Double>,
) {
    fun tracks(heights: List<Double>): List<ShellRowTrack> {
        if (pitches.size != heights.size) return emptyList()
        val result = ArrayList<ShellRowTrack>(heights.size)
        var y = anchorY
        var z = anchorZ
        for (index in heights.indices) {
            val height = heights[index]
            val pitch = pitches[index]
            val track = ShellRowTrack(y-height*cos(pitch),z-height*sin(pitch),pitch,height)
            result += track
            y = track.lowerY
            z = track.lowerZ
        }
        return result
    }

    fun lerp(target: ShellTrackState, fraction: Float): ShellTrackState {
        if (pitches.size != target.pitches.size) return target
        val t = fraction.coerceIn(0f, 1f).toDouble()
        return ShellTrackState(
            anchorY + (target.anchorY - anchorY) * t,
            anchorZ + (target.anchorZ - anchorZ) * t,
            pitches.mapIndexed { index, pitch -> pitch + (target.pitches[index] - pitch) * t },
        )
    }

    companion object {
        fun from(folds: List<ShellRowTrack>): ShellTrackState? {
            val first = folds.firstOrNull() ?: return null
            return ShellTrackState(first.upperY, first.upperZ, folds.map { it.pitch })
        }
    }
}

/**
 * Vertical fold geometry for the unbounded desktop. The active row is centred at y=0 and faces
 * forward; each row above is generated from the previous row's top boundary and each row below
 * from the previous row's bottom boundary. A small, tunable pitch increment keeps the stack close
 * to a vertical cylinder; zero gives parallel vertical tracks. Shared boundaries stay connected.
 */
internal object ShellTrackLayout {
    /** Content row plus one outboard square for the bottom controls; not content capacity. */
    val HEIGHT_M: Double = ShellDesktopDefaults.ROW_HEIGHT * ShellDesktopDefaults.CELL_M + ShellDesktopDefaults.TILED_GAP_M
    private val MAX_PITCH = 75.0 * PI / 180.0

    fun layout(rowCount: Int, activeIndex: Int, eyeDistanceM: Double,
        heightM: Double = HEIGHT_M,
        bendDegrees: Float = DesktopPreferences.DEFAULT_VERTICAL_BEND_DEGREES): List<ShellRowTrack> =
        layout(List(rowCount) { heightM }, activeIndex, eyeDistanceM, bendDegrees)

    fun layout(heights: List<Double>, activeIndex: Int, eyeDistanceM: Double,
        bendDegrees: Float = DesktopPreferences.DEFAULT_VERTICAL_BEND_DEGREES): List<ShellRowTrack> {
        if (heights.isEmpty() || activeIndex !in heights.indices ||
            !eyeDistanceM.isFinite() || eyeDistanceM <= 0.0) return emptyList()
        val folds = arrayOfNulls<ShellRowTrack>(heights.size)
        val activeHeight = heights[activeIndex]
        folds[activeIndex] = ShellRowTrack(-activeHeight / 2, 0.0, 0.0, activeHeight)
        val increment = bendDegrees * PI / 180.0
        // Above: this row's bottom is the previous (lower) row's top.
        for (index in activeIndex - 1 downTo 0) {
            val below = folds[index + 1] ?: return emptyList()
            val height = heights[index]
            val raw = (activeIndex - index) * increment
            val pitch = raw.coerceIn(-MAX_PITCH, MAX_PITCH)
            folds[index] = ShellRowTrack(below.upperY, below.upperZ, pitch, height,
                comfortable = raw.isFinite() && abs(raw) <= MAX_PITCH &&
                    forwardBoundary(below.upperY, below.upperZ, eyeDistanceM, height / 2))
        }
        // Below: this row's top is the previous (upper) row's bottom.
        for (index in activeIndex + 1 until heights.size) {
            val above = folds[index - 1] ?: return emptyList()
            val height = heights[index]
            val raw = (activeIndex - index) * increment
            val pitch = raw.coerceIn(-MAX_PITCH, MAX_PITCH)
            folds[index] = ShellRowTrack(
                above.lowerY - height * cos(pitch),
                above.lowerZ - height * sin(pitch),
                pitch, height, comfortable = raw.isFinite() && abs(raw) <= MAX_PITCH &&
                    forwardBoundary(above.lowerY, above.lowerZ, eyeDistanceM, height / 2))
        }
        return folds.map { it ?: return emptyList() }
    }

    /** Preserve the old solver's finite, forward-facing boundary condition for cold tracks. */
    private fun forwardBoundary(y: Double, z: Double, distance: Double, halfHeight: Double): Boolean {
        val depth = distance - z
        val radius = hypot(depth, y)
        return depth.isFinite() && radius.isFinite() && depth > 1e-9 && radius > halfHeight + 1e-9
    }
}
