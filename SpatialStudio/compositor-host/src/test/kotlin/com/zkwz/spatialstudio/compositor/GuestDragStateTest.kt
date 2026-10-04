package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.windowhost.GuestDragRequest
import org.junit.Assert.*
import org.junit.Test

class GuestDragStateTest {
    @Test fun androidCaptureAndFocusLossRetainTheSourceButtonOwnerUntilNativeFinishes() {
        val state = GuestDragState()
        val buttons = PointerButtonOwnership()
        buttons.route("source", 272, true)
        assertTrue(state.begin(GuestDragRequest("first", "source", 272)))
        // Both ACTION_CANCEL and ordinary source focus cleanup use this lease.
        repeat(2) {
            if (!state.protectsButtons("source")) buttons.releaseWindow("source")
        }
        assertTrue(buttons.owns("source", 272))
        state.setTarget("first", "target")
        assertTrue(state.usesWindow("target"))
        assertFalse(state.usesWindow("unrelated"))
        assertTrue(state.claimTerminal("first"))
        assertFalse(state.claimTerminal("first")) // late ENDED cannot replace DROP
        assertNotNull(state.finish("first"))
        buttons.clear()
        assertFalse(state.protectsButtons("source"))
        assertFalse(buttons.owns("source", 272))
    }

    @Test fun staleEndAndStaleMotionCannotCancelOrRetargetANewDrag() {
        val state = GuestDragState()
        assertTrue(state.begin(GuestDragRequest("old", "A", 272)))
        state.claimTerminal("old")
        state.finish("old")
        assertTrue(state.begin(GuestDragRequest("new", "B", 272)))
        state.setTarget("new", "C")
        assertNull(state.finish("old"))
        assertFalse(state.claimTerminal("old"))
        state.setTarget("old", "D")
        assertTrue(state.matches("new"))
        assertTrue(state.usesWindow("C"))
        assertFalse(state.usesWindow("D"))
    }

    @Test fun leaveAndCancellationEndOnceWithoutAuthorizingAnotherClientToken() {
        val state = GuestDragState()
        assertTrue(state.begin(GuestDragRequest("token", "A", 272)))
        assertFalse(state.begin(GuestDragRequest("foreign", "B", 272)))
        assertFalse(state.matches("foreign"))
        state.setTarget("token", "B")
        state.setTarget("token", null)
        assertFalse(state.usesWindow("B"))
        assertTrue(state.claimTerminal("token"))
        assertFalse(state.matches("token"))
        assertFalse(state.claimTerminal("token"))
        assertNotNull(state.finish("token"))
        assertNull(state.finish("token"))
        assertNull(state.current())
    }
}
