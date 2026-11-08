package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dragging the region must move the fixed work reference by the same world delta, so the
 * region keeps its own offset instead of recentering the desktop on the control face.
 */
class ShellRegionReferenceTest {
    private val offset = ShellPose(Vector3(0f, -.85f, .02f))

    @Test fun translatedRegionMovesTheReferenceByTheWorldDelta() {
        val reference = ShellPose(Vector3(0f, 0f, -1.75f), EulerAngles(0f, 0f, 0f).toQuat())
        val start = reference.compose(offset)
        val end = ShellPose(start.position + Vector3(.4f, .1f, -.2f), start.rotation, start.scale)
        val moved = shellRegionMovedReference(reference, start, end)
        assertEquals(0.4f, moved.position.x - reference.position.x, 1e-5f)
        assertEquals(0.1f, moved.position.y - reference.position.y, 1e-5f)
        assertEquals(-0.2f, moved.position.z - reference.position.z, 1e-5f)
        assertEquals(reference.rotation, moved.rotation)
        val desired = moved.compose(offset)
        assertEquals(end.position.x, desired.position.x, 1e-5f)
        assertEquals(end.position.y, desired.position.y, 1e-5f)
        assertEquals(end.position.z, desired.position.z, 1e-5f)
    }

    @Test fun rotatedReferenceKeepsItsOrientation() {
        val reference = ShellPose(Vector3(0f, 0f, -2f), EulerAngles(0f, 25f, 0f).toQuat())
        val start = reference.compose(offset)
        val end = ShellPose(start.position + Vector3(0f, -.1f, -.3f), start.rotation, start.scale)
        val moved = shellRegionMovedReference(reference, start, end)
        assertEquals(reference.rotation, moved.rotation)
        assertEquals(reference.scale, moved.scale, 0f)
        val desired = moved.compose(offset)
        assertEquals(end.position.x, desired.position.x, 1e-5f)
        assertEquals(end.position.y, desired.position.y, 1e-5f)
        assertEquals(end.position.z, desired.position.z, 1e-5f)
    }

    /** Members are carried by the region's translation; they keep their own rotation and scale. */
    @Test fun carriedMemberSharesTheRegionTranslationAndKeepsItsOwnRotationAndScale() {
        val rotation = EulerAngles(0f, 18f, -4f).toQuat()
        val translation = Vector3(.12f, -.05f, -.3f)
        val regionStart = ShellPose(Vector3(0f, -.85f, .02f))
        val memberStart = ShellPose(Vector3(.6f, .1f, -1.2f), rotation, .87f)
        val region = shellRegionCarriedPose(regionStart, translation)
        val member = shellRegionCarriedPose(memberStart, translation)
        assertEquals(regionStart.position.x + translation.x, region.position.x, 1e-6f)
        assertEquals(memberStart.position.x + translation.x, member.position.x, 1e-6f)
        assertEquals(memberStart.position.y + translation.y, member.position.y, 1e-6f)
        assertEquals(memberStart.position.z + translation.z, member.position.z, 1e-6f)
        assertEquals(region.position.x - regionStart.position.x, member.position.x - memberStart.position.x, 1e-6f)
        assertEquals(region.position.y - regionStart.position.y, member.position.y - memberStart.position.y, 1e-6f)
        assertEquals(region.position.z - regionStart.position.z, member.position.z - memberStart.position.z, 1e-6f)
        assertEquals(rotation, member.rotation)
        assertEquals(.87f, member.scale, 0f)
    }

    /** One bounded stage distance; the region and the carried body never use different clamps. */
    @Test fun distanceBoundIsSharedWithTheCarriedBody() {
        val inside = Vector3(.5f, -.2f, -1.2f)
        assertEquals(inside, clampShellRegionDistance(inside))
        val far = Vector3(0f, 0f, -40f)
        val clamped = clampShellRegionDistance(far)
        assertEquals(ModelWindowLimits.MAX_DISTANCE_M, -clamped.z, 1e-4f)
        assertTrue(clamped.z < 0f)
        val regionStart = ShellPose(Vector3(0f, 0f, -1.75f))
        val memberStart = ShellPose(Vector3(.4f, .2f, -1.9f))
        val translation = clamped - regionStart.position
        val region = shellRegionCarriedPose(regionStart, translation)
        val member = shellRegionCarriedPose(memberStart, translation)
        assertEquals(clamped.z, region.position.z, 1e-4f)
        assertEquals(memberStart.position.z + translation.z, member.position.z, 1e-4f)
        assertEquals(region.position.x - regionStart.position.x, member.position.x - memberStart.position.x, 1e-4f)
        assertEquals(region.position.z - regionStart.position.z, member.position.z - memberStart.position.z, 1e-4f)
    }

    /** A grab is refused while a real transient operation still owns any visible member. */
    @Test fun grabRefusesTransientOperationsAndUnsettledFrames() {
        assertFalse(shellRegionDragBlocked(modal = false, ime = false, guestDrag = false, resizing = false, contentReady = true))
        assertTrue(shellRegionDragBlocked(modal = true, ime = false, guestDrag = false, resizing = false, contentReady = true))
        assertTrue(shellRegionDragBlocked(modal = false, ime = true, guestDrag = false, resizing = false, contentReady = true))
        assertTrue(shellRegionDragBlocked(modal = false, ime = false, guestDrag = true, resizing = false, contentReady = true))
        assertTrue(shellRegionDragBlocked(modal = false, ime = false, guestDrag = false, resizing = true, contentReady = true))
        assertTrue(shellRegionDragBlocked(modal = false, ime = false, guestDrag = false, resizing = false, contentReady = false))
    }

    @Test fun singleVisibleMemberAndSharedHandleHaveParallelNormalsWithoutMovingTheWorkReference() {
        val reference=ShellPose(Vector3(.2f,.1f,-1.75f),EulerAngles(4f,12f,0f).toQuat())
        val body=reference.compose(ShellPose(Vector3(.4f,.08f,.05f),EulerAngles(2f,-15f,0f).toQuat()))
        val window=ShellPlannedWindow(com.zkwz.spatialstudio.runtime.api.WindowId("reading-member"),
            ShellRect(0.0,0.0,.8,.6),ShellContentSize(800,600),body,true)
        val controls=shellRegionReadingReference(reference,listOf(window))
        val normal=Vector3(0f,0f,1f)
        val expected=body.rotation.rotateVector(normal)
        val actual=controls.rotation.rotateVector(normal)
        assertEquals(expected.x,actual.x,1e-5f)
        assertEquals(expected.y,actual.y,1e-5f)
        assertEquals(expected.z,actual.z,1e-5f)
        assertEquals(reference.position,controls.position)
    }
}
