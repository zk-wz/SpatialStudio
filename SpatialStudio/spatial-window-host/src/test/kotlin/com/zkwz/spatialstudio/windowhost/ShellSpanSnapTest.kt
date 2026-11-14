package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellSpanSnapTest {
    private val cell = ShellDesktopDefaults.CELL_M

    @Test fun candidatesUseTheSnapStepAndKeepTheOriginalSpan() {
        assertEquals(listOf(12, 14, 16, 18),
            ShellSpanSnap.candidates(12..18, 12, keepOriginal = true).toList())
        // An untouched odd span is a no-op candidate, not a new 4 cm step.
        assertEquals(listOf(12, 14, 16, 17, 18),
            ShellSpanSnap.candidates(12..18, 17, keepOriginal = true).toList())
        // Once the axis was really edited the odd span stops being a legal target.
        assertEquals(listOf(12, 14, 16, 18),
            ShellSpanSnap.candidates(12..18, 17, keepOriginal = false).toList())
    }

    @Test fun aRangeWithoutAStepKeepsItsOnlyLegalValue() {
        // A real constraint without any even span is the documented exception, edited or not.
        assertEquals(listOf(13), ShellSpanSnap.candidates(13..13, 13, keepOriginal = true).toList())
        assertEquals(listOf(13), ShellSpanSnap.candidates(13..13, 13, keepOriginal = false).toList())
        assertEquals(listOf(14), ShellSpanSnap.candidates(13..14, 14, keepOriginal = true).toList())
        assertEquals(listOf(14), ShellSpanSnap.candidates(13..14, 14, keepOriginal = false).toList())
    }

    @Test fun nearestPrefersTheOriginalOnATie() {
        // 15 cells sits exactly between 14 and 16: the smaller span wins when neither is original.
        assertEquals(14, ShellSpanSnap.nearest(15 * cell, 12..18, 12, keepOriginal = true))
        // The untouched span wins the same tie.
        assertEquals(16, ShellSpanSnap.nearest(15 * cell, 12..18, 16, keepOriginal = true))
        assertEquals(14, ShellSpanSnap.nearest(15 * cell - 1e-6, 12..18, 16, keepOriginal = true))
        assertEquals(18, ShellSpanSnap.nearest(17.6 * cell, 12..18, 12, keepOriginal = true))
        // An edited axis never returns the odd original.
        assertEquals(16, ShellSpanSnap.nearest(17 * cell, 12..18, 17, keepOriginal = false))
    }

    @Test fun nextReturnsOnlyStrictlyCloserLegalSpans() {
        assertEquals(30, ShellSpanSnap.next(28, 1, 12..40))
        assertEquals(26, ShellSpanSnap.next(28, -1, 12..40))
        assertEquals(40, ShellSpanSnap.next(39, 1, 12..40))
        assertNull(ShellSpanSnap.next(40, 1, 12..40))
        assertNull(ShellSpanSnap.next(12, -1, 12..40))
        assertNull(ShellSpanSnap.next(28, 0, 12..40))
        // An odd current span still steps onto the coarse lattice.
        assertEquals(28, ShellSpanSnap.next(27, 1, 12..40))
        assertEquals(26, ShellSpanSnap.next(27, -1, 12..40))
    }

    @Test fun anEmptyOrNonFiniteRequestHasNoCandidate() {
        assertTrue(ShellSpanSnap.candidates(IntRange.EMPTY, 0, keepOriginal = true).isEmpty())
        assertNull(ShellSpanSnap.nearest(Double.NaN, 12..40, 28, keepOriginal = true))
        assertNull(ShellSpanSnap.nearest(1.0, IntRange.EMPTY, 28, keepOriginal = true))
        assertNull(ShellSpanSnap.next(28, 1, IntRange.EMPTY))
    }
}
