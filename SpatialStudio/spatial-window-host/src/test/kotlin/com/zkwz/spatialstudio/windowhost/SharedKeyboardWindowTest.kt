package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test
import com.zkwz.spatialstudio.windowhost.SharedKeyboardWindowState.Effect.*
import com.zkwz.spatialstudio.windowhost.SharedKeyboardWindowState.Phase.OPENING
import com.zkwz.spatialstudio.windowhost.SharedKeyboardWindowState.Phase.CLOSING
import com.zkwz.spatialstudio.windowhost.SharedKeyboardWindowState.Phase.CLOSED

class SharedKeyboardWindowTest {
    @Test fun applicationKeyTargetDoesNotRequireATextEditorButLiteralStillDoes() {
        val routes=SharedKeyboardTargets();val commands=mutableListOf<String>();val literals=mutableListOf<String>()
        var valid=true
        val app=SharedKeyboardTarget(WindowId("browser"),{valid},{},{literals.add(it)},{},{},literalAvailable={false})
        routes.select(app)
        routes.withKeyTarget {commands.add(it.owner.raw)}
        routes.literal("not-a-command")
        assertEquals(listOf("browser"),commands);assertTrue(literals.isEmpty())
        valid=false
        routes.withKeyTarget {commands.add(it.owner.raw)}
        assertEquals(1,commands.size)
    }
    @Test fun aCommandBatchKeepsItsReceiverAcrossAConcurrentTargetSelection() {
        val routes=SharedKeyboardTargets();val delivered=mutableListOf<String>()
        fun app(id: String)=SharedKeyboardTarget(WindowId(id),{true},{},{},{},{})
        val a=app("a");val b=app("b")
        routes.select(a)
        routes.withKeyTarget {receiver ->
            delivered.add(receiver.owner.raw)
            routes.select(b)
            delivered.add(receiver.owner.raw)
        }
        routes.withKeyTarget {delivered.add(it.owner.raw)}
        assertEquals(listOf("a","a","b"),delivered)
    }
    @Test fun sourceEditorLeaseSurvivesKeyboardCloseUntilActualDetach() {
        val state=SharedKeyboardWindowState()
        assertFalse(state.retainsEditor)
        state.show();assertTrue(state.retainsEditor)
        val generation=state.generation
        state.attached(generation)
        state.hide();assertFalse(state.requested);assertTrue(state.retainsEditor)
        state.stopped(generation);assertTrue(state.retainsEditor)
        state.detached(generation);assertFalse(state.retainsEditor)
        state.show();val next=state.generation
        state.detached(generation);assertTrue(state.retainsEditor)
        state.failed(OPEN);assertFalse(state.retainsEditor)
        assertTrue(next>generation)
    }
    @Test fun repeatedRequestsShareOneOpeningAndOneOpenWindow() {
        val state=SharedKeyboardWindowState()
        assertEquals(OPEN,state.show());val generation=state.generation
        assertEquals(NONE,state.show());assertFalse(state.expanded)
        assertEquals(NONE,state.attached(generation));assertTrue(state.expanded)
        assertEquals(NONE,state.show());assertEquals(generation,state.generation)
    }
    @Test fun revealingAnExistingHiddenWindowKeepsItsGenerationAndDoesNotCreateAnother() {
        val state=SharedKeyboardWindowState();state.show();val generation=state.generation;state.attached(generation)
        state.stopped(generation);assertFalse(state.expanded)
        assertEquals(REVEAL,state.show());assertEquals(NONE,state.show());assertEquals(generation,state.generation)
        state.attached(generation);assertTrue(state.expanded)
    }
    @Test fun closeDuringOpeningWaitsForTheActualWindowBeforeClosingIt() {
        val state=SharedKeyboardWindowState();state.show()
        assertEquals(NONE,state.hide());assertEquals(OPENING,state.phase)
        assertEquals(CLOSE,state.attached(state.generation));assertEquals(CLOSING,state.phase)
        assertEquals(NONE,state.detached(state.generation));assertEquals(CLOSED,state.phase)
    }
    @Test fun reopenDuringCloseWaitsForDetachAndIgnoresOldCallbacks() {
        val state=SharedKeyboardWindowState();state.show();val old=state.generation;state.attached(old)
        assertEquals(CLOSE,state.hide());assertEquals(NONE,state.show());assertEquals(CLOSING,state.phase)
        assertEquals(OPEN,state.detached(old));val next=state.generation
        assertTrue(next>old);assertEquals(OPENING,state.phase)
        assertEquals(NONE,state.detached(old));assertEquals(OPENING,state.phase)
        state.attached(next);assertTrue(state.expanded)
    }
    @Test fun systemCloseDoesNotAutomaticallyReopenAndRecreationDoesNotCreateAnotherContainer() {
        val state=SharedKeyboardWindowState();state.show();val generation=state.generation;state.attached(generation)
        assertEquals(NONE,state.detached(generation,true));assertEquals(OPENING,state.phase)
        assertEquals(generation,state.generation);state.attached(generation)
        assertEquals(NONE,state.detached(generation));assertEquals(CLOSED,state.phase);assertFalse(state.requested)
    }
    @Test fun retiringAnEditorReceivesTheReplacementOwnerEvenWithinTheSameWindow() {
        val routes=SharedKeyboardTargets();val owner=WindowId("same-window")
        val replacements=mutableListOf<WindowId?>()
        val guest=SharedKeyboardTarget(owner,{true},{},{},{},{replacements.add(it)})
        val host=SharedKeyboardTarget(owner,{true},{},{},{},{replacements.add(it)})
        routes.select(guest);routes.select(host)
        assertEquals(listOf(owner),replacements);assertSame(host,routes.current)
        routes.forget(guest);assertSame(host,routes.current)
        routes.forget(host);assertEquals(listOf(owner,null),replacements)
    }
    @Test fun inputFollowsTheNewEditorAndOldLeaseDisposalCannotClearIt() {
        val routes=SharedKeyboardTargets();val received=mutableListOf<String>();val released=mutableListOf<String>()
        fun target(id: String,available: ()->Boolean={true})=SharedKeyboardTarget(WindowId(id),available,{},
            {received.add(id+":"+it)}, {}, {released.add(id)})
        val a=target("a");val b=target("b")
        routes.select(a);routes.literal("first")
        routes.select(b);routes.forget(a);routes.literal("second")
        assertEquals(listOf("a:first","b:second"),received);assertEquals(listOf("a"),released)
        routes.focusWindow(WindowId("no-editor"));routes.literal("ignored")
        assertNull(routes.current);assertEquals(2,received.size)
        routes.select(target("retired",{false}));routes.literal("ignored")
        assertEquals(2,received.size)
    }
}
