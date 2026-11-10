package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCurvedViewportTest {
    private val reference = ShellPose(Vector3.ZERO)
    private val flat = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f))

    @Test fun zeroCurvatureProjectsAFlatPlaneAtTheReference() {
        val projection = flat.project(ShellRect(0.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        assertEquals(0f, projection.pose.position.x, 1e-6f)
        assertEquals(0f, projection.pose.position.y, 1e-6f)
        assertEquals(0f, projection.pose.position.z, 1e-6f)
        assertTrue(projection.comfortable)
    }

    @Test fun largeLogicalOffsetIsRebasedBeforeFloatConversion() {
        val curved = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = .5f, verticalCurvature = .2f))
        val rect = ShellRect(1_000_000.0, 0.0, .8, .5)
        val projection = curved.project(rect, 1_000_000.0 - .2, 0.0, reference)
        assertNotNull(projection)
        assertTrue(projection!!.local.position.x.isFinite())
        assertEquals(.2, projection.local.position.x.toDouble(), .21)
    }

    @Test fun comfortableTargetDoesNotNavigateAndOffscreenTargetMovesMinimally() {
        val rect = ShellRect(0.0, 0.0, .5, .3)
        assertEquals(0.0, flat.navigate(rect, 0.0, reference)!!, 1e-9)
        val origin = flat.navigate(rect, 2.0, reference)
        assertNotNull(origin)
        assertTrue(origin!! in .1..1.0)
        assertTrue(flat.project(rect, origin, 0.0, reference)!!.comfortable)
    }

    @Test fun centerUsesAnExplicitTargetInsteadOfASentinel() {
        val rect = ShellRect(.4, -.1, .5, .3)
        assertEquals(.4, flat.center(rect, reference)!!, 1e-9)
    }

    @Test fun oversizedEnvelopeRemainsProjectableAndCanBeCentered() {
        val projection = flat.project(ShellRect(0.0, 0.0, 3.0, .3), 0.0, 0.0, reference)!!
        assertFalse(projection.comfortable)
        assertEquals(0.0,flat.navigate(ShellRect(0.0,0.0,3.0,.3),2.0,reference)!!,1e-9)
    }

    @Test fun thickEnvelopesOnlyIntersectWhenTheyActuallyOverlap() {
        val first = flat.project(ShellRect(0.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        val same = flat.project(ShellRect(0.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        val far = flat.project(ShellRect(3.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        assertTrue(flat.intersects(first, ShellRect(0.0, 0.0, .5, .3), same, ShellRect(0.0, 0.0, .5, .3)))
        assertFalse(flat.intersects(first, ShellRect(0.0, 0.0, .5, .3), far, ShellRect(3.0, 0.0, .5, .3)))
    }

    @Test fun distantColumnsKeepTheirOrderWithoutWrappingOrLosingBodies() {
        val curved=ShellCurvedViewport(DesktopPreferences())
        for(x in listOf(-1000.0,-10.0,10.0,1000.0)) {
            val projected=curved.project(ShellRect(x,0.0,.8,.5),0.0,0.0,reference)!!
            assertEquals(x,projected.local.position.x.toDouble(),1e-4)
            assertTrue(projected.local.position.z in 0f..DesktopPreferences().distanceM)
            val normal=projected.local.rotation.rotateVector(Vector3(0f,0f,1f))
            val toward=Vector3(0f,0f,DesktopPreferences().distanceM)-projected.local.position
            assertTrue(normal.x*toward.x+normal.y*toward.y+normal.z*toward.z>0f)
        }
    }
}
