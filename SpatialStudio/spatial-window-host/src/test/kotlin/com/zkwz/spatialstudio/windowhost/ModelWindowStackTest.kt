package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import org.junit.Assert.*
import org.junit.Test

class ModelWindowStackTest {
    private fun window(id: String,pin: Boolean,distance: Float,depth: Float=distance)=ModelWindowStack.Window(id,pin,distance,depth)
    private val pins=setOf<Any>("P")
    private val ordinary=listOf<Any>("N","P")
    private val exception=listOf<Any>("P","N")

    @Test fun focusedContainerMembersFormOneForegroundBandWithoutChangingPins() {
        val stack=ModelWindowStack()
        val windows=listOf(window("managed-left",false,9f),window("managed-right",false,10f),
            window("free",false,2f),window("pin",true,3f))
        val group=setOf<Any>("managed-left","managed-right")
        val focused=stack.desired(windows,foreground=group)
        assertEquals(group,focused.takeLast(2).toSet())
        assertTrue(focused.indexOf("free")<focused.indexOf("managed-left"))
        assertEquals("pin",stack.desired(windows).last())
    }

    @Test fun theRegionHasNoPermanentFrontSlotAfterItsGroupLosesFocus() {
        val stack=ModelWindowStack()
        val group=setOf<Any>("member","region")
        val windows=listOf(window("member",false,9f),window("region",false,9f),window("free",false,9f))
        assertEquals(listOf("free","member","region"),stack.desired(windows,foreground=group))
        // At equal depth the new free focus wins; at a nearer depth it keeps normal physical order.
        val released=stack.desired(windows)
        stack.update(released,emptySet(),0) {_,_->true}
        assertEquals(listOf("member","region","free"),stack.base)
        assertEquals(stack.base,stack.inputOrder)
        assertEquals("free",stack.desired(listOf(window("free",false,8f),
            window("region",false,9f),window("member",false,9f))).last())
        assertEquals("pin",stack.desired(windows+window("pin",true,9f)).last())
    }

    @Test fun anActiveLandingOutlineStaysAboveTheContainerAndLosesTheOverrideWhenInactive() {
        val stack=ModelWindowStack()
        val windows=listOf(window("ghost",false,10f),window("member",false,9f),
            window("region",false,9f),window("pin",true,8f))
        val group=setOf<Any>("member","region")
        assertEquals("ghost",stack.desired(windows,foreground=group,feedback=setOf("ghost")).last())
        assertEquals("region",stack.desired(windows,foreground=group).last())
        assertEquals("pin",stack.desired(windows).last())
    }

    @Test fun transparentCoverDrawsAfterItsOwnPaperButStaysInsideTheSpatialFamilySlot() {
        val radius = 5f
        val span = .8f
        val slot = ModelWindowLayers.depth(4, 1f, radius, span)
        val nextSlot = ModelWindowLayers.depth(4, 2f, radius, span)
        // The animated paper and plastic share the same skin origin. Even at the maximum
        // separation of the registered leaf origins, the cover retains its local blend order.
        val paper = ModelWindowLayers.spatialLeafDepth(slot, -radius, radius, false)
        val cover = ModelWindowLayers.spatialLeafDepth(slot, radius, radius, true)
        assertTrue(cover < paper)
        assertTrue(ModelWindowLayers.spatialLeafDepth(slot,-radius,radius,true) > nextSlot + radius)
        assertEquals(slot,ModelWindowLayers.spatialLeafDepth(slot,0f,radius,false),0f)
    }

    @Test fun overlappingObjectsWithoutClearanceStayBehindWindowsInDepthOrder() {
        val windows=listOf(window("near",false,1f),window("far",false,4f),window("pin",true,7f)).associateBy { it.id }
        val order=listOf<Any>("background","far","near","pin","feedback")
        val objects=mapOf<Any,Float>("distant" to 5f,"table" to 2f,"clock" to .6f).mapValues {
            ModelObjectLayer(it.value,emptySet(),setOf("far","near"))
        }
        val mixed=ModelWindowLayers.layeredSpatialOrder(order,windows,objects,emptyMap(),setOf("feedback")).groups
        assertEquals(listOf("background","distant","table","clock","far","near","pin","feedback"),mixed)
        assertEquals(order,mixed.filter { it in order })
    }

    @Test fun anObjectCanCrossOnlyClearedPanels() {
        val windows=listOf(window("window",false,2f),window("pin",true,7f)).associateBy { it.id }
        val order=listOf<Any>("window","pin")
        val front=mapOf<Any,ModelObjectLayer>("object" to ModelObjectLayer(.5f,setOf("window"),setOf("pin")))
        val placed=ModelWindowLayers.layeredSpatialOrder(order,windows,front,emptyMap(),emptySet())
        assertEquals(listOf("window","object","pin"),placed.groups)
        assertEquals(setOf("window"),placed.depthReaders)
        assertEquals(listOf("pin","window","object"),ModelWindowLayers.layeredSpatialOrder(
            listOf("pin","window"),windows,front.mapValues {it.value.copy(behind=emptySet())},emptyMap(),emptySet()).groups)
        val intersects=mapOf<Any,ModelObjectLayer>("object" to ModelObjectLayer(.5f,emptySet(),setOf("window")))
        assertEquals(listOf("object","window","toolbar","pin"),
            ModelWindowLayers.layeredSpatialOrder(order,windows,intersects,mapOf("toolbar" to 1f),emptySet()).groups)
        val overToolbar=intersects.mapValues {it.value.copy(inFrontOf=setOf("toolbar"),reachesInFrontOf=setOf("toolbar"))}
        assertEquals(listOf("toolbar","object","window","pin"),
            ModelWindowLayers.layeredSpatialOrder(order,windows,overToolbar,mapOf("toolbar" to 3f),emptySet()).groups)
    }

    @Test fun orderingConflictKeepsTheIntersectingPanelInFront() {
        val order=listOf("far","near","feedback")
        val windows=listOf(window("far",false,3f),window("near",false,2f)).associateBy { it.id }
        val objects=mapOf<Any,ModelObjectLayer>("table" to ModelObjectLayer(1.5f,setOf("near"),setOf("far")),
            "clock" to ModelObjectLayer(1f,setOf("far","near"),emptySet()))
        val resolved=ModelWindowLayers.layeredSpatialOrder(order,windows,objects,emptyMap(),setOf("feedback"))
        assertEquals(listOf("table","far","clock","near","feedback"),resolved.groups)
        assertEquals(setOf("far"),resolved.depthReaders)
    }

    @Test fun depthReadRespectsObjectsThatMustLetThePanelDrawIntact() {
        val order=listOf("far","near")
        val windows=listOf(window("far",false,3f),window("near",false,2f)).associateBy { it.id }
        val foreground=ModelObjectLayer(.7f,setOf("far","near"),emptySet())
        val behind=ModelObjectLayer(4f,emptySet(),setOf("far","near"),emptySet())
        val unobstructed=ModelWindowLayers.layeredSpatialOrder(order,windows,mapOf("front" to foreground,"behind" to behind),emptyMap(),emptySet())
        assertEquals(setOf("far","near"),unobstructed.depthReaders)
        assertEquals(listOf("behind","far","near","front"),unobstructed.groups)
        val crossing=ModelObjectLayer(2.5f,setOf("far"),setOf("near"),setOf("far","near"))
        val conflict=ModelWindowLayers.layeredSpatialOrder(order,windows,mapOf("front" to foreground,"crossing" to crossing),emptyMap(),emptySet())
        assertEquals(setOf("far"),conflict.depthReaders)
        assertEquals(listOf("far","crossing","front","near"),conflict.groups)
    }

    @Test fun aRotatedObjectHasToClearTheWholePanelPlane() {
        val panel=ModelObjectPanel(Vector3.ZERO,Vector3(1f,0f,0f),Vector3(0f,1f,0f),Vector3(0f,0f,3f))
        val half=Vector3(.5f,.3f,.1f)
        val turned=Quat(Vector3(0f,1f,0f),kotlin.math.PI.toFloat()/2f)
        val front=ModelObjectBounds(ShellPose(Vector3(0f,0f,.4f)),half)
        val crosses=ModelObjectBounds(ShellPose(Vector3(0f,0f,.4f),turned),half)
        val toTheSide=ModelObjectBounds(ShellPose(Vector3(4f,0f,.4f)),half)
        val behind=ModelObjectBounds(ShellPose(Vector3(0f,0f,-.4f)),half)
        assertEquals(.3f,checkNotNull(panel.overlap(front)).farthest,.00001f)
        assertEquals(-.1f,checkNotNull(panel.overlap(crosses)).farthest,.00001f)
        assertEquals(.9f,checkNotNull(panel.overlap(crosses)).nearest,.00001f)
        assertEquals(-.3f,checkNotNull(panel.overlap(behind)).nearest,.00001f)
        assertNull(panel.overlap(toTheSide))
    }

    @Test fun objectClearanceHasAHysteresisBandOnTheViewerSide() {
        assertTrue(modelObjectClearsPanel(.03f,false))
        assertFalse(modelObjectClearsPanel(.02f,false))
        assertTrue(modelObjectClearsPanel(.02f,true))
        assertFalse(modelObjectClearsPanel(0f,true))
    }

    @Test fun ordinaryLayersFollowCurrentDepthAndTieOrderWithoutMutatingTheInput() {
        val stack=ModelWindowStack()
        val a=window("a",false,1f,2f)
        val b=window("b",false,3f,2f)
        val c=window("c",false,4f,Float.NaN)
        val initial=listOf(c,b,a)
        val order=stack.desired(initial)
        stack.update(order,emptySet(),0) {_,_->false}
        assertEquals(listOf("b","a","c"),stack.inputOrder)
        assertEquals(listOf("a","b","c"),stack.desired(listOf(c,a,b)))
        assertEquals(listOf("c","b","a"),stack.desired(listOf(c.copy(sortDepth=5f),b,a)))
        assertEquals(listOf("c","b","a"),initial.map {it.id})
        assertEquals(listOf("b","a","c"),stack.inputOrder)
    }

    @Test fun defaultPinWinsForSimilarDistancesEvenWhenNormalIsFocusedAndCloser() {
        for(distance in listOf(2.95f,2.8f,2.4f)) {
            assertEquals(ordinary,ModelWindowStack().desired(listOf(window("P",true,3f),window("N",false,distance))))
        }
    }
    @Test fun exceptionNeedsBothAbsoluteAndRelativeDistanceDifferences() {
        val stack=ModelWindowStack()
        assertEquals(ordinary,stack.desired(listOf(window("N",false,4.1f),window("P",true,5f))))
        assertEquals(ordinary,stack.desired(listOf(window("N",false,.5f),window("P",true,1f))))
        assertEquals(exception,stack.desired(listOf(window("N",false,1.1f),window("P",true,2f))))
    }
    @Test fun hysteresisPreventsRepeatedCrossingAroundTheEntryBoundary() {
        val stack=ModelWindowStack()
        fun desired(d: Float)=stack.desired(listOf(window("N",false,d),window("P",true,2f)))
        assertEquals(exception,desired(1.1f))
        assertEquals(exception,desired(1.35f))
        assertEquals(ordinary,desired(1.42f))
        assertEquals(ordinary,desired(1.3f))
    }
    @Test fun invalidDistancesNeverGrantAnException() {
        for(distance in listOf(Float.NaN,Float.POSITIVE_INFINITY,0f,-1f)) {
            assertEquals(ordinary,ModelWindowStack().desired(listOf(window("N",false,distance),window("P",true,3f))))
        }
    }
    @Test fun ordinaryWindowsRetainPhysicalDepthAndPinsRetainTheirFocusOrder() {
        val stack=ModelWindowStack()
        assertEquals(listOf("far","near","A","B"),stack.desired(listOf(
            window("near",false,2.5f),window("far",false,3f),window("A",true,3f),window("B",true,2.8f))))
    }
    @Test fun anExceptionCannotJumpOverAnUnqualifiedPinAndCreateAnOrderCycle() {
        val stack=ModelWindowStack()
        assertEquals(listOf("N","near","far"),stack.desired(listOf(
            window("N",false,1.1f),window("near",true,1.4f),window("far",true,4f))))
        assertEquals(listOf("far","N","near"),stack.desired(listOf(
            window("N",false,.5f),window("far",true,3f),window("near",true,1f))))
    }
    @Test fun liveBaseStaysOpaqueAndOrderedUntilTheForegroundFinishesItsFade() {
        val stack=ModelWindowStack()
        stack.update(ordinary,pins,0) {_,_->true}
        stack.update(exception,pins,1) {_,_->true}
        assertEquals(ordinary,stack.base);assertEquals("N",stack.incoming);assertEquals(0f,stack.blend,0f)
        stack.update(exception,pins,160_000_001) {_,_->true}
        assertEquals(ordinary,stack.base);assertEquals(.5f,stack.blend,.0001f);assertEquals(exception,stack.inputOrder)
        stack.update(exception,pins,320_000_001) {_,_->true}
        assertEquals(exception,stack.base);assertNull(stack.incoming)
    }
    @Test fun returningBehindThePinAlsoUsesAnIncomingForegroundFade() {
        val stack=ModelWindowStack()
        stack.update(exception,pins,0) {_,_->true}
        stack.update(ordinary,pins,1) {_,_->true}
        assertEquals("P",stack.incoming);assertEquals(exception,stack.base)
        stack.update(ordinary,pins,320_000_001) {_,_->true}
        assertEquals(ordinary,stack.base);assertNull(stack.incoming)
    }
    @Test fun unpinningKeepsTheOldPinProtectedUntilTheReplacementForegroundFadesIn() {
        val stack=ModelWindowStack()
        stack.update(ordinary,pins,0) {_,_->true}
        stack.update(exception,emptySet(),1) {_,_->true}
        assertEquals("N",stack.incoming);assertEquals(ordinary,stack.base)
        stack.update(exception,emptySet(),320_000_001) {_,_->true}
        assertEquals(exception,stack.base);assertNull(stack.incoming)
    }
    @Test fun pinChangesWithoutReorderingStillProtectTheNextCrossing() {
        val stack=ModelWindowStack()
        stack.update(ordinary,emptySet(),0) {_,_->true}
        stack.update(ordinary,pins,1) {_,_->true}
        stack.update(exception,emptySet(),2) {_,_->true}
        assertEquals("N",stack.incoming)
        assertEquals(ordinary,stack.inputOrder)
    }
    @Test fun reversingDuringAFadeContinuesFromTheCurrentContribution() {
        val stack=ModelWindowStack()
        stack.update(ordinary,pins,0) {_,_->true};stack.update(exception,pins,1) {_,_->true}
        stack.update(exception,pins,160_000_001) {_,_->true}
        val middle=stack.blend
        stack.update(ordinary,pins,160_000_001) {_,_->true}
        assertEquals(middle,stack.blend,0f)
        stack.update(ordinary,pins,240_000_001) {_,_->true}
        assertTrue(stack.blend<middle);assertEquals(ordinary,stack.base)
        stack.update(ordinary,pins,320_000_001) {_,_->true}
        assertNull(stack.incoming);assertEquals(ordinary,stack.base)
    }
    @Test fun hiddenOrClosedIncomingWindowsDropTheirVisualTransition() {
        val stack=ModelWindowStack()
        stack.update(ordinary,pins,0) {_,_->true};stack.update(exception,pins,1) {_,_->true}
        stack.update(listOf("P"),pins,100_000_000) {_,_->true}
        assertNull(stack.incoming);assertEquals(listOf("P"),stack.inputOrder)
        stack.reset();assertTrue(stack.base.isEmpty())
        stack.update(ordinary,pins,0) {_,_->true};stack.update(exception,pins,1) {_,_->true}
        stack.update(listOf("N"),emptySet(),100_000_000) {_,_->true}
        assertNull(stack.incoming);assertEquals(listOf("N"),stack.inputOrder)
    }
    @Test fun nonIntersectingWindowsNeedNoOpacityTransition() {
        val stack=ModelWindowStack()
        stack.update(ordinary,pins,0) {_,_->false};stack.update(exception,pins,1) {_,_->false}
        assertEquals(exception,stack.base);assertNull(stack.incoming)
    }
    @Test fun aWindowGroupCrossesOtherWindowsAsOnePinnedBlock() {
        val stack = ModelWindowStack()
        val members = setOf<Any>("main", "wing")
        val back = listOf<Any>("main", "wing", "free")
        val front = listOf<Any>("free", "main", "wing")
        val policy = ModelContainerPolicy(null, emptySet(), emptySet(),
            windowGroups = listOf(ModelWindowGroup("main", members, pinned = true)))

        stack.update(back, emptySet(), 0L, policy) { _, _ -> true }
        stack.update(front, members, 1L, policy) { _, _ -> true }
        assertEquals(members, stack.incomingFamilies)
        assertEquals(back, stack.inputOrder)
        stack.update(front, members, 160_000_001L, policy) { _, _ -> true }
        assertEquals(front, stack.inputOrder)
        stack.update(front, members, 320_000_001L, policy) { _, _ -> true }
        assertEquals(front, stack.base)
        assertTrue(stack.incomingFamilies.isEmpty())
    }

    @Test fun familySlotsAndHalfSlotOverlaysSurviveOppositeHeadAxesAndQuantizationMargin() {
        val sampled=Vector3(0f,0f,-1f)
        val runtime=Vector3(0f,0f,1f)
        for(count in listOf(2,8,32,128))for(radius in listOf(1f,4f,12f)) {
            val front=Vector3(0f,0f,radius);val back=Vector3(0f,0f,-radius)
            val childSpan=6f*radius
            val frontTarget=ModelWindowLayers.depth(count,count-.5f,radius,childSpan)
            val backTarget=ModelWindowLayers.depth(count,count-1f,radius,childSpan)-childSpan
            fun actual(point: Vector3,target: Float): Float = point.z*runtime.z-ModelWindowLayers.bias(point,sampled,target)
            assertTrue(actual(front,frontTarget)>0f)
            assertTrue(actual(back,backTarget)-actual(front,frontTarget)>1f)
        }
    }

    @Test fun displacedPopupStaysAboveItsBodyWhenRuntimeHeadAxisChanges() {
        val body=Vector3(0f,0f,2f)
        val popup=Vector3(.8f,0f,1.99f)
        val sampled=Vector3(0f,0f,1f)
        val runtime=Vector3(.5f,0f,kotlin.math.sqrt(.75f))
        val minimum=.4f/6f
        val gap=ModelWindowLayers.childGap(body,popup,minimum)
        val slot=ModelWindowLayers.depth(2,1f,3f,gap)
        fun actual(point: Vector3,target: Float) =
            point.x*runtime.x+point.z*runtime.z-ModelWindowLayers.bias(point,sampled,target)
        assertTrue(actual(popup,slot-minimum)>actual(body,slot))
        assertTrue(actual(popup,slot-gap)<actual(body,slot))
    }

    @Test fun systemNotificationHasAPositiveSortSlotAheadOfTheWholeWindowStack() {
        for (baseCount in listOf(0, 1, 6)) {
            val count = baseCount + 1
            val radius = 4f
            val span = 3f
            val notification = ModelWindowLayers.depth(count, count.toFloat(), radius, span)
            val foregroundResize = ModelWindowLayers.depth(count, baseCount.toFloat(), radius, span)
            val lastTransition = ModelWindowLayers.depth(count, baseCount - .5f, radius, span) - span
            assertTrue(notification > 0f)
            assertTrue(notification < foregroundResize)
            assertTrue(notification < lastTransition)
        }
    }

}
