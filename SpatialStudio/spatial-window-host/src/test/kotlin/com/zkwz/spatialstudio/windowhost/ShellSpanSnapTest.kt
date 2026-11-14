package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellSpanSnapTest {
    @Test fun candidatesUseTheSnapStepAndKeepTheOriginalSpan() {
        assertEquals(listOf(12, 14, 16, 18), ShellSpanSnap.candidates(12..18, 12).toList())
        // An untouched odd span is a no-op candidate, not a new 4 cm step.
        assertEquals(listOf(12, 14, 16, 17, 18), ShellSpanSnap.candidates(12..18, 17).toList())
    }

    @Test fun aRangeWithoutAStepKeepsItsOnlyLegalValue() {
        assertEquals(listOf(13), ShellSpanSnap.candidates(13..13, 13).toList())
        assertEquals(listOf(14), ShellSpanSnap.candidates(13..14, 14).toList())
    }

    @Test fun nearestPrefersTheOriginalOnATie() {
        val cell = ShellDesktopDefaults.CELL_M
        // 15 cells sits exactly between 14 and 16: the smaller span wins when neither is original.
        assertEquals(14, ShellSpanSnap.nearest(15 * cell, 12..18, 12))
        // The untouched span wins the same tie.
        assertEquals(16, ShellSpanSnap.nearest(15 * cell, 12..18, 16))
        assertEquals(14, ShellSpanSnap.nearest(15 * cell - 1e-6, 12..18, 16))
        assertEquals(18, ShellSpanSnap.nearest(17.6 * cell, 12..18, 12))
    }

    @Test fun nextReturnsOnlyStrictlyCloserLegalSpans() {
        assertEquals(30, ShellSpanSnap.next(28, 1, 12..40))
        assertEquals(26, ShellSpanSnap.next(28, -1, 12..40))
        assertEquals(40, ShellSpanSnap.next(39, 1, 12..40))
        assertNull(ShellSpanSnap.next(40, 1, 12..40))
        assertNull(ShellSpanSnap.next(12, -1, 12..40))
        assertNull(ShellSpanSnap.next(28, 0, 12..40))
    }

    @Test fun anEmptyOrNonFiniteRequestHasNoCandidate() {
        assertTrue(ShellSpanSnap.candidates(IntRange.EMPTY, 0).isEmpty())
        assertNull(ShellSpanSnap.nearest(Double.NaN, 12..40, 28))
        assertNull(ShellSpanSnap.nearest(1.0, IntRange.EMPTY, 28))
        assertNull(ShellSpanSnap.next(28, 1, IntRange.EMPTY))
    }
}
