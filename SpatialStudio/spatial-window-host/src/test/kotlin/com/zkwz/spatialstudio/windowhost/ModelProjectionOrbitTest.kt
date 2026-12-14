package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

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
    @Test fun anApertureCanReserveHitsOnEitherSideOfItsPlane() {
        assertEquals(.25f,parallel(1f).region(receiverInFront=null).area,.00001f)
        assertEquals(1f,parallel(-1f).region(receiverInFront=null).area,.00001f)
        assertEquals(0f,parallel(1f,3f).region(receiverInFront=null).area,0f)
    }
    @Test fun aNavigationOutlineClipsOnlyItsProjectedInteriorInEitherWinding() {
        val outline=listOf(Offset.Zero,Offset(1f,0f),Offset(0f,1f))
        for(points in listOf(outline,outline.asReversed())) {
            val projection=ModelOcclusionProjection(eye,Vector3(-.5f,-.5f,1f),
                Vector3(1f,0f,0f),Vector3(0f,1f,0f),.5f,.5f,points)
            val region=projection.region(receiverInFront=true)
            assertEquals(.125f,region.area,.00001f)
            assertTrue(region.contains(.3f,.3f))
            assertFalse(region.contains(.7f,.7f))
            assertEquals(0f,projection.region(receiverInFront=false).area,0f)
        }
    }
    @Test fun disjointProjectedFootprintsHaveNoRelation() {
        assertEquals(0f,parallel(1f,3f).region(receiverInFront=true).area,0f)
    }
    @Test fun rayBoundsKeepSlantedThinOverlapsAndBypassTheEyePlane() {
        val across=Vector3(1f,0f,0f)
        val up=Vector3(0f,1f,0f)
        val near=checkNotNull(modelHitViewBounds(eye,Vector3(-.5f,-.5f,1f),across,up))
        // The far window meets the same rays only near its tilted lower-left edge.
        val slanted=checkNotNull(modelHitViewBounds(eye,Vector3(1.4999f,0f,-1f),Vector3(1f,0f,.5f),up))
        assertTrue(near.overlaps(slanted))
        val separate=checkNotNull(modelHitViewBounds(eye,Vector3(2f,0f,-1f),across,up))
        assertFalse(near.overlaps(separate))
        assertNull(modelHitViewBounds(eye,Vector3(1f,0f,1f),Vector3(1f,0f,2f),up))
        assertNull(modelHitViewBounds(eye,Vector3(1f,0f,1f),across,up,
            listOf(listOf(Offset(-1f,0f),Offset(1f,0f),Offset(0f,1f)))))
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
}
