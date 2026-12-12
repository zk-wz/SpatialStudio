package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.sqrt
import org.junit.Test

class ShellWindowSnapTest {
    @Test fun enablingSnapBrieflyShowsThenFadesTheThreeSlotVisuals() {
        assertEquals(0f,snapEnablePreviewAlpha(0L,false),.0001f)
        assertEquals(.9f,snapEnablePreviewAlpha(140_000_000L,false),.0001f)
        assertEquals(.9f,snapEnablePreviewAlpha(890_000_000L,false),.0001f)
        assertEquals(.45f,snapEnablePreviewAlpha(1_350_000_000L,false),.0001f)
        assertEquals(0f,snapEnablePreviewAlpha(SNAP_ENABLE_PREVIEW_DURATION_NS,false),.0001f)
        assertEquals(.9f,snapEnablePreviewAlpha(0L,true),.0001f)
        assertEquals(0f,snapEnablePreviewAlpha(SNAP_ENABLE_PREVIEW_DURATION_NS,true),.0001f)
    }

    @Test fun oneHeldWheelMotionKeepsTheSmallContainerProjectionEligible() {
        val eye = Vector3(0f, 1.6f, 0f)
        val target = ShellPose(Vector3(.4f, 1.6f, -3f))
        val start = ShellPose(eye + (target.position - eye) * .6f)
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, Vector3.ZERO))
        for (wheel in listOf(4f, -4f, 2f)) {
            assertTrue(motion.queue(wheel))
            repeat(30) {
                val presented = motion.advance(1f / 90f)
                assertNotNull(shellWindowSnapScore(eye, presented.position, target, .2f, .5f))
                assertNotNull(focusShelfSnapScore(eye, presented.position, null,
                    ShellLandingTarget(target, .2f, .5f)))
            }
        }
    }

    @Test fun theSameViewingRayFindsTheSlotAtDifferentDepthsAndHeights() {
        val eye = Vector3(.3f, 1.7f, .2f)
        val target = ShellPose(Vector3(.5f, 4f, -8f), EulerAngles(20f, -13f, 0f).toQuat())
        val ray = target.position - eye
        for (distance in listOf(.15f, .5f, 1f, 1.5f)) {
            val result = shellWindowSnapScore(eye, eye + ray * distance, target, 1f, .6f)
            assertNotNull(result)
            assertEquals(0f, requireNotNull(result), .00001f)
        }
        assertNull(shellWindowSnapScore(eye, eye + ray * -.5f, target, 1f, .6f))
        assertNull(shellWindowSnapScore(eye, target.position + Vector3(0f, 1f, 0f), target, 1f, .6f))
    }

    @Test fun focusShelfUsesItsNarrowLeftStripAtDifferentDepths() {
        val eye = Vector3(.2f, 1.6f, .1f)
        val main = ShellPose(Vector3(.6f, 1.2f, -2f), EulerAngles(0f, 14f, 0f).toQuat(), 1.4f)
        val layout = WindowFocusLayout()
        layout.put(WindowId("main"), .8f, .9f, 1f)
        val shelf = layout.shelf(main)
        val ray = shelf.pose.position - eye
        assertTrue(windowFocusShelfOffset(.8f).x + shelf.widthM / 2f < -.4f)
        assertEquals(WINDOW_FOCUS_SHELF_HEIGHT_M, shelf.heightM, .00001f)
        for (depth in listOf(.6f, 1f, 1.6f)) {
            val score = shellWindowSnapScore(eye, eye + ray * depth, shelf.pose, shelf.widthM, shelf.heightM)
            assertEquals(0f, requireNotNull(score), .00001f)
        }
        assertNull(shellWindowSnapScore(eye, main.position, shelf.pose, shelf.widthM, shelf.heightM))
    }

    @Test fun focusShelfCanCatchTheTitleSpanWithoutTheBodyOrEitherTitleEndInside() {
        val eye = Vector3(.2f, 1.6f, .1f)
        val pose = ShellPose(Vector3(-.3f, 1.4f, -2f), EulerAngles(12f, 23f, 0f).toQuat())
        val shelf = ShellLandingTarget(pose, .1f, .4f)
        for (depth in listOf(.45f, 1f, 1.8f)) {
            fun sample(x: Float, y: Float): Vector3 {
                val point = pose.compose(ShellPose(Vector3(x, y, 0f))).position
                return eye + (point - eye) * depth
            }

            val body = sample(.16f, .3f)
            val handle = sample(-.3f, .04f) to sample(.38f, .04f)
            assertNull(focusShelfSnapScore(eye, body, null, shelf))
            assertNull(shellWindowSnapScore(eye, handle.first, pose, shelf.widthM, shelf.heightM))
            assertNull(shellWindowSnapScore(eye, handle.second, pose, shelf.widthM, shelf.heightM))
            assertNotNull(focusShelfSnapScore(eye, body, handle, shelf))
            assertNotNull(focusShelfSnapScore(eye, body, sample(.071f, -.1f) to sample(.2f, -.1f), shelf))
            assertNull(focusShelfSnapScore(eye, body, sample(.08f, -.1f) to sample(.2f, -.1f), shelf))
            assertEquals(0f, requireNotNull(focusShelfSnapScore(eye, sample(0f, 0f), null, shelf)), .00001f)
        }
    }

    @Test fun focusPanelTakesIndependentMaximaAndTheShelfSurvivesMainWindowSwitches() {
        val wide = WindowId("wide")
        val tall = WindowId("tall")
        val layout = WindowFocusLayout()
        layout.put(wide, 1.5f, .5f, 1f)
        layout.put(tall, .5f, .625f, 2f)
        assertEquals(WindowFocusSize(1.5f, 1.25f), layout.bounds)

        val frame = ShellPose(Vector3(.25f, 1f, -2f), scale = 1.5f)
        val shelf = layout.shelf(frame)
        val tallPose = layout.memberPose(tall, frame)
        assertEquals(frame.position, tallPose.position)
        assertEquals(3f, tallPose.scale, .00001f)
        val afterSwitch = layout.groupPose(tall, tallPose)
        assertEquals(shelf, layout.shelf(afterSwitch))
        assertEquals(frame, layout.memberPose(wide, afterSwitch))

        layout.put(wide, .75f, .5f, 1f)
        assertEquals(WindowFocusSize(1f, 1.25f), layout.bounds)
        layout.remove(tall)
        assertEquals(WindowFocusSize(.75f, .5f), layout.bounds)
        assertEquals(shelf.heightM, layout.shelf(frame).heightM, .00001f)
    }

    @Test fun focusJoinRebasesTheWholeWindowToTheMainDistanceAfterResize() {
        val eye = Vector3(0f, 1.6f, 0f)
        val near = ShellPose(eye + Vector3(0f, 0f, -1f), scale = ModelWindowPlacement.poseScale(1f))
        val far = ShellPose(eye + Vector3(0f, 0f, -8f), scale = ModelWindowPlacement.poseScale(8f))
        val main = WindowId("main")
        val resized = WindowId("resized")
        for ((source, anchor) in listOf(near to far, far to near)) {
            val layout = WindowFocusLayout()
            layout.put(main, 1.2f, .8f, 1f)
            val relative = focusMemberScale(source, anchor, eye)
            layout.put(resized, .65f, .42f, relative)

            // Manual resize belongs to geometry; a pure distance change cannot shrink
            // the title independently or restore the original unresized content dimensions.
            assertEquals(1f, relative, .00001f)
            val placed = layout.memberPose(resized, anchor)
            assertEquals(anchor.scale, placed.scale, .00001f)
            assertEquals(.65f * anchor.scale, layout.size(resized).width * anchor.scale, .00001f)
            assertEquals(.42f * anchor.scale, layout.size(resized).height * anchor.scale, .00001f)
            val afterSwitch = layout.groupPose(resized, placed)
            assertEquals(anchor.position, afterSwitch.position)
            assertEquals(anchor.rotation, afterSwitch.rotation)
            assertEquals(anchor.scale, afterSwitch.scale, .00001f)
            assertTrue((layout.shelf(anchor).pose.position - layout.shelf(afterSwitch).pose.position).length() < .00001f)
        }
    }

    @Test fun focusJoinPreservesANonDefaultSourceScaleAndTheGroupsExistingAnchor() {
        val eye = Vector3(.2f, 1.4f, 0f)
        val source = ShellPose(eye + Vector3(0f, 0f, -2f), scale = 1.35f * ModelWindowPlacement.poseScale(2f))
        val base = ShellPose(eye + Vector3(0f, 0f, -6f), scale = .8f * ModelWindowPlacement.poseScale(6f))
        val relative = focusMemberScale(source, base, eye)
        val layout = WindowFocusLayout()
        val member = WindowId("member")
        layout.put(member, 1f, .6f, relative)
        val placed = layout.memberPose(member, base)
        assertEquals(1.35f * ModelWindowPlacement.poseScale(6f), placed.scale, .00001f)
        assertEquals(base.scale, layout.groupPose(member, placed).scale, .00001f)
    }

    @Test fun focusShelfPreviewsInsertionInBothDirectionsWithoutChangingStoredOrder() {
        val stored = (0..4).toList()
        fun preview(from: Int, to: Int) = stored.sortedBy { focusShelfRowAfterInsertion(it, from, to) }
        assertEquals(listOf(0, 2, 3, 1, 4), preview(1, 3))
        assertEquals(listOf(0, 3, 1, 2, 4), preview(3, 1))
        assertEquals(stored, preview(2, 2))
        assertEquals(listOf(0, 1, 2, 3, 4), stored)
    }

    @Test fun focusShelfSelectionLeavesEveryWindowInItsOwnRowAfterReordering() {
        val original = WindowId("original")
        val second = WindowId("second")
        val third = WindowId("third")
        val order = WindowFocusOrder(original)
        order.add(second)
        order.add(third)
        val joinedOrder = listOf(third, second, original)

        for (id in listOf(second, third, original, second)) {
            order.select(id)
            assertEquals(id, order.main)
            assertEquals(joinedOrder, order.windows)
        }

        order.reorder(second, 2)
        assertEquals(second, order.main)
        assertEquals(listOf(third, original, second), order.windows)
        order.select(third)
        assertEquals(third, order.main)
        assertEquals(listOf(third, original, second), order.windows)
    }

    @Test fun focusShelfMinimizeHidesTheRowButRestoresItsSlotAndMainRole() {
        val old = WindowId("old")
        val next = WindowId("next")
        val first = WindowId("first")
        val order = WindowFocusOrder(old)
        order.add(next)
        order.add(first)
        order.select(next)
        assertEquals(old, order.successor(next))

        order.minimize(next)
        order.select(old)
        assertTrue(next in order)
        assertTrue(order.isMinimized(next))
        assertEquals(listOf(first, old), order.windows)
        order.reorder(old, 0)

        order.restore(next)
        order.select(next)
        assertEquals(listOf(old, next, first), order.windows)
        assertEquals(next, order.main)
    }

    @Test fun focusShelfCloseFindsANeighborAndLeavesOtherMembersInOrder() {
        val last = WindowId("last")
        val second = WindowId("second")
        val first = WindowId("first")
        val order = WindowFocusOrder(last)
        order.add(second)
        order.add(first)
        assertEquals(second, order.successor(last))
        order.remove(last)
        order.select(second)
        assertEquals(listOf(first, second), order.windows)

        order.minimize(first)
        assertNull(order.successor(second))
        order.minimize(second)
        assertTrue(order.windows.isEmpty())
        order.restore(first)
        order.select(first)
        assertEquals(listOf(first), order.windows)
        assertEquals(first, order.main)
    }

    @Test fun focusWindowSwitchMovesPastPanelEdgesWhileTiltingBehindAndTurningForward() {
        val anchor = ShellPose(Vector3.ZERO)
        val panelHeight = 1.2f
        val outgoingHeight = .8f
        val incomingHeight = .6f
        fun outgoing(progress: Float) = focusSwitchFrame(anchor, progress, panelHeight, outgoingHeight, entering = false)
        fun incoming(progress: Float) = focusSwitchFrame(anchor, progress, panelHeight, incomingHeight, entering = true)
        fun topEdgeDepth(frame: FocusSwitchFrame) = frame.pose.rotation.rotateVector(Vector3(0f, 1f, 0f)).z

        assertEquals(0f, outgoing(0f).pose.position.y, .00001f)
        assertEquals(1f, outgoing(0f).alpha, .00001f)
        assertEquals(-panelHeight / 2f, incoming(0f).pose.position.y + incomingHeight / 2f, .00001f)
        assertEquals(0f, incoming(0f).alpha, .00001f)
        assertEquals(.5f, outgoing(.5f).pose.position.y, .00001f)
        assertEquals(-.45f, incoming(.5f).pose.position.y, .00001f)
        assertEquals(.75f, outgoing(.5f).alpha, .00001f)
        assertEquals(.75f, incoming(.5f).alpha, .00001f)
        assertTrue(outgoing(.5f).pose.position.z < 0f)
        assertTrue(topEdgeDepth(outgoing(.5f)) < 0f)
        assertTrue(incoming(0f).pose.position.z < incoming(.5f).pose.position.z)
        assertTrue(topEdgeDepth(incoming(0f)) < topEdgeDepth(incoming(.5f)))
        assertEquals(panelHeight / 2f, outgoing(1f).pose.position.y - outgoingHeight / 2f, .00001f)
        assertEquals(0f, outgoing(1f).alpha, .00001f)
        assertEquals(0f, incoming(1f).pose.position.y, .00001f)
        assertEquals(0f, incoming(1f).pose.position.z, .00001f)
        assertEquals(0f, topEdgeDepth(incoming(1f)), .00001f)
        assertEquals(1f, incoming(1f).alpha, .00001f)
    }

    @Test fun focusWindowSwitchProjectsMotionThroughThePanelTiltAndScale() {
        val anchor = ShellPose(Vector3(.3f, 1.2f, -2f), EulerAngles(35f, 16f, 0f).toQuat(), 1.5f)
        val start = focusSwitchFrame(anchor, 0f, .8f, .4f, entering = true)
        val settled = focusSwitchFrame(anchor, 1f, .8f, .4f, entering = true)
        val delta = settled.pose.position - start.pose.position
        val expected = anchor.rotation.rotateVector(Vector3(0f, .9f, .624f))

        assertEquals(expected.x, delta.x, .00001f)
        assertEquals(expected.y, delta.y, .00001f)
        assertEquals(expected.z, delta.z, .00001f)
        assertEquals(anchor.scale, settled.pose.scale, .00001f)
        val up = Vector3(0f, 1f, 0f)
        assertTrue((anchor.rotation.rotateVector(up) - settled.pose.rotation.rotateVector(up)).length() < .00001f)
    }

    @Test fun topAndSideUseTheSameBodyGapWithoutReservingATitleBar() {
        val main = ModelGeometry(800, 600, 1, .8f, .6f)
        val child = ModelGeometry(1000, 600, 1, 1f, .6f)
        val top = ShellWindowSnapEdge.TOP.pose(main, child, .8f)
            .compose(ShellPose(Vector3(0f, -child.heightM / 2f, 0f))).position
        val right = ShellWindowSnapEdge.RIGHT.pose(main, child, .8f)
            .compose(ShellPose(Vector3(-child.widthM / 2f, 0f, 0f))).position
        assertEquals(right.x - main.widthM / 2f, top.y - main.heightM / 2f, .00001f)
        assertEquals(0f, top.z, .00001f)
        assertEquals(0f, right.z, .00001f)
    }
    @Test fun theMovingWindowCanPreviewItsOwnReservedSlot() {
        val window = com.zkwz.spatialstudio.runtime.api.WindowId("moving")
        val neighbour = com.zkwz.spatialstudio.runtime.api.WindowId("neighbour")
        org.junit.Assert.assertTrue(shellSnapSlotAvailable(window, window))
        org.junit.Assert.assertTrue(shellSnapSlotAvailable(window, null))
        org.junit.Assert.assertFalse(shellSnapSlotAvailable(window, neighbour))
    }
    @Test fun foldedSlotsShareTheOrdinaryDistanceCurveAndKeepTheirSeam() {
        val main = ShellPose(Vector3(0f, 1.4f, -5f), scale = 2f)
        val source = ShellPose(Vector3(0f, 1.4f, -1.4f), scale = .8f)
        val eye = Vector3(0f, 1.4f, 0f)
        val mainGeometry = ModelGeometry(800, 600, 1, .8f, .6f)
        val child = ModelGeometry(1000, 600, 1, 1f, .6f)
        for (edge in ShellWindowSnapEdge.entries) {
            val landing = edge.compensatedPose(main, mainGeometry, child, source, eye)
            val offset = landing.position - eye
            val distance = sqrt(offset.x * offset.x + offset.y * offset.y + offset.z * offset.z)
            assertTrue(landing.scale > source.scale)
            assertEquals(source.scale * ModelDistanceScale.normalizedFactor(distance, 1.4f), landing.scale, .0001f)

            val committed = main.compose(edge.pose(mainGeometry, child, landing.scale / main.scale))
            assertEquals(landing.position.x, committed.position.x, .00001f)
            assertEquals(landing.position.y, committed.position.y, .00001f)
            assertEquals(landing.position.z, committed.position.z, .00001f)
            assertEquals(landing.scale, committed.scale, .00001f)
        }
    }
}
