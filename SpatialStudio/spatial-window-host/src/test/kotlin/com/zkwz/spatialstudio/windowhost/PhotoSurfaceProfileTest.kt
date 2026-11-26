package com.zkwz.spatialstudio.windowhost

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoSurfaceProfileTest {
    @Test fun flatDepthStillWrapsAroundTheViewer() {
        // A uniform-depth photo is no longer mapped to a flat camera-Z plane.
        val forward = PhotoSurfaceProfile.radius(PhotoSurfaceProfile.baseRadius(0f, 0f, 1f), .5f, 1f)
        val angle = Math.toRadians(30.0)
        val side = sin(angle).toFloat(); val z = cos(angle).toFloat()
        val oblique = PhotoSurfaceProfile.radius(PhotoSurfaceProfile.baseRadius(side, 0f, z), .5f, 1f)
        assertEquals(PhotoSurfaceProfile.baseRadius(side, 0f, z), oblique, .0001f)
        assertTrue(oblique * z < forward - 2f)
    }

    @Test fun boundaryStillCurvesForwardEvenAtNearestCentralDepth() {
        val center = PhotoSurfaceProfile.radius(PhotoSurfaceProfile.baseRadius(0f, 0f, 1f), 0f, 1f)
        val angle = PhotoPanorama.Projection(16f / 9f).halfH.toDouble()
        val side = sin(angle).toFloat(); val forward = cos(angle).toFloat()
        val edge = PhotoSurfaceProfile.radius(PhotoSurfaceProfile.baseRadius(side, 0f, forward), 1f, 0f)
        assertTrue(edge * forward < center - 3f)
    }

    @Test fun reliefMatchesDomeAtAllFourEdgesAndCorners() {
        for (edge in listOf(-1f, 1f)) for (other in listOf(-1f, -.4f, 0f, .4f, 1f)) {
            assertEquals(0f, PhotoSurfaceProfile.reliefWeight(edge, other), 0f)
            assertEquals(0f, PhotoSurfaceProfile.reliefWeight(other, edge), 0f)
        }
        assertEquals(1f, PhotoSurfaceProfile.reliefWeight(0f, 0f), 0f)
        assertTrue(PhotoSurfaceProfile.radius(36f, .2f, 1f) < PhotoSurfaceProfile.radius(36f, .8f, 1f))
    }

    @Test fun imageUsesAngularCoordinatesAndSmoothReflection() {
        val projection = PhotoPanorama.Projection(16f / 9f)
        assertEquals(.5f, projection.photoX(projection.halfH * .5f), .00001f)
        assertEquals(-.5f, projection.photoY(projection.centerPitch + projection.halfV * -.5f), .00001f)
        assertEquals(.8f, PhotoPanorama.sourceCoordinate(.8f), 0f)
        assertEquals(1f, PhotoPanorama.sourceCoordinate(1f), .00001f)
        assertEquals(-1f, PhotoPanorama.sourceCoordinate(-1f), .00001f)
        val eps = .001f
        assertTrue(kotlin.math.abs(1f - PhotoPanorama.sourceCoordinate(1f - eps)) / eps < .01f)
        assertTrue(kotlin.math.abs(1f - PhotoPanorama.sourceCoordinate(1f + eps)) / eps < .01f)
    }

    @Test fun widePhotoWrapsBeyondBothSidesAndFadesAt200Degrees() {
        val p = PhotoPanorama.Projection(16f / 9f)
        assertEquals(95f, Math.toDegrees(p.halfH.toDouble()).toFloat(), .0001f)
        assertEquals(16f / 9f, p.halfH / p.halfV, .0001f)
        assertEquals(-100f, Math.toDegrees(p.yawAt(0.0).toDouble()).toFloat(), .0001f)
        assertEquals(100f, Math.toDegrees(p.yawAt(1.0).toDouble()).toFloat(), .0001f)
        fun mask(yawDegrees: Double) = PhotoPanorama.opacity(p, Math.toRadians(yawDegrees).toFloat(), p.centerPitch)
        assertEquals(1f, mask(0.0), 0f)
        assertEquals(1f, mask(87.0), 0f)
        assertTrue(mask(90.0) > .9f)
        assertTrue(mask(95.0) in .01f..0.99f)
        assertEquals(mask(95.0), mask(-95.0), .0001f)
        assertTrue(mask(98.0) < mask(95.0))
        assertEquals(0f, mask(100.0), .0001f)
        assertTrue(PhotoPanorama.mayCover(p, p.halfH, p.centerPitch))
        assertTrue(!PhotoPanorama.mayCover(p, Math.toRadians(105.0).toFloat(), p.centerPitch))
    }

    @Test fun landscapeUsesRaisedPhotoWithNarrowVerticalExtension() {
        val p = PhotoPanorama.Projection(16f / 9f)
        fun degrees(value: Float) = Math.toDegrees(value.toDouble()).toFloat()
        assertEquals(12f, degrees(p.centerPitch), .0001f)
        assertEquals(0f, p.photoY(p.centerPitch), 0f)
        assertEquals(1f, p.photoY(p.centerPitch + p.halfV), .00001f)
        assertEquals(-1f, p.photoY(p.centerPitch - p.halfV), .00001f)
        assertEquals(8f, degrees(p.outerUp - p.halfV), .0001f)
        assertEquals(5f, degrees(p.outerDown - p.halfV), .0001f)
        assertEquals(1f, PhotoPanorama.opacity(p, 0f, p.centerPitch + p.halfV), .0001f)
        assertEquals(0f, PhotoPanorama.opacity(p, 0f, p.centerPitch + p.outerUp), .0001f)
        assertEquals(0f, PhotoPanorama.opacity(p, 0f, p.centerPitch - p.outerDown), .0001f)
        assertTrue(p.centerPitch + p.outerUp > -(p.centerPitch - p.outerDown))
    }

    @Test fun importedPanoramaUsesNativeHemisphereWithoutDepthOr200DegreeStretch() {
        val p = PhotoPanorama.Projection(1f, direct = true)
        fun degrees(value: Float) = Math.toDegrees(value.toDouble()).toFloat()
        assertEquals(-90f, degrees(p.yawAt(0.0)), .0001f)
        assertEquals(90f, degrees(p.yawAt(1.0)), .0001f)
        assertEquals(0f, p.centerPitch, 0f)
        assertEquals(1f, PhotoPanorama.opacity(p, 0f, 0f), 0f)
        assertEquals(0f, PhotoPanorama.opacity(p, p.halfH, 0f), .0001f)
        assertEquals(0f, PhotoPanorama.opacity(p, 0f, p.halfV), .0001f)
        assertTrue(PhotoPanorama.opacity(p, Math.toRadians(85.0).toFloat(), 0f) in .01f..0.99f)
    }

    @Test fun boundaryTaperHasNoSlopeOrCurvatureJump() {
        val delta = .001f
        val near = PhotoSurfaceProfile.reliefWeight(1f - delta, 0f)
        val nearer = PhotoSurfaceProfile.reliefWeight(1f - 2f * delta, 0f)
        // Values decay cubically as the boundary is approached (C2 join).
        assertTrue(near > 0f)
        assertTrue(near / delta < .001f)
        assertTrue(near / (delta * delta) < .2f)
        assertTrue(nearer > near * 7f)
        assertEquals(0f, PhotoSurfaceProfile.reliefWeight(1f + delta, 0f), 0f)
    }
}
