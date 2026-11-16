package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Compile-only specifications: no runtime or GPU tests are authorized in this session. */
class ModelContainerPolicyTest {
    private val policy=ModelContainerPolicy("controls",setOf("a","b"),emptySet())
    private fun permutations(values: List<Any>): List<List<Any>> = if(values.isEmpty()) listOf(emptyList())
        else values.flatMap {head ->permutations(values-head).map {listOf(head)+it}}

    @Test fun controlsAlwaysFollowMembersWhileKeepingTheirOriginalRelationToEveryFreeWindow() {
        for(order in permutations(listOf("a","b","controls","free","pin"))) {
            val arranged=policy.arrange(order)
            for(member in policy.members)assertTrue(arranged.indexOf(member)<arranged.indexOf("controls"))
            for(free in listOf("free","pin"))assertEquals(order.indexOf(free)>order.indexOf("controls"),
                arranged.indexOf(free)>arranged.indexOf("controls"))
            assertEquals(arranged,policy.arrange(arranged))
        }
    }

    @Test fun drawOrderAndInputPriorityProtectOnlyTheContainerControlsAndKeepRealPins() {
        val priority=ModelFamilyPriority()
        listOf("a","controls","free","b").forEach(priority::promote)
        priority.setContainer(policy)
        priority.promote("free")
        assertEquals("free",priority.snapshot().last())
        assertTrue(priority.snapshot().indexOf("controls")>priority.snapshot().indexOf("b"))
        priority.setPinned("free",true)
        assertTrue(priority.isPinned("free"))
        assertFalse(priority.isPinned("controls"))
        val stack=ModelWindowStack()
        val windows=listOf(ModelWindowStack.Window("controls",false,9f),ModelWindowStack.Window("a",false,8f),
            ModelWindowStack.Window("b",false,8.5f),ModelWindowStack.Window("free",true,7f))
        val desired=stack.desired(windows,container=policy)
        stack.update(desired,setOf("free"),0,policy) {_,_->true}
        assertTrue(stack.base.indexOf("controls")>stack.base.indexOf("a"))
        assertEquals("free",stack.base.last())
        assertEquals(stack.base,stack.inputOrder)
        for(step in 1..50) {
            val foreground=if(step<25)setOf<Any>("a","b","controls") else emptySet()
            val next=stack.desired(windows,foreground=foreground,container=policy)
            stack.update(next,setOf("free"),step*20_000_000L,policy) {_,_->true}
            assertEquals(stack.base,policy.arrange(stack.base))
            assertEquals(stack.inputOrder,policy.arrange(stack.inputOrder))
        }
    }

    @Test fun departingAndEnteringFamiliesStopCastingAgainstAllOtherFamiliesButFreeWindowsStillCast() {
        val changing=policy.copy(inactiveCasters=setOf("a"))
        assertFalse(changing.canCast("a","free"))
        assertFalse(changing.canCast("a","controls"))
        assertFalse(changing.canCast("b","controls"))
        assertTrue(changing.canCast("b","free"))
        assertTrue(changing.canCast("free","controls"))
        assertTrue(changing.canCast("controls","a"))
        assertTrue(changing.copy(inactiveCasters=emptySet()).canCast("a","free"))
        assertTrue(changing.copy(members=setOf("b"),inactiveCasters=emptySet()).canCast("a","controls"))
    }

    @Test fun aCastEligibilityChangeInvalidatesThePriorityVersionHeldByAnAsyncEvaluation() {
        val priority=ModelFamilyPriority()
        priority.setContainer(policy)
        val captured=priority.revision
        assertTrue(priority.setContainer(policy.copy(inactiveCasters=setOf("a"))))
        assertTrue(priority.revision>captured)
        assertFalse(priority.setContainer(policy.copy(inactiveCasters=setOf("a"))))
    }

    @Test fun enteringWaitsForTheExactSharedEndpointAndAnOutgoingTargetStopsImmediately() {
        val id=WindowId("incoming")
        val visible=plannedWindow(id,ShellPose(Vector3.ZERO))
        for(alpha in listOf(0f,.2f,.75f,.999f))assertFalse(shellManagedCasterReady(visible,alpha))
        assertTrue(shellManagedCasterReady(visible,1f))
        assertFalse(shellManagedCasterReady(visible.copy(pose=null,interactive=false),1f))
        val track=ShellTrackMember(id,0,ShellRect(0.0,0.0,1.12,.88),0.0,0.0,0f,0f,1f,startVisibility=.37f)
        assertEquals(1f,track.presentedAlpha(1f),0f)
        assertFalse(shellManagedCasterReady(visible,track.presentedAlpha(.999f)))
        assertTrue(shellManagedCasterReady(visible,track.presentedAlpha(1f)))
    }
}
