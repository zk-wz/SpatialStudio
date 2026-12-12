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

    @Test fun bothManagedLayoutsSelectTheSameLayeringTemplate() {
        assertEquals(setOf(ShellDesktopMode.TILED, ShellDesktopMode.CANOPY),
            ShellDesktopMode.entries.filter { it.usesLocalWindowLayers }.toSet())
    }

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

    @Test fun managedMembersAreMutuallyOpaqueAndYieldToFreeWindows() {
        val canopy=policy.copy(usesLocalWindowLayers=true, freeWindows=setOf("free"))
        assertFalse(canopy.canCast("a","b"));assertFalse(canopy.canCast("b","a"))
        assertFalse(canopy.canCast("a","free"));assertTrue(canopy.canCast("free","a"))
        assertTrue(canopy.freeWindowPrecedesMember("free","a"))
        assertFalse(canopy.freeWindowPrecedesMember("free","controls"))
        assertFalse(canopy.freeWindowPrecedesMember("a","free"))
        assertFalse(canopy.canCast("a","controls"));assertTrue(canopy.canCast("free","controls"))
        assertTrue(policy.canCast("a","b"))
        val priority=ModelFamilyPriority();listOf("a","b","controls","free").forEach(priority::promote)
        priority.setPinned("a",true)
        priority.setContainer(canopy)
        assertFalse(priority.isPinned("a"));assertFalse(priority.isPinned("b"))
        priority.promote("free");assertEquals("free",priority.snapshot().last())
        val version=priority.revision
        priority.setContainer(policy);assertTrue(priority.revision>version)
        assertTrue(priority.isPinned("a"))
    }

    @Test fun unpinnedFreeWindowsKeepPhysicalDrawOrderForTheFeatherAndPinnedFreeWindowsStayAboveMembers() {
        val managed=policy.copy(usesLocalWindowLayers=true, freeWindows=setOf("free"))
        val stack=ModelWindowStack()
        val member=ModelWindowStack.Window("a",false,4f)
        val behind=ModelWindowStack.Window("free",false,9f)
        assertEquals(listOf("free","a"),stack.desired(listOf(member,behind),container=managed))
        assertEquals(listOf("a","free"),stack.desired(listOf(member,behind.copy(pinned=true)),container=managed))
    }

    @Test fun snappedMembersShareOnlyTheirMainWindowsEffectivePinAndDoNotCastWithinTheGroup() {
        val group = ModelWindowGroup("main", setOf("main", "wing"), pinned = false)
        val local = ModelContainerPolicy(null, emptySet(), emptySet(), windowGroups = listOf(group))
        val priority = ModelFamilyPriority()
        listOf("main", "external", "wing").forEach(priority::promote)
        priority.setPinned("wing", true)
        priority.setContainer(local)

        assertFalse(local.canCast("main", "wing"))
        assertFalse(local.canCast("wing", "main"))
        assertTrue(local.canCast("wing", "external"))
        assertTrue(local.canCast("external", "main"))
        assertEquals(listOf("main", "wing", "external"), priority.snapshot())
        assertFalse(priority.isPinned("wing"))
        priority.setContainer(local.copy(windowGroups = listOf(group.copy(pinned = true))))
        assertTrue(priority.isPinned("main"))
        assertTrue(priority.isPinned("wing"))
        priority.setContainer(null)
        assertTrue(priority.isPinned("wing"))
        assertFalse(priority.isPinned("main"))
    }

    @Test fun canopyLocalPriorityReordersOnlyContiguousMemberRunsWithoutCrossingFreeWindows() {
        val canopy=policy.copy(usesLocalWindowLayers=true)
        val before=listOf<Any>("a","free","b","controls")
        assertEquals(before,canopy.arrange(before,listOf("b","a")))
        assertEquals(listOf("b","a","free","controls"),
            canopy.arrange(listOf("a","b","free","controls"),listOf("b","a")))
        val stack=ModelWindowStack()
        val windows=listOf(ModelWindowStack.Window("b",false,8f),ModelWindowStack.Window("a",false,10f),
            ModelWindowStack.Window("controls",false,9f),ModelWindowStack.Window("free",false,7f))
        val desired=stack.desired(windows,container=canopy)
        assertTrue(desired.indexOf("a")>desired.indexOf("b"))
        assertEquals("free",desired.last())
        stack.update(desired,emptySet(),0,canopy) {_,_->true}
        assertEquals(desired,stack.base);assertEquals(desired,stack.inputOrder)
    }

    @Test fun canopyControlsAndMembersCannotCrossTheOutsideWindowWhenLocallyReordered() {
        val canopy = policy.copy(usesLocalWindowLayers = true)
        val order = listOf<Any>("controls", "free", "a", "b")
        assertEquals(order, canopy.arrange(order))
        assertEquals(listOf("controls", "free", "b", "a"), canopy.arrange(order, listOf("b", "a")))
        val localOrder = listOf<Any>("a", "controls", "b", "free")
        assertEquals(listOf("a", "b", "controls", "free"), canopy.arrange(localOrder))
    }

    @Test fun expandedMenuYieldsToOutsideFocusWithoutClosing() {
        val closed = policy.copy(usesLocalWindowLayers = true, compactControls = "bar")
        val open = closed.copy(expandedMenu = "menu", expandedMenuFocused = true)
        val windows = listOf(
            ModelWindowStack.Window("a", false, 10f),
            ModelWindowStack.Window("controls", false, 9f),
            ModelWindowStack.Window("menu", false, 9f),
            ModelWindowStack.Window("free", false, 4f),
            ModelWindowStack.Window("pinned", true, 4f),
        )
        val stack = ModelWindowStack()
        val desired = stack.desired(windows, foreground = open.focusGroup(false), container = open)
        assertEquals("menu", desired.last())
        assertTrue(desired.indexOf("free") > desired.indexOf("controls"))
        assertEquals(true, open.controlHitPriority("menu", "free"))
        assertEquals(false, open.controlHitPriority("pinned", "menu"))
        assertNull(open.controlHitPriority("controls", "free"))
        val outsideFocused = open.copy(expandedMenuFocused = false)
        val priority = ModelFamilyPriority()
        windows.forEach { priority.promote(it.id) }
        priority.setContainer(open)
        priority.setForeground(open.focusGroup(true))
        assertEquals("menu", priority.snapshot().last())
        priority.setContainer(outsideFocused)
        priority.setForeground(outsideFocused.focusGroup(false))
        priority.promote("free")
        val outsideOrder = priority.snapshot()
        assertTrue(outsideOrder.indexOf("free") > outsideOrder.indexOf("menu"))
        assertTrue(outsideFocused.canCast("free", "menu"))
        assertNull(outsideFocused.controlHitPriority("menu", "free"))
        assertEquals(true, outsideFocused.controlHitPriority("menu", "a"))
        val ordinary = stack.desired(windows, foreground = outsideFocused.focusGroup(false),
            container = outsideFocused)
        assertTrue(ordinary.indexOf("free") > ordinary.indexOf("menu"))
        val afterClose = stack.desired(windows.filterNot { it.id == "menu" },
            foreground = closed.focusGroup(true), container = closed)
        assertEquals(desired.filterNot { it == "menu" }, afterClose)
    }

    @Test fun canopyMenuOwnsTheHitOverlapEvenWhenAFreeFamilySeparatesItFromAMember() {
        val canopy = policy.copy(usesLocalWindowLayers = true, compactControls = "bar")
        val order = listOf<Any>("controls", "free", "a")
        assertEquals(order, canopy.arrange(order))
        assertEquals(true, canopy.controlHitPriority("controls", "a"))
        assertEquals(false, canopy.controlHitPriority("a", "controls"))
        assertNull(canopy.controlHitPriority("free", "controls"))
        assertNull(canopy.controlHitPriority("controls", "free"))
        assertNull(canopy.controlHitPriority("a", "b"))
        assertNull(policy.controlHitPriority("controls", "a"))
    }

    @Test fun onlyTheCompactControlsSurfaceIsExcludedFromCastingOnCanopyMembers() {
        val canopy = policy.copy(usesLocalWindowLayers = true, compactControls = "bar")
        assertTrue(canopy.canCast("controls", "a"))
        assertEquals("bar", canopy.excludedCasterSurface("controls", "a"))
        assertTrue(canopy.controlsPrecedeMember("controls", "a"))
        assertFalse(canopy.canCast("a", "controls"))
        assertFalse(canopy.canCast("a", "b"))
        assertTrue(canopy.canCast("free", "controls"))
        assertTrue(canopy.canCast("controls", "free"))
        assertNull(canopy.excludedCasterSurface("controls", "free"))
        assertNull(canopy.excludedCasterSurface("free", "controls"))
        assertNull(policy.excludedCasterSurface("controls", "a"))
    }

    @Test fun clickingCanopyBDoesNotPromoteAAboveTheOutsideWindowC() {
        val canopy=policy.copy(usesLocalWindowLayers=true)
        val priority=ModelFamilyPriority()
        listOf("a","b","controls","c").forEach(priority::promote)
        priority.setContainer(canopy)
        assertTrue(canopy.focusGroup(true).isEmpty())
        assertEquals(policy.members+policy.controls,policy.focusGroup(true))
        priority.setForeground(canopy.focusGroup(true))
        priority.promote("b")
        val order=priority.snapshot()
        assertTrue(order.indexOf("a")<order.indexOf("c"))
        assertTrue(order.indexOf("b")>order.indexOf("c"))
        val stack=ModelWindowStack()
        val windows=order.map {ModelWindowStack.Window(it,false,9f)}
        val desired=stack.desired(windows,foreground=canopy.focusGroup(true),container=canopy)
        assertTrue(desired.indexOf("a")<desired.indexOf("c"))
        stack.update(desired,emptySet(),0,canopy) {_,_->true}
        assertEquals(desired,stack.inputOrder)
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
