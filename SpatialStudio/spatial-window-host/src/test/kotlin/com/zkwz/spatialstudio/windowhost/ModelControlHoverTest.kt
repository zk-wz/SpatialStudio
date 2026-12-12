package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Pointer ownership regressions; compile these specifications without executing device input. */
class ModelControlHoverTest {
    @Test fun placementToolbarKeepsPhysicalHitsWithOrdinaryPanelsButNotPinnedWindows() {
        val toolbar = ModelPlacementToolbarKey(1L,false,"clock")
        assertTrue(placementAccessoryUsesPhysicalHits("panel",toolbar,false,false))
        assertTrue(placementAccessoryUsesPhysicalHits(toolbar,"panel",false,false))
        assertFalse(placementAccessoryUsesPhysicalHits("pinned",toolbar,true,false))
        assertFalse(placementAccessoryUsesPhysicalHits(toolbar,"pinned",false,true))
        assertFalse(placementAccessoryUsesPhysicalHits("panel","window",false,false))
        assertTrue(placementAccessoryUsesPhysicalHits("widget","navigation",false,false,sourceWidgetMenu=true))
        assertTrue(placementAccessoryUsesPhysicalHits("navigation","widget",false,false,receiverWidgetMenu=true))
        assertTrue(placementAccessoryUsesPhysicalHits("widget","window",false,false,sourceWidgetMenu=true))
        assertFalse(placementAccessoryUsesPhysicalHits("pinned","widget",true,false,receiverWidgetMenu=true))
    }

    @Test fun mouseAndGazeCanDiscoverTheSameCornerBeforeAnActualHit() {
        val id=WindowId("member")
        val corner=ModelControl.RESIZE_TOP_RIGHT
        val rect=ShellFrameLayout.metrics(1.2f,.8f,false).corners.getValue(corner)
        fun approach(distance: Float): ModelControlHover.Sample {
            val x=rect.right+distance
            val y=rect.centerY
            assertFalse(rect.contains(x,y))
            val squared=rect.distanceSquared(x,y)
            val candidates=if(ShellFrameLayout.isCornerDiscovered(squared))
                listOf(ModelControlHover.Candidate(id,corner,squared)) else emptyList()
            return ModelControlHover.Sample(id,squared,true,candidates,
                nearResize=ShellFrameLayout.isNearPointerCorner(squared))
        }
        for(input in listOf(WorkspaceInputSource.POINTER,WorkspaceInputSource.SPATIAL)) {
            val hover=ModelControlHover()
            assertNull(hover.update(input,listOf(approach(.11f))))
            assertEquals(corner,hover.update(input,listOf(approach(.07f)))?.control)
            assertEquals(corner,hover.update(input,listOf(approach(.04f)))?.control)
            assertNull(hover.update(input,listOf(approach(.11f))))
        }
    }

    @Test fun missingControllerOrInterruptedStreamCannotKeepAnOldRayAlive() {
        val samples=ModelControllerHoverSamples()
        val aim=ControllerPose(Vector3(0f,.5f,0f),Quat())
        val left=ControllerTrackingData(aim,null,0L)
        samples.received(left,1L)
        assertSame(aim,samples.current(200_000_001L)?.left)
        assertNull(samples.current(300_000_001L))
        samples.received(ControllerTrackingData(null,aim,0L),400_000_001L)
        assertNull(samples.current(400_000_002L)?.left)
        assertSame(aim,samples.current(400_000_002L)?.right)
    }

    @Test fun controllerHandleOpensAndActionHitsHoldUntilBothRaysLeave() {
        val hover=ModelControlHover()
        val handle=ModelControlHover.Candidate(WindowId("first"),ModelControl.DRAG,0f)
        val action=handle.copy(control=null)
        val neighbour=ModelControlHover.Candidate(WindowId("other"),ModelControl.DRAG,0f)
        assertEquals(handle,hover.updateController(handle,null))
        assertEquals(action,hover.updateController(action,neighbour))
        assertEquals(action,hover.updateController(null,action))
        assertEquals(neighbour,hover.updateController(neighbour,null))
        assertNull(hover.updateController(null,null))
        assertNull(hover.clickedOwner)
    }

    @Test fun controllerDoesNotInheritMouseClickOrKeepChromeAfterGazeTakesOver() {
        val hover=ModelControlHover()
        val old=WindowId("clicked")
        val title=ModelControlHover.Candidate(WindowId("aimed"),ModelControl.DRAG,0f)
        hover.pointerClicked(old)
        assertEquals(title,hover.updateController(null,title))
        assertNull(hover.clickedOwner)
        assertNull(hover.update(WorkspaceInputSource.SPATIAL,emptyList()))
        hover.pointerClicked(old)
        assertEquals(old,hover.clickedOwner)
        assertNull(hover.selected)
    }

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

    @Test fun approachingOwnCornerSuppressesANeighbourBeforeTheDiscoveryRegionsOverlap() {
        val hover = ModelControlHover()
        val a = WindowId("a")
        val b = WindowId("b")
        val cornerA = ModelControlHover.Candidate(a, ModelControl.RESIZE_TOP_RIGHT, .001f)
        val cornerB = ModelControlHover.Candidate(b, ModelControl.RESIZE_TOP_LEFT, .002f)
        val bodyB = ModelControlHover.Sample(b, 0f, true, emptyList())
        val nearA = ModelControlHover.Sample(a, .008f, true, listOf(cornerA), nearResize = true)
        val nearB = bodyB.copy(nearResize = true)
        val input = WorkspaceInputSource.POINTER

        hover.update(input, listOf(bodyB))
        assertNull(hover.update(input, listOf(nearA, nearB)))
        assertEquals(b, hover.resizeApproach)
        assertNull(hover.update(input, listOf(nearA, nearB.copy(bodyDistance = .001f))))
        assertEquals(cornerB, hover.update(input, listOf(nearB.copy(controls = listOf(cornerB)))))

        // Leave B's approach and enter from A's side, taking the same neighbouring corner.
        hover.update(input, listOf(ModelControlHover.Sample(a, 0f, true, emptyList())))
        assertEquals(cornerA, hover.update(input, listOf(nearB, nearA)))
        assertEquals(a, hover.resizeApproach)
    }

    @Test fun anAttachmentAndItsWindowKeepSeparateApproachOwnership() {
        val hover = ModelControlHover()
        val window = WindowId("source")
        val attachment = "translation"
        val corner = ModelControlHover.Candidate(window, ModelControl.RESIZE_TOP_RIGHT, .001f)
        val attachmentCorner = corner.copy(owner = attachment)
        val body = ModelControlHover.Sample(attachment, 0f, true, emptyList())
        val neighbour = ModelControlHover.Sample(window, .001f, true, listOf(corner), nearResize = true)
        val input = WorkspaceInputSource.POINTER

        hover.update(input, listOf(body))
        assertNull(hover.update(input, listOf(neighbour, body.copy(nearResize = true))))
        assertEquals(attachment, hover.resizeApproach)
        assertEquals(attachmentCorner, hover.update(input,
            listOf(neighbour, body.copy(controls = listOf(attachmentCorner), nearResize = true))))
        assertEquals(corner, hover.update(WorkspaceInputSource.SPATIAL, listOf(neighbour)))
    }

    @Test fun enteringAnotherWindowsBodyKeepsTheOriginalCornerAndMakesItsHitPrecedeTheBody() {
        val hover = ModelControlHover()
        val a = WindowId("window-a")
        val b = WindowId("window-b")
        val cornerA = ModelControlHover.Candidate(a, ModelControl.RESIZE_TOP_RIGHT, .002f)
        val cornerB = ModelControlHover.Candidate(b, ModelControl.RESIZE_TOP_LEFT, .001f)
        val bodyA = ModelControlHover.Sample(a, 0f, true, emptyList())
        val bodyB = ModelControlHover.Sample(b, 0f, true, listOf(cornerB), nearResize = true)
        val approachA = bodyA.copy(bodyDistance = .004f, nearResize = true)
        val input = WorkspaceInputSource.POINTER

        hover.update(input, listOf(bodyA))
        assertNull(hover.update(input, listOf(bodyB, approachA)))
        assertEquals(a, hover.resizeApproach)
        assertEquals(cornerA, hover.update(input, listOf(bodyB, approachA.copy(controls = listOf(cornerA)))))

        val selectedA = hover.selected == cornerA
        assertEquals(true, pointerResizeHitPriority(selectedA, false, false, true))
        assertEquals(false, pointerResizeHitPriority(false, true, selectedA, false))
        assertNull(pointerResizeHitPriority(selectedA, false, false, false))

        assertEquals(cornerB, hover.update(input, listOf(bodyB, approachA.copy(nearResize = false))))
        assertNull(pointerResizeHitPriority(hover.selected == cornerA, false, false, true))
    }

    @Test fun diagonalApproachToOwnBottomCornerKeepsPriorityAcrossASeparatedNeighbour() {
        val hover = ModelControlHover()
        val first = WindowId("first")
        val second = WindowId("second")
        val ownControl = ModelControl.RESIZE_RIGHT
        val firstCorner = ModelControlHover.Candidate(first, ownControl, .002f)
        val secondCorner = ModelControlHover.Candidate(second, ModelControl.RESIZE_LEFT, 0f)
        val rect = ShellFrameLayout.metrics(1.2f, .8f, fixed = false).corners.getValue(ownControl)
        val firstBody = ModelControlHover.Sample(first, 0f, true, emptyList())
        val secondDiscovery = ModelControlHover.Sample(second, .002f, true, listOf(secondCorner), nearResize = true)
        val input = WorkspaceInputSource.POINTER

        fun nearCornerFromInsideBody(offset: Float): Boolean =
            ShellFrameLayout.isNearPointerCorner(rect.distanceSquared(rect.left - offset, rect.top + offset))

        hover.update(input, listOf(firstBody))
        val firstApproach = firstBody.copy(nearResize = nearCornerFromInsideBody(.14f))
        assertTrue(firstApproach.nearResize)
        assertNull(hover.update(input, listOf(secondDiscovery, firstApproach)))
        assertEquals(first, hover.resizeApproach)
        assertEquals(firstCorner, hover.update(input, listOf(firstApproach.copy(controls = listOf(firstCorner)))))

        val outsideApproach = firstBody.copy(nearResize = nearCornerFromInsideBody(.19f))
        assertFalse(outsideApproach.nearResize)
        assertEquals(secondCorner, hover.update(input, listOf(secondDiscovery, outsideApproach)))
    }

    @Test fun clickingAWindowBlocksNeighbouringCornersUntilLeavingItsBodyAndCornerMargin() {
        val hover = ModelControlHover()
        val a = WindowId("click-a")
        val b = WindowId("click-b")
        val aCorner = ModelControlHover.Candidate(a, ModelControl.RESIZE_RIGHT, .002f)
        val bCorner = ModelControlHover.Candidate(b, ModelControl.RESIZE_LEFT, 0f)
        val aBody = ModelControlHover.Sample(a, 0f, true, emptyList(), nearClickedBody = true)
        val bBody = ModelControlHover.Sample(b, 0f, true, listOf(bCorner), nearClickedBody = true)
        val input = WorkspaceInputSource.POINTER

        hover.pointerClicked(a)
        hover.suspendHover() // Content capture or a native hover exit without a position.
        assertEquals(a, hover.clickedOwner)
        assertNull(hover.update(input, listOf(bBody, aBody)))
        assertEquals(aCorner, hover.update(input, listOf(bBody, aBody.copy(controls = listOf(aCorner)))))

        val justOutside = aBody.copy(bodyDistance = .001f)
        assertNull(hover.update(input, listOf(bBody, justOutside)))
        assertNull(hover.update(input, listOf(bBody, justOutside.copy(nearClickedBody = false, nearResize = true))))
        assertEquals(a, hover.clickedOwner)
        assertEquals(bCorner, hover.update(input, listOf(bBody, justOutside.copy(nearClickedBody = false))))
        assertNull(hover.clickedOwner)
    }

    @Test fun clickingAnotherWindowTransfersCornerPriorityAndKeepsRealTitlesUsable() {
        val hover = ModelControlHover()
        val a = WindowId("prior")
        val b = WindowId("clicked")
        val aCorner = ModelControlHover.Candidate(a, ModelControl.RESIZE_RIGHT, 0f)
        val bCorner = ModelControlHover.Candidate(b, ModelControl.RESIZE_LEFT, .002f)
        val title = ModelControlHover.Candidate(a, ModelControl.DRAG, 0f)
        val aBody = ModelControlHover.Sample(a, 0f, true, listOf(aCorner), nearClickedBody = true)
        val bBody = ModelControlHover.Sample(b, 0f, true, listOf(bCorner), nearClickedBody = true)
        val input = WorkspaceInputSource.POINTER

        hover.pointerClicked(a)
        assertEquals(aCorner, hover.update(input, listOf(aBody, bBody)))
        hover.pointerClicked(b)
        assertEquals(bCorner, hover.update(input, listOf(aBody, bBody)))
        assertEquals(title, hover.update(input, listOf(aBody.copy(controls = listOf(title)), bBody)))
        assertEquals(b, hover.clickedOwner)
        assertEquals(aCorner, hover.update(WorkspaceInputSource.SPATIAL, listOf(aBody, bBody)))
        assertNull(hover.clickedOwner)
    }

    @Test fun focusedCornerWinsAfterLeavingTheOriginalClickMargin() {
        val hover = ModelControlHover()
        val a = ModelControlHover.Candidate("A", ModelControl.RESIZE_RIGHT, .002f)
        val b = ModelControlHover.Candidate("B", ModelControl.RESIZE_LEFT, 0f)
        val first = ModelControlHover.Sample("A", .001f, true, listOf(a), nearResize = true)
        val second = ModelControlHover.Sample("B", 0f, true, listOf(b), nearResize = true)
        val input = WorkspaceInputSource.POINTER
        hover.pointerClicked("A")
        hover.update(input, emptyList())
        assertEquals(b, hover.update(input, listOf(second)))
        assertEquals(a, hover.update(input, listOf(second, first), focused = "A"))
    }

    @Test fun cornerOnlyOverlapUsesTheDisplayedWindowOrder() {
        assertTrue(pointerCornerAboveBody(above = true, focused = true, ordinary = true) { false })
        assertFalse(pointerCornerAboveBody(above = false, focused = true, ordinary = true) { false })
        assertTrue(pointerCornerAboveBody(above = false, focused = true, ordinary = true) { true })
        assertFalse(pointerCornerAboveBody(above = false, focused = false, ordinary = true) { true })
        assertFalse(pointerCornerAboveBody(above = false, focused = true, ordinary = false) { true })
    }
}
