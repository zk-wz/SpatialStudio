package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.floor
import kotlin.math.min

/** One generated lattice mesh; SDK resources are created by the caller so geometry stays testable. */
internal data class ShellSnapMesh(val positions: List<Vector3>, val indices: List<Int>)

/**
 * Continuous horizontal and vertical lines on the real curved row surface. The lattice phase is
 * anchored to the work reference (integer multiples of the snap step), so it never slides with the
 * hand, the target or the gaze. Every quad corner is evaluated on [ShellCurvedViewport.foldPoint],
 * so a long line follows the surface instead of cutting through it as one chord.
 */
internal object ShellSnapGrid {
    const val MAX_QUADS = 16384
    /** Longest lattice segment between two surface evaluations. */
    private const val SEGMENT_M = .04

    fun lines(viewport: ShellCurvedViewport, fold: ShellRowFold, focusU: Double,
        u0: Double, u1: Double, y0: Double, y1: Double,
        step: Double, lineWidth: Double, maxQuads: Int = MAX_QUADS): ShellSnapMesh? {
        if (!(u0 < u1) || !(y0 < y1)) return null
        if (!step.isFinite() || step <= 0.0) return null
        if (!lineWidth.isFinite() || lineWidth <= 0.0) return null
        val half = lineWidth / 2
        val builder = Builder(maxQuads)
        var u = floor(u0 / step) * step
        while (u <= u1 + 1e-9) {
            var y = y0
            while (y < y1 - 1e-9) {
                val next = min(y1, y + SEGMENT_M)
                builder.quad(viewport, fold, focusU, u - half, u + half, y, next)
                y = next
            }
            u += step
        }
        var y = floor(y0 / step) * step
        while (y <= y1 + 1e-9) {
            var along = u0
            while (along < u1 - 1e-9) {
                val next = min(u1, along + SEGMENT_M)
                builder.quad(viewport, fold, focusU, along, next, y - half, y + half)
                along = next
            }
            y += step
        }
        return builder.build()
    }

    /** Four bands around the target span; the phase matches [lines] so both lattices stay aligned. */
    fun outline(viewport: ShellCurvedViewport, fold: ShellRowFold, focusU: Double,
        u0: Double, u1: Double, y0: Double, y1: Double, lineWidth: Double,
        maxQuads: Int = MAX_QUADS): ShellSnapMesh? {
        if (!(u0 < u1) || !(y0 < y1)) return null
        if (!lineWidth.isFinite() || lineWidth <= 0.0) return null
        val half = lineWidth / 2
        val builder = Builder(maxQuads)
        var u = u0
        while (u < u1 - 1e-9) {
            val next = min(u1, u + SEGMENT_M)
            builder.quad(viewport, fold, focusU, u, next, y1 - half, y1 + half)
            builder.quad(viewport, fold, focusU, u, next, y0 - half, y0 + half)
            u = next
        }
        var y = y0
        while (y < y1 - 1e-9) {
            val next = min(y1, y + SEGMENT_M)
            builder.quad(viewport, fold, focusU, u0 - half, u0 + half, y, next)
            builder.quad(viewport, fold, focusU, u1 - half, u1 + half, y, next)
            y = next
        }
        return builder.build()
    }

    private class Builder(private val maxQuads: Int) {
        private val positions = ArrayList<Vector3>()
        private val indices = ArrayList<Int>()
        private var quads = 0
        private var overflow = false

        fun quad(viewport: ShellCurvedViewport, fold: ShellRowFold, focusU: Double,
            ua: Double, ub: Double, ya: Double, yb: Double) {
            if (overflow) return
            if (quads >= maxQuads) {
                overflow = true
                return
            }
            val first = positions.size
            positions += point(viewport, fold, focusU, ua, ya)
            positions += point(viewport, fold, focusU, ub, ya)
            positions += point(viewport, fold, focusU, ub, yb)
            positions += point(viewport, fold, focusU, ua, yb)
            indices += first; indices += first + 1; indices += first + 2
            indices += first; indices += first + 2; indices += first + 3
            quads++
        }

        fun build(): ShellSnapMesh? =
            if (overflow || positions.isEmpty()) null else ShellSnapMesh(positions, indices)

        private fun point(viewport: ShellCurvedViewport, fold: ShellRowFold, focusU: Double,
            u: Double, y: Double): Vector3 = viewport.foldPoint(u, y, focusU, fold).position
    }
}
