package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelHandPickupTest {
    private val eye = Vector3.ZERO
    private val dt = 1f / 90f
    private fun length(v: Vector3) = sqrt(v.x*v.x + v.y*v.y + v.z*v.z)
    private fun assertPoint(expected: Vector3, actual: Vector3) {
        assertEquals(expected.x, actual.x, .00001f)
        assertEquals(expected.y, actual.y, .00001f)
        assertEquals(expected.z, actual.z, .00001f)
    }

    private data class Pickup(val hit: Int, val root: Int, val firstInput: Int, val handToEye: Int,
        val travel: Vector3, val reaches: List<Int>)

    @Test fun fiveNotebookPickupsRetainTheirDepthAndConsumeFirstAngularTravelOnce() {
        // Millimetres from each trace: hit/root, first input, hand-to-eye, XYZ travel, four hand-to-pivot samples.
        // The Down device-to-eye distances were 4, 4, 6, 3, 4 mm; the geometry-only builder cannot take them.
        val pickups = listOf(
            Pickup(1491,1486,1467,372,Vector3(-7f,26f,10f),listOf(433,425,418,411)),
            Pickup(922,939,914,357,Vector3(-17f,-4f,4f),listOf(423,419,415,412)),
            Pickup(1070,1085,1026,419,Vector3(-3f,43f,9f),listOf(485,476,464,451)),
            Pickup(1866,1889,1834,515,Vector3(-1f,29f,16f),listOf(584,579,571,564)),
            Pickup(441,468,423,482,Vector3(6f,18f,7f),listOf(550,545,540,521)))
        val pivot = Vector3(0f,-.02f,.08f)
        for (r in pickups) {
            // A canonical orientation realizing both recorded hand distances; no absolute device pose is logged.
            val eyeReach = r.handToEye / 1000f
            val reach = r.reaches.first() / 1000f
            val p = length(pivot)
            val along = (p*p + eyeReach*eyeReach - reach*reach) / (2f*p)
            val hand = pivot*(along/p) + Vector3(sqrt(eyeReach*eyeReach - along*along),0f,0f)
            val sample = ModelSpatialDepth.Sample(hand,pivot)
            val hit = Vector3(0f,0f,-r.hit/1000f)
            val root = Vector3(0f,0f,-r.root/1000f)
            val ray = hit + r.travel/1000f
            val current = ray * (r.firstInput/(1000f*length(ray)))
            val motion = ModelSpatialDrag.fromPointerHit(root,hit,1f,pivot)
            val startTravel = checkNotNull(motion.beginHandGesture(current,sample,dt))
            motion.move(startTravel,eye,1f,dt,sample) // same start packet: no additional Stage displacement
            assertPoint(current,motion.inputPoint)
            val expected = pivot + (current-pivot)*(length(hit-pivot)/length(current-pivot))
            assertPoint(expected,motion.targetPoint)
            assertPoint(root+(expected-hit)*.3f,motion.position)
            var previous = length(expected-pivot)
            for (mm in r.reaches.drop(1)) {
                val pulling = sample.copy(hand=pivot+(hand-pivot)*(mm/(1000f*reach)))
                motion.move(Vector3.ZERO,eye,1f,dt,pulling)
                val radius = length(motion.targetPoint-pivot)
                assertTrue(radius <= previous+.00001f)
                previous = radius
            }
            assertTrue(previous < length(expected-pivot))
            assertTrue(length(motion.position) < length(root))
        }
    }

    @Test fun directlyHeldSurfaceFollowsTheContactAtItsActualDepthInBothDirections() {
        val root = Vector3(.04f,0f,-.72f)
        val hit = root + Vector3(.05f,-.03f,.01f)
        val motion = ModelSpatialDrag.fromPointerHit(root,hit,1f,null)
        var displayed = root
        for (z in listOf(.04f,.08f,0f,-.21f,.12f)) {
            val contact = hit + Vector3(.03f,0f,z)
            motion.followPoint(contact,eye,1f,dt)
            assertPoint(contact,motion.targetPoint)
            displayed += (root + (contact-hit) - displayed)*.3f
            assertPoint(displayed,motion.position)
        }
    }

    @Test fun separateDragPacketAfterStartAddsItsOwnMotionAndPhysicalExtension() {
        val hit = Vector3(0f,0f,-1.866f)
        val motion = ModelSpatialDrag.fromPointerHit(hit,hit,1f,eye)
        val first = ModelSpatialDepth.Sample(Vector3(0f,0f,-.515f),eye)
        val start = hit + Vector3(.028f,.006f,0f)
        val pending = checkNotNull(motion.beginHandGesture(start,first,dt))
        val next = Vector3(-.009f,.007f,0f)
        motion.move(pending+next,eye,1f,dt,first.copy(hand=Vector3(0f,0f,-.585f)))
        assertPoint(start+next,motion.inputPoint)
        assertTrue(length(motion.targetPoint) > length(hit))
        assertTrue(length(motion.position) > length(hit))
    }

    @Test fun delayedHandAndTrackingRecoveryNeverIntegrateAnUnobservedReachChange() {
        val hit = Vector3(0f,0f,-1.889f)
        val motion = ModelSpatialDrag.fromPointerHit(hit,hit,1f,eye)
        val sample = ModelSpatialDepth.Sample(null,eye)
        motion.beginHandGesture(hit,sample,dt)
        motion.move(Vector3(0f,0f,-3.8f),eye,1f,dt,sample)
        assertPoint(hit,motion.position)
        motion.move(Vector3.ZERO,eye,1f,dt,sample.copy(hand=Vector3(0f,0f,-.357f)))
        assertPoint(hit,motion.position)
        motion.observeHand(null,dt)
        motion.move(Vector3.ZERO,eye,1f,dt,sample.copy(hand=Vector3(0f,0f,-.515f)))
        assertPoint(hit,motion.position)
        motion.move(Vector3.ZERO,eye,1f,dt,sample.copy(hand=Vector3(0f,0f,-.435f)))
        assertTrue(length(motion.position) < length(hit))
    }
}
