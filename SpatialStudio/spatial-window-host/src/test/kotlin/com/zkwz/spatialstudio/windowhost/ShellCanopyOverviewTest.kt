package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellCanopyOverviewTest {
    private val id = WindowId("window")
    private val rows = mapOf(
        ShellCanopyWorkspace.FIRST to Rect(0f,0f,400f,50f),
        ShellCanopyWorkspace.SECOND to Rect(0f,55f,400f,105f),
        ShellCanopyWorkspace.THIRD to Rect(0f,110f,400f,160f))

    @Test fun liftedCardKeepsTheGrabOffsetAndFollowsEveryPointerPosition() {
        val drag = ShellCanopyCardDrag(id,ShellCanopyWorkspace.FIRST,
            Offset(90f,15f),Offset(12f,10f),IntSize(64,48))
        assertEquals(Offset(102f,25f),drag.center)
        val moved = drag.follow(Offset(220f,79f))
        assertEquals(Offset(232f,89f),moved.center)
        assertEquals(drag.size,moved.size)
        assertEquals(ShellCanopyWorkspace.SECOND,moved.destination(rows))
        val movedAgain = moved.follow(Offset(221f,80f))
        assertEquals(Offset(233f,90f),movedAgain.center)
        assertEquals(ShellCanopyWorkspace.SECOND,movedAgain.destination(rows))
    }

    @Test fun onlyPointerOverAnotherRealDesktopRowIsADrop() {
        val drag = ShellCanopyCardDrag(id,ShellCanopyWorkspace.SECOND,
            Offset(60f,70f),Offset(0f,30f),IntSize(64,48))
        assertNull(drag.destination(rows))
        assertNull(drag.follow(Offset(60f,107f)).destination(rows))
        assertNull(drag.follow(Offset(401f,140f)).destination(rows))
        assertEquals(ShellCanopyWorkspace.THIRD,drag.follow(Offset(60f,111f)).destination(rows))
        assertEquals(ShellCanopyWorkspace.FIRST,drag.follow(Offset(60f,45f)).destination(rows))
    }
}
