package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellCanopyBoundsTest {
    private val id=WindowId("bounded-window")

    @Test fun movingPastAnyEdgeStopsTheWholeFootprintWithoutChangingItsSpansOrPixels() {
        val fact=desktopFact(id,width=445,height=317)
        val member=ShellCanopyMember(id,-7.0,-5.0,14.0,10.0)
        val source=ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,
            topology=ShellDesktopTopology(canopy=listOf(member)))
        for((x,y) in listOf(-100 to -100,100 to 100,-100 to 100,100 to -100)) {
            val target=source.withTopology(canopy=listOf(member.copy(x=x.toDouble(),y=y.toDouble())))
            val result=ShellCanopyLayout().plan(ShellLayoutInput(source,target,0,mapOf(id to fact),
                ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success
            val actual=result.plan.topology.canopy.single()
            assertTrue(ShellCanopyBounds.contains(actual))
            assertEquals(14.0,actual.width,0.0);assertEquals(10.0,actual.height,0.0)
            assertEquals(ShellContentSize(445,317),result.plan.windows.getValue(id).size)
        }
    }

    @Test fun referenceOriginsSnapToGridLinesAndPixelSizesRemainIndependentAtAllEdges() {
        val fact=desktopFact(id,width=445,height=317)
        val original=ShellCanopyMember(id,-7.0,-5.0,14.0,10.0)
        val source=ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,topology=ShellDesktopTopology(canopy=listOf(original)))
        for((x,y) in listOf(-6.51 to -4.51,-6.49 to -4.49,100.25 to 100.25,-100.25 to -100.25)) {
            val target=source.withTopology(canopy=listOf(original.copy(x=x,y=y)))
            val result=ShellCanopyLayout().plan(ShellLayoutInput(source,target,0,mapOf(id to fact),
                ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success
            val member=result.plan.topology.canopy.single()
            assertEquals(member.x,kotlin.math.round(member.x),0.0)
            assertEquals(member.y,kotlin.math.round(member.y),0.0)
            assertEquals(14.0,member.width,0.0);assertEquals(10.0,member.height,0.0)
            assertEquals(ShellContentSize(445,317),result.plan.windows.getValue(id).size)
            assertTrue(ShellCanopyBounds.contains(member))
        }
        assertEquals(-7.0,ShellCanopyBounds.confine(original.copy(x=-6.51))!!.x,0.0)
        assertEquals(-6.0,ShellCanopyBounds.confine(original.copy(x=-6.49))!!.x,0.0)
        // Previously remembered fractional spans also resolve to the same integer reference grid.
        val restored=ShellCanopyBounds.confine(original.copy(x=100.0,width=13.90625,height=9.90625))!!
        assertEquals(24.0,restored.x,0.0);assertEquals(14.0,restored.width,0.0);assertEquals(10.0,restored.height,0.0)
    }

    @Test fun oversizedResizeClipsToEachBoundaryAndRetainsTheOppositeCorner() {
        val member=ShellCanopyMember(id,-7.0,-5.0,14.0,10.0)
        for(dx in listOf(-1,1))for(dy in listOf(-1,1)) {
            val resized=ShellCanopyLayout.resizeFromCorner(member,dx,dy,200.0,100.0)
            assertTrue(ShellCanopyBounds.contains(resized))
            assertEquals(if(dx<0)member.x+member.width else member.x,
                if(dx<0)resized.x+resized.width else resized.x,0.0)
            assertEquals(if(dy<0)member.y+member.height else member.y,
                if(dy<0)resized.y+resized.height else resized.y,0.0)
            assertEquals((if(dx<0)ShellCanopyBounds.LEFT else ShellCanopyBounds.RIGHT).toDouble(),
                if(dx<0)resized.x else resized.x+resized.width,1e-10)
            assertEquals((if(dy<0)ShellCanopyBounds.BOTTOM else ShellCanopyBounds.TOP).toDouble(),
                if(dy<0)resized.y else resized.y+resized.height,1e-10)
        }
    }

    @Test fun automaticPlacementIsFiniteAndRejectsOversizedOrFullContainerAdds() {
        val ordinary=ShellCanopyMember(id,-7.0,-5.0,14.0,10.0)
        val full=ShellCanopyMember(WindowId("full"),-38.0,-13.0,76.0,32.0)
        assertNull(ShellCanopyLayout.place(ordinary,listOf(full)))
        assertNull(ShellCanopyLayout.place(ordinary.copy(width=77.0),emptyList()))
        assertNull(ShellCanopyLayout.place(ordinary.copy(height=33.0),emptyList()))
        val occupied=mutableListOf<ShellCanopyMember>()
        for(index in 0 until 30) {
            val next=ShellCanopyLayout.place(ordinary.copy(id=WindowId("add-$index")),occupied)?:break
            assertTrue(ShellCanopyBounds.contains(next))
            assertTrue(occupied.none {other ->next.x<other.x+other.width+1 && next.x+next.width+1>other.x &&
                next.y<other.y+other.height+1 && next.y+next.height+1>other.y})
            occupied+=next
        }
        assertTrue(occupied.isNotEmpty())
        assertTrue(occupied.size<30)
        assertNull(ShellCanopyLayout.place(ordinary,occupied))
    }

    @Test fun impossibleApplicationMinimumIsNotShrunkToFitTheContainer() {
        val fact=desktopFact(id,width=3000,height=200,minWidth=3000,maxWidth=3000)
        val source=ShellDesktopSnapshot()
        val target=ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY,
            topology=ShellDesktopTopology(canopy=listOf(ShellCanopyMember(id,-7.0,-5.0,14.0,10.0))))
        val result=ShellCanopyLayout().plan(ShellLayoutInput(source,target,0,mapOf(id to fact),
            ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Rejected
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT,result.reason)
        assertEquals(listOf(id),result.windows)
    }
}
