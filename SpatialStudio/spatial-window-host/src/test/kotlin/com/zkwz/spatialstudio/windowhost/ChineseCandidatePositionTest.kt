package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ChineseCandidatePositionTest {
    @Test fun followsCursorBelowTheCurrentTextLine() {
        val p=ChineseCandidatePosition(28,113,137,4)
        assertEquals(IntOffset(28,141),p.calculatePosition(IntRect(0,0,848,694),IntSize(1920,1080),LayoutDirection.Ltr,IntSize(500,80)))
    }
    @Test fun staysBelowTheCursorUsingTheExternalPopupArea() {
        val p=ChineseCandidatePosition(40,620,644,4)
        assertEquals(IntOffset(40,648),p.calculatePosition(IntRect(0,0,848,694),IntSize(1920,1080),LayoutDirection.Ltr,IntSize(500,80)))
    }
    @Test fun usesTheParentApplicationBoundsInsteadOfTheVirtualDisplay() {
        val p=ChineseCandidatePosition(810,113,137,4)
        assertEquals(IntOffset(348,141),p.calculatePosition(IntRect(0,0,848,694),IntSize(4000,4000),LayoutDirection.Ltr,IntSize(500,80)))
    }
}
