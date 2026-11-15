package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Pointer ownership regressions; compile these specifications without executing device input. */
class ModelControlHoverTest {
    @Test fun movingFromGridAcrossTitleAndButtonsKeepsChromeUntilThePointerLeaves() {
        val hover=ModelControlHover()
        val id=WindowId("chrome-grid")
        val grid=ModelControlHover.Candidate(id,ModelControl.MOVE_BOTTOM,.001f)
        val title=ModelControlHover.Candidate(id,ModelControl.DRAG,0f)
        val buttons=ModelControlHover.Candidate(id,null,0f)
        fun sample(vararg candidates: ModelControlHover.Candidate)=listOf(ModelControlHover.Sample(id,0f,true,candidates.toList()))
        assertEquals(grid,hover.update(WorkspaceInputSource.POINTER,sample(grid)))
        assertEquals(title,hover.update(WorkspaceInputSource.POINTER,sample(grid,title)))
        repeat(8) {
            val owner=hover.update(WorkspaceInputSource.POINTER,sample(grid,buttons))
            assertNotNull("the button zone keeps an owner",owner)
            assertNull("buttons never become drag controls",owner?.control)
            assertEquals(title,hover.update(WorkspaceInputSource.POINTER,sample(grid,title)))
        }
        assertEquals(grid,hover.update(WorkspaceInputSource.POINTER,sample(grid)))
        assertNull(hover.update(WorkspaceInputSource.POINTER,emptyList()))
    }
}
