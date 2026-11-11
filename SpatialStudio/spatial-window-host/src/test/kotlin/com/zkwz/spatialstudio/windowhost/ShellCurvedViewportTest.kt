package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ShellCurvedViewportTest {
    private val reference = ShellPose(Vector3.ZERO)
    private val flat = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f))

    private fun distanceToEye(pose: ShellPose, eye: Double = DesktopPreferences().distanceM.toDouble()): Double {
        val dx = pose.position.x.toDouble()
        val dy = pose.position.y.toDouble()
        val dz = pose.position.z.toDouble() - eye
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun assertPoseEquals(expected: ShellPose, actual: ShellPose, delta: Float = 1e-4f) {
        assertEquals(expected.position.x, actual.position.x, delta)
        assertEquals(expected.position.y, actual.position.y, delta)
        assertEquals(expected.position.z, actual.position.z, delta)
        val dot = abs(expected.rotation.x * actual.rotation.x + expected.rotation.y * actual.rotation.y +
            expected.rotation.z * actual.rotation.z + expected.rotation.w * actual.rotation.w)
        assertEquals(1f, dot, 1e-4f)
    }

    @Test fun surfaceAtTheOriginIsTheReferencePoint() {
        val pose = ShellCurvedViewport(DesktopPreferences()).surface(0.0, 0.0)
        assertEquals(0f, pose.position.x, 1e-6f)
        assertEquals(0f, pose.position.y, 1e-6f)
        assertEquals(0f, pose.position.z, 1e-6f)
        val normal = pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
        assertEquals(0f, normal.x, 1e-6f)
        assertEquals(1f, normal.z, 1e-6f)
    }

    @Test fun defaultCurvatureKeepsEveryVisibleMemberAtTheWorkingDistance() {
        val preferences = DesktopPreferences(verticalCurvature = 0f)
        val viewport = ShellCurvedViewport(preferences)
        val d = preferences.distanceM.toDouble()
        for (u in listOf(-1.16, 0.0, 1.16)) {
            val pose = viewport.surface(u, 0.0)
            assertEquals(d, distanceToEye(pose), 1e-4)
            val x = pose.position.x.toDouble()
            assertEquals(d - sqrt(d * d - x * x), pose.position.z.toDouble(), 1e-4)
        }
    }

    @Test fun verticalProfileIsBoundedAndZeroAtTheCenter() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val pose = viewport.surface(0.0, .48)
        assertEquals(.48f, pose.position.y, 1e-6f)
        assertEquals(.0227f, pose.position.z, 1e-3f)
        assertEquals(0f, viewport.surface(0.0, 0.0).position.z, 1e-6f)
    }

    @Test fun zeroHorizontalCurvatureIsAPlane() {
        val pose = flat.surface(1.2, .3)
        assertEquals(1.2f, pose.position.x, 1e-6f)
        assertEquals(.3f, pose.position.y, 1e-6f)
        assertEquals(0f, pose.position.z, 1e-6f)
        val normal = pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
        assertEquals(1f, normal.z, 1e-6f)
    }

    @Test fun zeroVerticalCurvatureIsACylinder() {
        val viewport = ShellCurvedViewport(DesktopPreferences(verticalCurvature = 0f))
        val pose = viewport.surface(1.0, .5)
        assertEquals(.5f, pose.position.y, 1e-6f)
        val d = DesktopPreferences().distanceM.toDouble()
        val horizontal = sqrt(pose.position.x.toDouble() * pose.position.x +
            (pose.position.z.toDouble() - d) * (pose.position.z.toDouble() - d))
        assertEquals(d, horizontal, 1e-4)
    }

    @Test fun rowTransformBringsTheFocusedMemberToTheForwardAxis() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val u = .9
        val local = viewport.rowTransform(u).compose(viewport.surface(u, .2))
        assertEquals(0f, local.position.x, 1e-4f)
        assertEquals(.2f, local.position.y, 1e-4f)
        val normal = local.rotation.rotateVector(Vector3(0f, 0f, 1f))
        assertEquals(0f, normal.x, 1e-4f)
        assertEquals(1f, normal.z, 1e-4f)
    }

    @Test fun focusRotationKeepsPairwiseDistanceAndRelativeHeading() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val a = viewport.surface(-.8, .1)
        val b = viewport.surface(1.1, -.2)
        val beforeA = viewport.rowTransform(0.0).compose(a)
        val beforeB = viewport.rowTransform(0.0).compose(b)
        val afterA = viewport.rowTransform(.7).compose(a)
        val afterB = viewport.rowTransform(.7).compose(b)
        val before = beforeA.position - beforeB.position
        val after = afterA.position - afterB.position
        assertEquals(sqrt(before.x * before.x + before.y * before.y + before.z * before.z),
            sqrt(after.x * after.x + after.y * after.y + after.z * after.z), 1e-4f)
        assertPoseEquals(beforeA.relative(beforeB), afterA.relative(afterB))
    }

    @Test fun aTiledRowKeepsOneDistanceAndTheInnerEdgeStaysInFront() {
        val preferences = DesktopPreferences()
        val viewport = ShellCurvedViewport(preferences)
        val width = 1.12
        val middle = viewport.project(ShellRect(0.0, 0.0, width, .88), 0.0, 0.0, reference)!!
        val side = viewport.project(ShellRect(0.0, 0.0, width, .88), 1.16, 0.0, reference)!!
        assertEquals(preferences.distanceM.toDouble(), distanceToEye(side.local), 1e-4)
        assertEquals(0f, middle.local.position.z, 1e-6f)
        val inner = side.local.position + side.local.rotation.rotateVector(Vector3(-width.toFloat() / 2, 0f, 0f))
        assertTrue("the middle plane must pass behind the side inner edge", inner.z > middle.local.position.z + 1e-3f)
        assertTrue(side.visibility in .01f..0.99f)
        assertEquals(1f, middle.visibility, 1e-4f)
    }

    @Test fun visibilityFadesAtTheEdgeAndHidesBehindTheEye() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val center = viewport.project(ShellRect(0.0, 0.0, 1.12, .88), 0.0, 0.0, reference)!!
        val edge = viewport.project(ShellRect(0.0, 0.0, 1.12, .88), 1.16, 0.0, reference)!!
        val behind = viewport.project(ShellRect(0.0, 0.0, 1.12, .88), 3.5, 0.0, reference)!!
        assertEquals(1f, center.visibility, 1e-4f)
        assertTrue(edge.visibility in .01f..0.99f)
        assertEquals(0f, behind.visibility, 1e-6f)
        assertFalse(behind.comfortable)
    }

    @Test fun comfortableTargetDoesNotNavigateAndOffscreenTargetMovesMinimally() {
        val rect = ShellRect(0.0, 0.0, .5, .3)
        assertEquals(0.0, flat.navigate(rect, 0.0, 0.0, reference)!!, 1e-9)
        val focus = flat.navigate(rect, 0.0, 2.0, reference)
        assertNotNull(focus)
        assertTrue(focus!! in .1..1.0)
        assertTrue(flat.project(rect, 0.0, focus, reference)!!.comfortable)
    }

    @Test fun oversizedEnvelopeRemainsProjectableAndCanBeCentered() {
        val rect = ShellRect(0.0, 0.0, 3.0, .3)
        val projection = flat.project(rect, 0.0, 0.0, reference)!!
        assertFalse(projection.comfortable)
        assertEquals(0.0, flat.navigate(rect, 0.0, 2.0, reference)!!, 1e-9)
    }

    @Test fun thickEnvelopesOnlyIntersectWhenTheyActuallyOverlap() {
        val first = flat.project(ShellRect(0.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        val same = flat.project(ShellRect(0.0, 0.0, .5, .3), 0.0, 0.0, reference)!!
        val far = flat.project(ShellRect(3.0, 0.0, .5, .3), 3.0, 0.0, reference)!!
        assertTrue(flat.intersects(first, ShellRect(0.0, 0.0, .5, .3), same, ShellRect(0.0, 0.0, .5, .3)))
        assertFalse(flat.intersects(first, ShellRect(0.0, 0.0, .5, .3), far, ShellRect(3.0, 0.0, .5, .3)))
    }

    @Test fun aTiledRowStaysUprightForEveryMemberHeight() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val low = viewport.project(ShellRect(0.0, -.40, 1.12, .88), 0.0, 0.0, reference)!!
        val high = viewport.project(ShellRect(0.0, .30, 1.12, .30), 0.0, 0.0, reference)!!
        for (projection in listOf(low, high)) {
            val normal = projection.pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
            val up = projection.pose.rotation.rotateVector(Vector3(0f, 1f, 0f))
            assertEquals("the panel normal stays horizontal", 0f, normal.y, 1e-5f)
            assertEquals("the panel up stays the Stage up", 1f, up.y, 1e-5f)
            assertEquals(0f, up.x, 1e-5f)
        }
        // Vertical curvature changes depth only: the taller member sits slightly closer, never tilted.
        assertTrue(low.local.position.z > high.local.position.z)
        assertTrue(low.local.position.y != high.local.position.y)
    }

    @Test fun largeLogicalOffsetIsRebasedBeforeFloatConversion() {
        val viewport = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = .5f, verticalCurvature = .2f))
        val projection = viewport.project(ShellRect(1_000_000.0, 0.0, .8, .5), .2, 0.0, reference)
        assertNotNull(projection)
        assertTrue(projection!!.local.position.x.isFinite())
        assertEquals(.2, projection.local.position.x.toDouble(), .21)
    }
}
