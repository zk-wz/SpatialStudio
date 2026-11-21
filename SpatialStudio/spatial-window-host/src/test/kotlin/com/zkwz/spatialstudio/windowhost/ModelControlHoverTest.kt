package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Pointer ownership regressions; compile these specifications without executing device input. */
class ModelControlHoverTest {
    @Test fun movingFromCornerAcrossTitleAndButtonsKeepsChromeUntilThePointerLeaves() {
        val hover=ModelControlHover()
        val id=WindowId("chrome-corner")
        val corner=ModelControlHover.Candidate(id,ModelControl.RESIZE_LEFT,.001f)
        val title=ModelControlHover.Candidate(id,ModelControl.DRAG,0f)
        val buttons=ModelControlHover.Candidate(id,null,0f)
        fun sample(vararg candidates: ModelControlHover.Candidate)=listOf(ModelControlHover.Sample(id,0f,true,candidates.toList()))
        assertEquals(corner,hover.update(WorkspaceInputSource.POINTER,sample(corner)))
        assertEquals(title,hover.update(WorkspaceInputSource.POINTER,sample(corner,title)))
        repeat(8) {
            val owner=hover.update(WorkspaceInputSource.POINTER,sample(corner,buttons))
            assertNotNull("the button zone keeps an owner",owner)
            assertNull("buttons never become drag controls",owner?.control)
            assertEquals(title,hover.update(WorkspaceInputSource.POINTER,sample(corner,title)))
        }
        assertEquals(corner,hover.update(WorkspaceInputSource.POINTER,sample(corner)))
        assertNull(hover.update(WorkspaceInputSource.POINTER,emptyList()))
    }
    @Test fun overlappingCornersKeepTheWindowTheMouseWasOverBeforeEntering() {
        val hover = ModelControlHover()
        val first = WindowId("first")
        val second = WindowId("second")
        val firstCorner = ModelControlHover.Candidate(first, ModelControl.RESIZE_TOP_RIGHT, .01f)
        val secondCorner = ModelControlHover.Candidate(second, ModelControl.RESIZE_LEFT, .001f)
        val overlap = listOf(
            ModelControlHover.Sample(second, 0f, true, listOf(secondCorner)),
            ModelControlHover.Sample(first, 0f, true, listOf(firstCorner)),
        )
        for ((window, corner) in listOf(first to firstCorner, second to secondCorner)) {
            hover.update(WorkspaceInputSource.POINTER, listOf(ModelControlHover.Sample(window, 0f, true, emptyList())))
            assertEquals(corner, hover.update(WorkspaceInputSource.POINTER, overlap))
            assertEquals(corner, hover.selected)
        }
    }
}
