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
