package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/**
 * User-visible span snapping. Layout still encodes spans in [ShellDesktopDefaults.CELL_M] cells so
 * existing odd spans, product bounds and the row band keep their physical size, but every explicit
 * edit lands on [ShellDesktopDefaults.SNAP_CELLS]-cell steps. A range without such a step keeps its
 * only legal value instead of silently falling back to the finer lattice.
 */
internal object ShellSpanSnap {
    /**
     * Legal edit targets inside [range]: every step multiple, plus [original] as the no-op candidate
     * when [keepOriginal] still holds, so an untouched odd span is never rewritten by merely opening
     * the gesture. A range without any step multiple keeps its legal value as the constraint
     * exception; it never becomes a hidden finer lattice.
     */
    fun candidates(range: IntRange, original: Int, keepOriginal: Boolean): IntArray {
        if (range.isEmpty()) return IntArray(0)
        val step = ShellDesktopDefaults.SNAP_CELLS
        val result = ArrayList<Int>((range.last - range.first) / step + 2)
        var value = ceilToStep(range.first, step)
        while (value <= range.last) {
            result += value
            value += step
        }
        val keep = original.takeIf { keepOriginal && it in range }
        if (keep != null && result.none { it == keep }) result += keep
        if (result.isEmpty()) result += original.coerceIn(range.first, range.last)
        result.sort()
        return result.toIntArray()
    }

    /** Nearest legal span to [valueM]; ties prefer [original], then the smaller span. */
    fun nearest(valueM: Double, range: IntRange, original: Int, keepOriginal: Boolean): Int? {
        if (!valueM.isFinite() || range.isEmpty()) return null
        val cell = ShellDesktopDefaults.CELL_M
        var best: Int? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (candidate in candidates(range, original, keepOriginal)) {
            val distance = abs(candidate * cell - valueM)
            if (distance < bestDistance - 1e-9) {
                best = candidate
                bestDistance = distance
                continue
            }
            if (abs(distance - bestDistance) > 1e-9) continue
            val current = best ?: continue
            best = when {
                candidate == original -> candidate
                current == original -> current
                candidate < current -> candidate
                else -> current
            }
        }
        return best
    }

    /** Next legal span strictly beyond [current] in [direction] (-1 or +1), or null at the bound. */
    fun next(current: Int, direction: Int, range: IntRange): Int? {
        if (direction != -1 && direction != 1) return null
        if (range.isEmpty()) return null
        var best: Int? = null
        for (candidate in candidates(range, current, keepOriginal = false)) {
            if (direction > 0) {
                if (candidate <= current) continue
                if (best == null || candidate < best!!) best = candidate
            } else {
                if (candidate >= current) continue
                if (best == null || candidate > best!!) best = candidate
            }
        }
        return best
    }

    private fun ceilToStep(value: Int, step: Int): Int =
        if (value >= 0) (value + step - 1) / step * step else value / step * step
}
