package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Geometry contracts for the shared initial tutorial pose; no device or input simulation. */
class OnboardingWindowPlacementTest {
    private val eye=Vector3(.3f,1.6f,.2f)
    private val reference=Vector3(.7f,1.2f,-1.55f)
    private val center=atan2((reference.x-eye.x).toDouble(),(eye.z-reference.z).toDouble())
    private val radius=hypot((reference.x-eye.x).toDouble(),(reference.z-eye.z).toDouble())
    private val gap=atan2(WindowArcPlacement.GapMeters.toDouble(),radius)

    private fun geometry(width: Float,height: Float)=ModelGeometry(800,500,1,width,height)
    private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    private fun bearing(point: Vector3): Double {
        val offset=atan2((point.x-eye.x).toDouble(),(eye.z-point.z).toDouble())-center
        return atan2(sin(offset),cos(offset))
    }
    private fun extent(pose: ShellPose,size: ModelGeometry): ClosedFloatingPointRange<Double> {
        val chrome=ShellFrameLayout.chromeRect(size.heightM)
        val points=size.corners()+listOf(
            Vector3(chrome.left,chrome.bottom,ModelWindowChrome.PLANE_Z_M),
            Vector3(chrome.right,chrome.bottom,ModelWindowChrome.PLANE_Z_M),
            Vector3(chrome.left,chrome.top,ModelWindowChrome.PLANE_Z_M),
            Vector3(chrome.right,chrome.top,ModelWindowChrome.PLANE_Z_M))
        val angles=points.map {bearing(pose.compose(ShellPose(it)).position)}
        return angles.min()..angles.max()
    }
    @Test fun entryCentresUnequalWindowsAndFitsLargeGroupsWithoutOverlap() {
        for (count in listOf(1, 2, 3, 8)) {
            val sizes = List(count) { geometry(if (it % 2 == 0) 1.6f else .35f, .87f) }
            val poses = WindowArcPlacement.entryRow(eye, reference, 1.23f, sizes)
            val spans = poses.zip(sizes, ::extent)
            assertEquals(count, spans.size)
            assertEquals(-spans.first().start, spans.last().endInclusive, 1e-5)
            assertTrue(spans.last().endInclusive <= Math.toRadians(72.01))
            assertTrue(spans.zipWithNext().all { (a,b) -> a.endInclusive < b.start })
        }
    }

    @Test fun newEntryWindowsLeaveTheRestoredCentreFree() {
        val size = geometry(.9f, .61f)
        val middle = WindowArcPlacement.entryRow(eye, reference, 1.2f, listOf(size)).single()
        val added = WindowArcPlacement.entryRow(eye, reference, 1.2f, listOf(size, size), listOf(middle to size))
        val spans = (added + middle).map { extent(it, size) }.sortedBy { it.start }
        assertEquals(3, spans.size)
        assertTrue(spans.zipWithNext().all { (a,b) -> a.endInclusive < b.start })
    }

    private fun assertFacesEye(pose: ShellPose) {
        val normal=pose.rotation.rotateVector(Vector3(0f,0f,1f))
        val direction=eye-pose.position
        val distance=length(direction)
        assertEquals(direction.x/distance,normal.x,1e-5f)
        assertEquals(direction.y/distance,normal.y,1e-5f)
        assertEquals(direction.z/distance,normal.z,1e-5f)
        assertEquals(ModelWindowPlacement.poseScale(distance),pose.scale,1e-6f)
    }

    @Test fun unevenThreeWindowRowUsesRealSeparatedViewingAnglesAndFacing() {
        val sizes=listOf(geometry(.32f,.55f),geometry(.95f,.70f),geometry(.58f,.42f))
        val bottom=1.95f
        val poses=WindowArcPlacement.row(eye,reference,bottom,sizes)
        assertEquals(3,poses.size)
        assertEquals(0.0,bearing(poses[1].position),1e-6)
        assertTrue(bearing(poses[0].position)<0)
        assertTrue(bearing(poses[2].position)>0)
        for((pose,size) in poses.zip(sizes)) {
            assertFacesEye(pose)
            assertEquals(radius,hypot((pose.position.x-eye.x).toDouble(),(pose.position.z-eye.z).toDouble()),1e-6)
            val realBottom=size.corners().minOf {pose.compose(ShellPose(it)).position.y}
            assertEquals(bottom,realBottom,.003f)
        }
        val spans=poses.zip(sizes).map { (pose,size) ->extent(pose,size) }
        for(i in 0..1)assertEquals(gap,spans[i+1].start-spans[i].endInclusive,1e-5)
        // Adjacent poses are genuinely folded toward the viewer, not copies of one plane.
        assertNotEquals(poses[0].rotation,poses[1].rotation)
        assertNotEquals(poses[1].rotation,poses[2].rotation)
    }

    @Test fun singleWindowAndLaterPracticeWindowsUseSameNaturalScaleAndFacing() {
        val mainSize=geometry(.95f,.65f)
        val childSize=geometry(.65f,.43f)
        val main=WindowArcPlacement.facingPose(reference,eye)
        val left=WindowArcPlacement.beside(eye,main,childSize,listOf(main to mainSize),left=true)
        val right=WindowArcPlacement.beside(eye,main,childSize,listOf(main to mainSize),left=false)
        val laterLeft=WindowArcPlacement.beside(eye,main,childSize,
            listOf(main to mainSize,left to childSize,right to childSize),left=true)
        listOf(main,left,right,laterLeft).forEach(::assertFacesEye)
        assertEquals(gap,extent(main,mainSize).start-extent(left,childSize).endInclusive,1e-5)
        assertEquals(gap,extent(right,childSize).start-extent(main,mainSize).endInclusive,1e-5)
        assertEquals(gap,extent(left,childSize).start-extent(laterLeft,childSize).endInclusive,1e-5)
    }
    @Test fun compactNavigationKeepsOrbCenterWhenReturningToNormalScale() {
        val title=ShellPose(Vector3(0f,.2f,-1.65f))
        val local=Vector3(0f,-.31f,0f)
        val compact=onboardingNavigationRoot(title,local,FullSpaceOnboarding.NavigationTitleOffset,FullSpaceOnboarding.NavigationLessonScale)
        val center=compact.compose(ShellPose(local)).position
        assertEquals(title.position.y-FullSpaceOnboarding.NavigationTitleOffset*FullSpaceOnboarding.NavigationLessonScale,center.y,1e-5f)
        val restored=onboardingNavigationRescale(compact,local,1f)
        assertTrue(length(restored.compose(ShellPose(local)).position-center)<1e-5f)
        assertEquals(1f,restored.scale,1e-5f)
    }
}
