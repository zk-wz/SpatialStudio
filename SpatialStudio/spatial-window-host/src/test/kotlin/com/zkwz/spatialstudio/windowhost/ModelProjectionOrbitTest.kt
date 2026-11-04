package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

/** Compile-only regression specifications while Agent runtime testing is disabled. */
class ModelProjectionOrbitTest {
    private val eye=Vector3(0f,0f,2f)
    private fun parallel(z: Float,x: Float=0f,halfWidth: Float=.5f)=ModelOcclusionProjection(
        eye,Vector3(-.5f+x,.5f,z),Vector3(1f,0f,0f),Vector3(0f,-1f,0f),halfWidth,.5f)
    private fun distance(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    @Test fun initialPlacementUsesSharedDistanceAndTheActualHeadDirection() {
        val forward=Vector3(0f,-.6f,-.8f)
        val point=ModelWindowPlacement.position(eye,forward)
        assertEquals(1.75f,distance(point-eye),.00001f)
        assertEquals(eye.y-1.05f,point.y,.00001f)
    }
    @Test fun initialGeometryPreservesWindowPixelSizeInsteadOfGivingEveryAppTheSameWidth() {
        val density=ModelWindowPlacement.pixelsPerMeter(Vector3(.8192f,0f,0f),1024f)
        val small=ModelGeometry(800,600,1,800/density)
        val large=ModelGeometry(1600,1200,1,1600/density)
        assertEquals(2f,large.widthM/small.widthM,.00001f)
        assertEquals(2f,large.heightM/small.heightM,.00001f)
        assertEquals(800f*.0008f*1.5f/.839f,small.widthM,.00001f)
    }
    @Test fun aSeparatedFrontReceiverObscuresTheFocusedAperture() {
        val projection=parallel(1f)
        assertEquals(.25f,projection.region(receiverInFront=true).area,.00001f)
        assertEquals(0f,projection.region(receiverInFront=false).area,0f)
    }
    @Test fun aSeparatedBackReceiverUsesBackgroundOcclusion() {
        val projection=parallel(-1f)
        assertEquals(0f,projection.region(receiverInFront=true).area,0f)
        assertEquals(1f,projection.region(receiverInFront=false).area,.00001f)
    }
    @Test fun disjointProjectedFootprintsHaveNoRelation() {
        assertEquals(0f,parallel(1f,3f).region(receiverInFront=true).area,0f)
    }
    @Test fun aThinOverlapIsDetectedWithoutAGridSampleHittingIt() {
        val region=parallel(1f,halfWidth=.0005f).region(receiverInFront=true)
        assertTrue(region.area>0f)
        assertTrue(region.area<1f/(32*18))
    }
    @Test fun anIntersectingPlaneIsSplitByVisibilityDepth() {
        val projection=ModelOcclusionProjection(eye,Vector3(-.5f,.5f,-1f),Vector3(1f,0f,2f),Vector3(0f,-1f,0f),.5f,.5f)
        assertTrue(projection.region(true).area>0f)
        assertTrue(projection.region(false).area>0f)
    }
    @Test fun aWideMouseSweepKeepsDistanceAndIgnoresDuplicateDeltas() {
        val viewer=Vector3.ZERO
        val orbit=ModelMouseOrbit(Vector3(0f,0f,-2f),Vector3(0f,-.2f,-2f),viewer)
        orbit.point(Vector3(20f,-.2f,-2f))
        val target=orbit.move(Vector3(50f,0f,0f),viewer)
        repeat(100) {
            val next=orbit.move(Vector3(50f,0f,0f),viewer)
            assertEquals(2f,distance(next),.00001f)
            assertEquals(target.x,next.x,.00001f)
            assertEquals(target.z,next.z,.00001f)
        }
    }
    @Test fun distanceCompensationUsesAFixedReferenceAndDoesNotAccumulate() {
        val scale=ModelDistanceScale()
        scale.capture(2f)
        repeat(50) {
            scale.capture(8f)
            assertEquals(65f/17f,scale.factor(8f),.00001f)
            assertEquals(1f,scale.factor(2f),.00001f)
        }
        // Native affine scaling retains most angular size, while preserving some perspective.
        assertEquals(65f/68f,scale.factor(8f)*2f/8f,.00001f)
    }
    @Test fun nearDistanceFloorDoesNotKeepShrinkingTheWindow() {
        val scale=ModelDistanceScale(.5f)
        assertEquals(1f,scale.factor(.45f),.00001f)
        assertEquals(1f,scale.factor(.5f),.00001f)
    }
    @Test fun mouseDisplayInertiaRemainsOnTheSameSphere() {
        val motion=ModelDragMotion(Vector3(0f,0f,-2f),Quat(),0)
        motion.move(Vector3(2f,0f,2f),1)
        motion.release()
        repeat(120) {
            motion.projectToSphere(Vector3.ZERO,2f)
            motion.tick((it+1)*16_666_667L)
            motion.projectToSphere(Vector3.ZERO,2f)
            assertEquals(2f,distance(motion.position),.00001f)
        }
    }
}
