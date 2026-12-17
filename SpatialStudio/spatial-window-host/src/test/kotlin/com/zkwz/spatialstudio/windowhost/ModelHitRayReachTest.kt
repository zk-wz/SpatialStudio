package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

class ModelHitRayReachTest {
    private fun distance(a: Vector3,b: Vector3): Float {
        val d=a-b
        return sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
    }

    @Test fun aSubQuantumTiltMustReachTheNextProjectionEvenWhenLayoutIsUnchanged() {
        val sample=ModelHitPlaneSample(Vector3.ZERO,ModelGeometry(100,100,1,1f))
        val a=Vector3.ZERO
        val b=Vector3.RIGHT
        val c=Vector3.UP
        assertTrue(sample.update(a,b,c))
        sample.prepareProjection()
        val tilted=Vector3(1f,0f,.0000005f)
        assertTrue(sample.update(a,tilted,c))
        sample.prepareProjection()
        assertEquals(tilted.z,sample.u.z,0f)
        assertEquals(0f,sample.local(tilted).z,0f)
        assertTrue(sample.local(b).z<0f)
    }

    @Test fun aTranslatedAndShearedParentChangesTheInverseAndACollapsedPlaneCannotRetainHits() {
        val sample=ModelHitPlaneSample(Vector3(1f,2f,-3f),ModelGeometry(200,100,1,2f))
        assertTrue(sample.update(sample.lowerLeft,sample.lowerRight,sample.upperLeft))
        sample.prepareProjection()
        assertEquals(0f,sample.local(Vector3(1f,2f,-3f)).x,0f)
        val a=Vector3(4f,1f,-6f)
        val b=a+Vector3(0f,0f,2f)
        val c=a+Vector3(0f,1f,1f)
        assertTrue(sample.update(a,b,c))
        sample.prepareProjection()
        val p=sample.local(a+Vector3(0f,.25f,1.75f))
        assertEquals(.25f,p.x,0f)
        assertEquals(-.25f,p.y,0f)
        assertEquals(0f,p.z,0f)
        assertFalse(sample.update(a,b,b))
        assertFalse(sample.update(a,b,b))
        assertTrue(sample.update(a,b,c))
        sample.prepareProjection()
        assertEquals(.5f,sample.local(c).y,0f)
    }

    @Test fun aFarMenusUpperControlsCanBeInsideSixteenMetresWhileItsParametersAreOutside() {
        val eye=Vector3(0f,1.6f,0f)
        val preferences=DesktopPreferences(distanceM=14f)
        val reference=preferences.centralReference(eye.y)
        val plan=ShellDesktopPlan(0,0,ShellDesktopSnapshot(mode=ShellDesktopMode.CANOPY),emptyMap(),emptySet(),
            reference=reference,preferences=preferences)
        val menu=shellRegionPlacement(plan,.075f,.72f).menu
        val upper=reference.compose(ShellPose(menu+Vector3(0f,.36f,0f))).position
        val lower=reference.compose(ShellPose(menu-Vector3(0f,.36f,0f))).position
        assertTrue(distance(eye,upper)<16f)
        assertTrue(distance(eye,lower)>16f)
        val a=reference.compose(ShellPose(menu+Vector3(-.23f,-.36f,0f))).position
        val u=Vector3(.46f*reference.scale,0f,0f)
        val v=Vector3(0f,.72f*reference.scale,0f)
        val reach=modelHitRayReach(a,u,v,.001f*reference.scale)
        for(viewer in listOf(eye,eye+Vector3(1f,0f,3f),eye+Vector3(-2f,.5f,-1f))) {
            val range=modelHitRayDistance(viewer,reach)
            for(corner in listOf(a,a+u,a+v,a+u+v))assertTrue(distance(viewer,corner)<range)
        }
    }

    @Test fun theWholeTiltedPlaneIsCoveredIncludingItsFarCornersAndThickness() {
        val a=Vector3(-8f,20f,-24f)
        val u=Vector3(16f,0f,-4f);val v=Vector3(0f,-12f,3f)
        val depth=.02f
        val reach=modelHitRayReach(a,u,v,depth)
        for(viewer in listOf(Vector3.ZERO,Vector3(4f,1.6f,7f))) {
            val range=modelHitRayDistance(viewer,reach)
            for(i in 0..4)for(j in 0..4) {
                val point=a+u*(i/4f)+v*(j/4f)
                assertTrue(distance(viewer,point)+depth<range)
            }
        }
    }
}
