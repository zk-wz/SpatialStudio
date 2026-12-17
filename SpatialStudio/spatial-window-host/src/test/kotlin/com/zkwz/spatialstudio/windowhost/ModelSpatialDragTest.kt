package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.foundation.gesture.data.InputDevicePose
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.geometry.Offset3D
import org.junit.Assert.*
import org.junit.Test

class ModelSpatialDragTest {
    private val viewer=Vector3.ZERO
    private val center=Vector3(0f,0f,-2f)
    @Test fun objectHandProfileUsesTheApprovedGentleRadialGain() {
        val near = Vector3(0f,0f,-1f)
        val initial = ModelSpatialDepth.Sample(Vector3(0f,0f,-.4f), viewer)
        val window = ModelSpatialDepth(near,initial)
        val objectDepth = ModelSpatialDepth(near,initial,profile = ModelDistanceProfile.OBJECT)
        val pushed = initial.copy(hand=Vector3(0f,0f,-.45f))
        var windowPoint = near
        var objectPoint = near
        repeat(90) {
            windowPoint = window.map(near,pushed,1f/90f)
            objectPoint = objectDepth.map(near,pushed,1f/90f)
        }
        assertEquals(3.25f,ModelSpatialDepth.radialGain(1f,0f,ModelDistanceProfile.OBJECT),.0001f)
        assertEquals(7.15f,ModelSpatialDepth.radialGain(3f,10f,ModelDistanceProfile.OBJECT),.0001f)
        assertTrue(objectPoint.length()>near.length())
        assertTrue(objectPoint.length()<windowPoint.length())
    }

    @Test fun recognizerStartAlreadyContainsThisPacketsDisplacementButNotTheNextPackets() {
        val pose = InputDevicePose.identity()
        val model = ModelSpatialDrag(center,center,1f)
        fun drag(sample: InputDevicePose) =
            SpatialDragValue(Offset3D(.1f,0f,0f),InteractionKind.GazePinch,sample,null)
        model.move(drag(pose).displacementAfter(pose),viewer,1f,1f/90f)
        assertEquals(center,model.position)
        // A stationary hand can still move the gaze ray; identical coordinates are not a packet ID.
        model.move(drag(InputDevicePose.identity()).displacementAfter(pose),viewer,1f,1f/90f)
        assertEquals(.1f,model.inputPoint.x,1e-6f)
        assertTrue(model.position.x>0f)
    }

    @Test fun grabbingBelowTheCenterPreservesThePlanarAnchor() {
        val grab=Vector3(0f,-.5f,-2f)
        val model=ModelSpatialDrag(center,grab,1f)
        model.move(Vector3.ZERO,viewer,1f,1f/90f)
        assertEquals(center,model.position)
        model.move(Vector3.ZERO,viewer,2f,1f/90f)
        assertEquals(.5f,model.position.y,.00001f)
    }
    @Test fun slowReleaseStopsAtTheDisplayedPositionWithoutCatchingAnOldTarget() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.01f,0f,0f),viewer,1f,1f/90f)
        val releasedAt=model.position
        model.release()
        repeat(120) {model.tick(1f/90f,viewer)}
        assertTrue(model.settled)
        assertEquals(releasedAt,model.position)
    }
    @Test fun fastReleaseMovesBeyondTheLastInputAndNeverReturns() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.2f,0f,0f),viewer,1f,1f/90f)
        val releasedAt=model.position.x
        model.release()
        var previous=releasedAt
        repeat(120) {
            model.tick(1f/90f,viewer)
            assertTrue(model.position.x>=previous)
            previous=model.position.x
        }
        assertTrue(previous>releasedAt)
        assertTrue(model.settled)
    }
    @Test fun cancellationDoesNotTurnIntoAThrow() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.2f,0f,0f),viewer,1f,1f/90f)
        val stoppedAt=model.position
        model.cancel();model.release();model.tick(1f,viewer)
        assertTrue(model.settled)
        assertEquals(stoppedAt,model.position)
    }
    @Test fun stageDepthIsReplacedRatherThanMultipliedAgain() {
        val pivot=Vector3.ZERO
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),pivot)
        val depth=ModelSpatialDepth(center,sample)
        assertEquals(center,depth.map(Vector3(0f,0f,-7f),sample,1f/90f))
    }
    @Test fun sphericalDepthRespondsToPhysicalPushWithoutSdkDepth() {
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),Vector3.ZERO)
        val depth=ModelSpatialDepth(center,sample)
        val pushed=depth.map(center,sample.copy(hand=Vector3(0f,0f,-.7f)),1f/90f)
        assertTrue(pushed.z<center.z)
        assertEquals(9f,ModelSpatialDepth.distanceGain(2f),.00001f)
        assertTrue(ModelSpatialDepth.speedGain(0f)>1.88f)
        assertTrue(ModelSpatialDepth.speedGain(10f)<=2f)
    }
    @Test fun reacquiringHandDoesNotIntegrateTheTrackingGap() {
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),Vector3.ZERO)
        val depth=ModelSpatialDepth(center,sample)
        val held=depth.map(center,null,1f/90f)
        val resumed=depth.map(center,sample.copy(hand=Vector3(0f,0f,-1f)),1f/90f)
        assertEquals(held,resumed)
    }
    @Test fun absoluteMouseSamplesDoNotAccumulateTheFirstPacketTwice() {
        val model=ModelSpatialDrag(center,center,1f)
        model.point(center,viewer,1f,1f/90f)
        assertEquals(center,model.position)
        val point=Vector3(.2f,0f,-2f)
        model.point(point,viewer,1f,1f/90f)
        assertEquals(point,model.inputPoint)
        model.point(point,viewer,1f,1f/90f)
        assertEquals(point,model.inputPoint)
    }
    @Test fun stationaryMousePacketsSlowTheReleaseWithoutInventingNewPointerMotion() {
        val model=ModelSpatialDrag(center,center,1f)
        val point=Vector3(.2f,0f,-2f)
        model.point(point,viewer,1f,1f/90f)
        repeat(40) {model.point(point,viewer,1f,1f/90f)}
        val stopped=model.position
        model.release();model.tick(1f/90f,viewer)
        assertTrue(model.settled)
        assertEquals(stopped,model.position)
    }
    @Test fun ordinaryHeightIsUprightAndYawFacesTheViewer() {
        val forward=Vector3(0f,0f,-1f);val up=Vector3(0f,1f,0f)
        val flat=ModelSpatialDrag.facing(Vector3(0f,.1f,-2f),viewer,forward,up)!!
        assertEquals(1f,flat.rotateVector(up).y,.00001f)
        val side=ModelSpatialDrag.facing(Vector3(2f,0f,0f),viewer,forward,up)!!
        assertEquals(-1f,side.rotateVector(Vector3(0f,0f,1f)).x,.00001f)
    }
    @Test fun turningTheBodyFrontKeepsTheScaledEdgeAtTheThreeDimensionalGrip() {
        val start = ShellPose(center, Quat(Vector3(0f, 1f, 0f), 1.7f), 2f)
        val edge = ShellPose(Vector3(.18f, .07f, -.04f))
        val grip = ModelBodyGrip(start, start.compose(edge).position)
        val next = grip.point + Vector3(.6f, .2f, -.45f)
        val facing = ModelSpatialDrag.facing(start.position + (next - grip.point), viewer,
            Vector3(0f, 0f, -1f), Vector3(0f, 1f, 0f))!!
        val moved = grip.moveTo(next, start, facing)
        assertEquals(facing, moved.rotation)
        assertEquals(start.scale, moved.scale, 0f)
        assertPoint(next, moved.compose(edge).position)
        // A missing head sample can still translate, but must not reverse the last facing.
        val far = next + Vector3(0f, 0f, -.3f)
        val untracked = grip.moveTo(far, moved, null)
        assertEquals(moved.rotation, untracked.rotation)
        assertPoint(far, untracked.compose(edge).position)
    }

    @Test fun movingATurnedBodyAroundTheViewerKeepsTheRelativeTurnAndContact() {
        val up = Vector3(0f, 1f, 0f)
        val manual = Quat(up, .8f)
        val initialFacing = Quat(up, .35f)
        val pose = ShellPose(center, initialFacing.times(manual), 1.7f)
        val local = ShellPose(Vector3(-.1f, .2f, .03f))
        val grip = ModelBodyGrip(pose, pose.compose(local).position, keepTurn = true, initialFacing = initialFacing)
        val facing = Quat(up, -.5f)
        val next = grip.point + Vector3(.3f, 0f, -.2f)
        val moved = grip.moveTo(next, pose, facing)
        val front = Vector3(0f, 0f, 1f)
        assertPoint(facing.rotateVector(manual.rotateVector(front)), moved.rotation.rotateVector(front))
        assertPoint(next, moved.compose(local).position)
    }

    @Test fun rotatedHeadRelativeMouseStepsOnceAndAbsoluteRehitsDoNotPullTheGripInDepth() {
        val head = EulerAngles(yaw = 90f).toQuat()
        val eye = Vector3(.4f, 1.6f, .2f)
        val start = eye + head.rotateVector(center)
        // The View axes arrive in Stage metres, just like the grab and the hit.
        val plane = ModelMousePlane(head.rotateVector(Vector3(.01f, 0f, 0f)), head.rotateVector(Vector3(0f, .01f, 0f)))
        val cursor = ModelGripCursor(start, start, 0, plane) { _, _, _, _ -> }
        cursor.offer(1L, eye, head, null, eye + (start-eye)*4f)
        cursor.flush()
        assertPoint(start, cursor.point)
        cursor.offer(2L, eye, head, Offset(12f, 0f), null)
        cursor.flush()
        val right = head.conjugate().rotateVector(cursor.point - eye)
        assertTrue(right.x > .11f)
        assertEquals(.12f / 2f, right.x / -right.z, .00001f)
        assertEquals(0f, right.y, .00001f)
        val moved = cursor.point
        cursor.offer(2L, eye, head, Offset(12f, 0f), null)
        cursor.flush()
        assertPoint(moved, cursor.point)
    }

    @Test fun relativeGripIgnoresRehitsUntilContactRebases() {
        val plane = ModelMousePlane(Vector3(.01f, 0f, 0f), Vector3(0f, .01f, 0f))
        val cursor = ModelGripCursor(center, center, 0, plane) { _, _, _, _ -> }
        fun sample(time: Long, hit: Vector3?, delta: Offset? = null, wheel: Float = 0f) {
            cursor.offer(time, viewer, Quat(), delta, hit, wheel)
            cursor.flush()
        }

        sample(1, null, Offset(12f, 0f))
        val moved = cursor.point
        val other = center + Vector3(.3f, 0f, 0f)
        sample(2, center)
        sample(3, other)
        assertPoint(moved, cursor.point)

        // A replacement contact establishes a new baseline, then position-only motion works again.
        cursor.clearProjectedPointer()
        sample(4, center)
        assertPoint(moved, cursor.point)
        sample(5, other)
        assertTrue(cursor.point.x > moved.x)

        // After cancellation the device may send positions exclusively in scroll reports.
        val beforeWheel = cursor.point
        cursor.clearProjectedPointer()
        sample(6, center, wheel = 1f)
        assertPoint(beforeWheel * 1.06f, cursor.point)
        sample(7, other, wheel = 1f)
        assertTrue(cursor.point.x / -cursor.point.z > beforeWheel.x / -beforeWheel.z)
    }

    @Test fun handAndMouseUseTheWindowCenterAndPitchWithoutInheritingStaleRoll() {
        val eye = Vector3(.2f, 1.4f, -.3f)
        val forward = Vector3(0f,0f,-1f)
        val up = Vector3(0f,1f,0f)
        val rolledUp = Vector3(.8f,.6f,0f)
        val start = ShellPose(eye + Vector3(.3f,1.8f,-1.1f), EulerAngles(roll=55f).toQuat(), 1.6f)
        val local = Vector3(-.12f,.04f,.08f)
        val grab = start.compose(ShellPose(local)).position
        val travel = Vector3(.32f,.2f,-.08f)
        for (kind in DeskWidgetKind.entries) {
            val hand = ModelSpatialDrag(start.position, grab, start.scale)
            val mouse = ModelSpatialDrag(start.position, grab, start.scale)
            hand.move(travel, eye, start.scale, 1f/90f)
            mouse.point(grab + travel, eye, start.scale, 1f/90f)
            val pose = hand.alignedPose(start, start.scale, kind.designTurn) {
                ModelSpatialDrag.facing(it,eye,forward,rolledUp,standardUp=true)
            }
            val fromMouse = mouse.alignedPose(start, start.scale, kind.designTurn) {
                ModelSpatialDrag.facing(it,eye,forward,rolledUp,standardUp=true)
            }
            assertPoint(pose.position, fromMouse.position)
            assertPoint(pose.rotation.rotateVector(up), fromMouse.rotation.rotateVector(up))
            assertPoint(hand.position, pose.position)
            val untilted = pose.rotation.times(EulerAngles(yaw=if(kind==DeskWidgetKind.NOTEBOOK) -30f else 0f).toQuat())
            assertEquals(0f, untilted.rotateVector(Vector3(1f,0f,0f)).y, .00001f)
            val front = untilted.rotateVector(Vector3(0f,0f,1f))
            assertTrue(front.y < -.5f) // A high handle pitches down like a high Guest title.
            assertPoint(ModelSpatialDrag.facing(hand.position,eye,forward,up)!!.rotateVector(Vector3(0f,0f,1f)), front)
        }
    }

    @Test fun pullingFromBehindAnOffCenterGripNeverMovesAWindowOrWidgetAway() {
        val initial = ShellPose(Vector3(0f,0f,-.65f),EulerAngles(yaw=-55f).toQuat())
        val hit = initial.position + Vector3(.14f,.02f,.05f)
        val eye = Vector3.ZERO
        val pivot = Vector3(0f,-.02f,.08f)
        val ray = (hit-pivot)/(hit-pivot).length()
        val first = ModelSpatialDepth.Sample(pivot+ray*.84f,pivot)
        // Same pickup in a Guest window and in the three solid handles, including the notebook's art turn.
        for (kind in listOf(null) + DeskWidgetKind.entries) {
            val motion = ModelSpatialDrag(initial.position,hit,1f,first)
            var pose=initial
            var distance = (initial.position-eye).length()
            repeat(32) { frame ->
                val sample=first.copy(hand=pivot+ray*(.84f-(frame+1)*.006f))
                motion.move(ray*.018f,eye,1f,1f/90f,sample)
                pose=motion.alignedPose(pose,1f,kind?.designTurn) {
                    ModelSpatialDrag.facing(it,eye,Vector3(0f,0f,-1f),Vector3(0f,1f,0f),standardUp=kind!=null)
                }
                val next=(pose.position-eye).length()
                assertTrue("$kind frame $frame: $distance -> $next",next<=distance+.000001f)
                distance=next
            }
            assertTrue(distance<(initial.position-eye).length()-.04f)
        }
    }

    @Test fun lateAndReacquiredHandIgnoreSdkHitDepthUntilAPhysicalPull() {
        val pivot=Vector3.ZERO
        val grab=Vector3(0f,0f,-.94f)
        fun sample(reach: Float?)=ModelSpatialDepth.Sample(reach?.let { Vector3(0f,0f,-it) },pivot)
        val motion=ModelSpatialDrag(grab,grab,1f,sample(null))
        for(reach in listOf(null,.55f,null,.76f)) {
            motion.move(Vector3(0f,0f,-.5f),viewer,1f,1f/90f,sample(reach))
            assertPoint(grab,motion.position)
        }
        motion.move(Vector3.ZERO,viewer,1f,1f/90f,sample(.72f))
        assertTrue(motion.position.z>grab.z)
    }

    @Test fun pullingWhileLeaningBackDoesNotAmplifyHeadTravelAsAnOutwardPush() {
        val grab=Vector3(0f,0f,-1.2f)
        var pivot=viewer
        fun sample(reach: Float) = ModelSpatialDepth.Sample(pivot+Vector3(0f,0f,-reach),pivot)
        val motion=ModelSpatialDrag(grab,grab,1f,sample(.65f))
        var previous=1.2f
        repeat(24) { i ->
            val shift=Vector3(0f,0f,.008f)
            pivot+=shift
            motion.move(shift,pivot,1f,1f/90f,sample(.65f-i*.003f))
            val distance=pivot.z-motion.position.z
            assertTrue("frame $i: $previous -> $distance",distance<=previous+.000001f)
            previous=distance
        }
        assertTrue(previous<1.18f)
    }

    @Test fun pickingUpInsideTheNearLimitDoesNotSnapOutAndPushingBackStillWorks() {
        val grab=Vector3(0f,0f,-.34f)
        val motion=ModelSpatialDrag(grab,grab,1f)
        motion.move(Vector3(0f,0f,.03f),viewer,1f,1f/90f)
        assertPoint(grab,motion.position)
        repeat(24) { motion.move(Vector3(0f,0f,-.022f),viewer,1f,1f/90f) }
        assertTrue(-motion.position.z>ModelWindowLimits.MIN_DISTANCE_M)
        repeat(15) {
            motion.move(Vector3(0f,0f,.025f),viewer,1f,1f/90f)
            assertTrue(-motion.position.z>=ModelWindowLimits.MIN_DISTANCE_M-.000001f)
        }
    }

    private fun assertPoint(expected: Vector3, actual: Vector3) {
        assertEquals(expected.x, actual.x, .00001f)
        assertEquals(expected.y, actual.y, .00001f)
        assertEquals(expected.z, actual.z, .00001f)
    }
}
