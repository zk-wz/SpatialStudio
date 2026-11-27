package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Continuous managed-size draft: incremental travel, one absolute size, no packetization drift. */
class ShellSpanDraftTest {
    private val wide = 0f..10f

    private fun draft(control: ModelControl = ModelControl.RESIZE_RIGHT,
        widthRange: ClosedFloatingPointRange<Float> = wide,
        heightRange: ClosedFloatingPointRange<Float> = wide) =
        ShellSpanDraft(control, 1.12f, .88f, widthRange, heightRange)

    @Test fun mouseRayAcrossDifferentHitDepthsKeepsTheSameDraftPoint() {
        val pose = ShellPose(Vector3(.4f, -.2f, -3f), EulerAngles(8f, 25f, 0f).toQuat(), 2f)
        val eye = Vector3.ZERO
        val from = pose.compose(ShellPose(Vector3(.56f, .44f, 0f))).position
        val to = pose.compose(ShellPose(Vector3(.66f, .34f, 0f))).position
        val start = requireNotNull(shellDragIntersection(pose, eye, from))
        // The pointer can leave the window's original hit path and land on a farther surface.
        val sameRay = requireNotNull(shellDragIntersection(pose, eye, from * 3f))
        val next = requireNotNull(shellDragIntersection(pose, eye, to * .5f))
        val d = draft(ModelControl.RESIZE_TOP_RIGHT)
        d.addLocalDelta(sameRay.x - start.x, sameRay.y - start.y)
        assertEquals(1.12f, d.widthM, 1e-5f)
        assertEquals(.88f, d.heightM, 1e-5f)
        d.addLocalDelta(next.x - sameRay.x, next.y - sameRay.y)
        assertEquals(1.22f, d.widthM, 1e-5f)
        assertEquals(.78f, d.heightM, 1e-5f)
        // Repeated absolute samples are not another resize delta.
        d.addLocalDelta(next.x - next.x, next.y - next.y)
        assertEquals(1.22f, d.widthM, 1e-5f)
    }

    @Test fun oneFrameAndManyFramesProduceTheSameSize() {
        val one = draft()
        one.addLocalDelta(.2f, 0f)
        val many = draft()
        repeat(100) { many.addLocalDelta(.002f, 0f) }
        assertEquals(1.32f, one.widthM, 1e-4f)
        assertEquals(one.widthM, many.widthM, 1e-4f)
    }

    @Test fun reversingDirectionRespondsImmediately() {
        val d = draft()
        d.addLocalDelta(.1f, 0f)
        d.addLocalDelta(-.05f, 0f)
        assertEquals(1.17f, d.widthM, 1e-4f)
        d.addLocalDelta(-1.2f, 0f)
        assertEquals(0f, d.widthM, 0f)
        d.addLocalDelta(.01f, 0f)
        assertEquals(.01f, d.widthM, 1e-5f)
    }

    @Test fun theDraftStopsAtTheRealLegalRange() {
        val d = draft(widthRange = .48f..1.6f)
        d.addLocalDelta(-2f, 0f)
        assertEquals(.48f, d.widthM, 1e-6f)
        d.addLocalDelta(4f, 0f)
        assertEquals(1.6f, d.widthM, 1e-6f)
    }

    @Test fun aFixedAxisNeverMoves() {
        val widthOnly = draft(ModelControl.RESIZE_RIGHT, heightRange = .88f..88f)
        widthOnly.addLocalDelta(.5f, 0f)
        assertEquals(.88f, widthOnly.heightM, 0f)
        val heightOnly = draft(ModelControl.RESIZE_TOP_RIGHT, widthRange = 1.12f..1.12f)
        heightOnly.addLocalDelta(0f, .5f)
        assertEquals(1.12f, heightOnly.widthM, 0f)
    }

    @Test fun aLongTravelPastTheMinimumDoesNotCreateADeadZone() {
        val d = draft()
        repeat(20) { d.addLocalDelta(-.2f, 0f) }
        assertEquals(0f, d.widthM, 0f)
        d.addLocalDelta(.02f, 0f)
        assertEquals(.02f, d.widthM, 1e-5f)
    }

    @Test fun aNonFiniteDeltaNeverMovesTheDraft() {
        val d = draft()
        d.addLocalDelta(Float.NaN, 0f)
        d.addLocalDelta(0f, Float.POSITIVE_INFINITY)
        assertEquals(1.12f, d.widthM, 0f)
        assertEquals(.88f, d.heightM, 0f)
    }

    @Test fun theGrabbedCornerKeepsTheOppositeCornerFixed() {
        val start = ShellPose(Vector3(.4f, -.2f, -1.75f), Quat(), scale = 2f)
        val right = ShellSpanAnchor(ModelControl.RESIZE_RIGHT, start, 1.12f, .88f)
        val before = right.pose(1.12f, .88f)
        val after = right.pose(1.2f, .88f)
        // Only the grabbed edge moves: the centre travels half the width change, scaled.
        assertEquals(.08f, after.position.x - before.position.x, 1e-5f)
        assertEquals(0f, after.position.y - before.position.y, 1e-6f)
        assertEquals(2f, after.scale, 0f)
        // The opposite corner is the same owner-space point before and after.
        val fixed = right.gridPose().position
        val localAfter = after.rotation.conjugate().rotateVector(fixed - after.position) * (1f / after.scale)
        assertEquals(-1.2f / 2f, localAfter.x, 1e-5f)
        assertEquals(.88f / 2f, localAfter.y, 1e-5f)
    }

    @Test fun aRotatedWindowKeepsItsRotationWhileResizing() {
        val rotation = EulerAngles(0f, 30f, 0f).toQuat()
        val start = ShellPose(Vector3(.4f, -.2f, -1.75f), rotation, scale = 2f)
        val anchor = ShellSpanAnchor(ModelControl.RESIZE_TOP_LEFT, start, 1.12f, .88f)
        val grown = anchor.pose(1.2f, .96f)
        assertEquals(rotation, grown.rotation)
        assertEquals(2f, grown.scale, 0f)
        val expected = rotation.rotateVector(
            Vector3(-(1.2f - 1.12f) / 2f, (.96f - .88f) / 2f, 0f)) * 2f
        assertEquals(expected.x, grown.position.x - start.position.x, 1e-5f)
        assertEquals(expected.y, grown.position.y - start.position.y, 1e-5f)
    }

    @Test fun everyCornerAnchorsItsOwnDiagonal() {
        val start = ShellPose(Vector3(-.3f, .1f, -1.6f), EulerAngles(0f, -20f, 0f).toQuat())
        for (control in listOf(ModelControl.RESIZE_TOP_LEFT, ModelControl.RESIZE_TOP_RIGHT,
            ModelControl.RESIZE_LEFT, ModelControl.RESIZE_RIGHT)) {
            val anchor = ShellSpanAnchor(control, start, 1f, .5f)
            val fixed = anchor.gridPose().position
            val width = 1f + control.resizeX * .08f
            val height = .5f + control.resizeY * .08f
            val grown = anchor.pose(width, height)
            val local = grown.rotation.conjugate().rotateVector(fixed - grown.position)
            assertEquals(-control.resizeX * width / 2f, local.x, 1e-5f)
            assertEquals(-control.resizeY * height / 2f, local.y, 1e-5f)
            assertEquals(0f, local.z, 1e-5f)
        }
    }

    @Test fun anInvalidStartSizeIsNotAGesture() {
        val start = ShellPose(Vector3.ZERO)
        assertFalse(ShellSpanAnchor(ModelControl.RESIZE_RIGHT, start, 0f, .5f).valid)
        assertFalse(ShellSpanAnchor(ModelControl.RESIZE_RIGHT, start, 1f, Float.NaN).valid)
        assertFalse(ShellSpanAnchor(ModelControl.RESIZE_RIGHT,
            ShellPose(Vector3.ZERO, Quat(), scale = 0f), 1f, .5f).valid)
        assertTrue(ShellSpanAnchor(ModelControl.RESIZE_RIGHT, start, 1f, .5f).valid)
    }
}
