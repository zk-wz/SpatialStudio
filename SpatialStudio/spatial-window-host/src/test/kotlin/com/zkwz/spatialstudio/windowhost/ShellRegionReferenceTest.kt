package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRegionReferenceTest {
    private fun assertVector(expected: Vector3,actual: Vector3) {
        assertEquals(expected.x,actual.x,1e-5f)
        assertEquals(expected.y,actual.y,1e-5f)
        assertEquals(expected.z,actual.z,1e-5f)
    }

    @Test fun translationCarriesTheWorkReferenceWithoutRecenteringOnTheHandle() {
        val reference=ShellPose(Vector3(0f,0f,-1.75f))
        val start=reference.compose(ShellPose(Vector3(0f,-.85f,.02f)))
        val translation=Vector3(.4f,.1f,-.2f)
        val end=start.copy(position=start.position+translation)
        val moved=shellRegionCarriedPose(reference,start,end)
        assertVector(reference.position+translation,moved.position)
        assertVector(end.position,moved.compose(ShellPose(Vector3(0f,-.85f,.02f))).position)
    }

    @Test fun changingTheRegionFacingKeepsMemberOffsetsOrientationsAndScalesTogether() {
        val start=ShellPose(Vector3(.2f,.1f,-2f),EulerAngles(0f,25f,0f).toQuat())
        val local=ShellPose(Vector3(.6f,-.1f,.2f),EulerAngles(3f,18f,-4f).toQuat(),.87f)
        val end=ShellPose(Vector3(-.4f,.2f,-1.6f),EulerAngles(8f,-30f,4f).toQuat())
        val member=shellRegionCarriedPose(start.compose(local),start,end)
        val carriedLocal=end.relative(member)
        assertVector(local.position,carriedLocal.position)
        assertVector(local.rotation.rotateVector(Vector3(0f,0f,1f)),carriedLocal.rotation.rotateVector(Vector3(0f,0f,1f)))
        assertVector(local.rotation.rotateVector(Vector3(0f,1f,0f)),carriedLocal.rotation.rotateVector(Vector3(0f,1f,0f)))
        assertEquals(local.scale,carriedLocal.scale,1e-5f)
    }

    @Test fun distanceBoundUsesTheCurrentViewerAndOneSharedGroupTransform() {
        val viewer=Vector3(20f,1f,3f)
        val inside=viewer+Vector3(.5f,-.2f,-1.2f)
        assertVector(inside,clampShellRegionDistance(inside,viewer))
        val clamped=clampShellRegionDistance(viewer+Vector3(0f,0f,-40f),viewer)
        assertEquals(ModelWindowLimits.MAX_DISTANCE_M,viewer.z-clamped.z,1e-4f)
        val start=ShellPose(viewer+Vector3(0f,0f,-1.75f))
        val end=start.copy(position=clamped)
        val local=ShellPose(Vector3(.4f,.2f,-.15f))
        val member=shellRegionCarriedPose(start.compose(local),start,end)
        assertVector(local.position,end.relative(member).position)
    }

    @Test fun grabRefusesTransientOperationsAndUnsettledFrames() {
        assertFalse(shellRegionDragBlocked(modal=false,ime=false,guestDrag=false,resizing=false,contentReady=true))
        assertTrue(shellRegionDragBlocked(modal=true,ime=false,guestDrag=false,resizing=false,contentReady=true))
        assertTrue(shellRegionDragBlocked(modal=false,ime=true,guestDrag=false,resizing=false,contentReady=true))
        assertTrue(shellRegionDragBlocked(modal=false,ime=false,guestDrag=true,resizing=false,contentReady=true))
        assertTrue(shellRegionDragBlocked(modal=false,ime=false,guestDrag=false,resizing=true,contentReady=true))
        assertTrue(shellRegionDragBlocked(modal=false,ime=false,guestDrag=false,resizing=false,contentReady=false))
    }

    @Test fun singleVisibleMemberAndSharedHandleHaveParallelNormalsWithoutMovingTheWorkReference() {
        val reference=ShellPose(Vector3(.2f,.1f,-1.75f),EulerAngles(4f,12f,0f).toQuat())
        val body=reference.compose(ShellPose(Vector3(.4f,.08f,.05f),EulerAngles(2f,-15f,0f).toQuat()))
        val window=ShellPlannedWindow(com.zkwz.spatialstudio.runtime.api.WindowId("reading-member"),
            ShellRect(0.0,0.0,.8,.6),ShellContentSize(800,600),body,true)
        val controls=shellRegionReadingReference(reference,listOf(window))
        assertVector(body.rotation.rotateVector(Vector3(0f,0f,1f)),controls.rotation.rotateVector(Vector3(0f,0f,1f)))
        assertVector(reference.position,controls.position)
    }
}
