package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.Ids
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class ShellAccessoriesTest {
    private val parentPose = ShellPose(
        Vector3(.6f, -.2f, 1.4f),
        Quat(Vector3(0f, 1f, 0f), PI.toFloat() / 5f),
        1.25f,
    )
    private val windowPose = ShellPose(
        Vector3(1.05f, -.15f, 1.1f),
        Quat(Vector3(.2f, 1f, -.1f).normalize(), .4f),
        .8f,
    )


    @Test fun flexMeasuresRelativeFromTheRealOwnerPose() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        assertTrue(accessories.setPolicy(tool, ShellAccessoryPolicy.FLEX, parentPose, windowPose))
        val binding = accessories.binding(tool)!!
        assertEquals(ShellAccessoryPolicy.FLEX, binding!!.policy)
        assertPose(parentPose.relative(windowPose), binding.relativePose)
        assertEquals(windowPose, binding.anchorPose)
        // Switching to FLEX never moves the tool: the composed target is the current pose.
        assertPose(windowPose, binding.let { parentPose.compose(it.relativePose) })
    }

    @Test fun detachedKeepsTheLogicalOwnerWithoutClaimingFollow() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose, ShellAccessoryPolicy.FLEX)
        assertTrue(accessories.setPolicy(tool, ShellAccessoryPolicy.DETACHED, parentPose, windowPose))
        val binding = accessories.binding(tool)!!
        assertEquals(source, binding!!.owner)
        assertNull(ShellAccessoryPoseRules.logicalTarget(binding, parentPose))
        assertNull(ShellAccessoryPoseRules.presented(binding, parentPose, manipulating = false))
    }

    @Test fun anchoredDoesNotFollowParentMotion() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        assertTrue(accessories.setPolicy(tool, ShellAccessoryPolicy.ANCHORED, parentPose, windowPose))
        val binding = accessories.binding(tool)!!
        val movedParent = parentPose.copy(position = parentPose.position + Vector3(2f, 0f, 0f))
        assertPose(windowPose, ShellAccessoryPoseRules.presented(binding!!, movedParent, manipulating = false))
        assertPose(windowPose, ShellAccessoryPoseRules.logicalTarget(binding, movedParent))
    }

    @Test fun flexFollowsThePresentedParentButNeverDuringTheToolDrag() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        accessories.setPolicy(tool, ShellAccessoryPolicy.FLEX, parentPose, windowPose)
        val binding = accessories.binding(tool)!!
        val movedParent = parentPose.compose(
            ShellPose(Vector3(.3f, .1f, -.2f), Quat(Vector3(1f, 0f, 0f), .3f), 1.1f),
        )
        val expected = movedParent.compose(binding!!.relativePose)
        assertPose(expected, ShellAccessoryPoseRules.presented(binding, movedParent, manipulating = false))
        assertNull(ShellAccessoryPoseRules.presented(binding, movedParent, manipulating = true))
    }

    @Test fun releasedFlexUsesTheNewRealRelativePose() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        accessories.setPolicy(tool, ShellAccessoryPolicy.FLEX, parentPose, windowPose)
        val dragged = windowPose.copy(
            position = windowPose.position + Vector3(-.35f, .2f, .15f),
            rotation = windowPose.rotation.times(Quat(Vector3(0f, 1f, 0f), .6f)).normalize(),
            scale = 1.1f,
        )
        val binding = accessories.binding(tool)!!
        val relative = ShellAccessoryPoseRules.releasedRelative(binding!!, parentPose, dragged)!!
        assertTrue(accessories.updatePoses(tool, relativePose = relative))
        val updated = accessories.binding(tool)!!
        assertPose(dragged, parentPose.compose(updated!!.relativePose))
        val movedParent = parentPose.copy(position = parentPose.position + Vector3(0f, .4f, 0f))
        assertPose(
            movedParent.compose(updated.relativePose),
            ShellAccessoryPoseRules.logicalTarget(updated, movedParent),
        )
    }

    @Test fun flexNeverInventsAnOwnerPose() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose, ShellAccessoryPolicy.FLEX)
        val binding = accessories.binding(tool)!!
        assertNull(ShellAccessoryPoseRules.logicalTarget(binding, null))
        assertNull(ShellAccessoryPoseRules.presented(binding, null, manipulating = false))
    }

    @Test fun releasedAnchoredCapturesTheActualReleasePose() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        accessories.setPolicy(tool, ShellAccessoryPolicy.ANCHORED, parentPose, windowPose)
        val parked = windowPose.copy(position = windowPose.position + Vector3(.5f, 0f, -.4f))
        val binding = accessories.binding(tool)!!
        val anchor = ShellAccessoryPoseRules.releasedAnchor(binding!!, parked)!!
        assertTrue(accessories.updatePoses(tool, anchorPose = anchor))
        assertEquals(parked, accessories.binding(tool)!!.anchorPose)
    }

    @Test fun sourceCloseDropsTheOwnerButTheToolCanBecomeAnOrphanAnchor() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        accessories.remove(source)
        assertNull(accessories.binding(tool))
        // The independent window keeps its policy choices without the dead owner.
        assertTrue(accessories.setPolicy(tool, ShellAccessoryPolicy.ANCHORED, ownerPose = null, windowPose = windowPose))
        val binding = accessories.binding(tool)!!
        assertNull(binding!!.owner)
        assertEquals(ShellAccessoryPolicy.ANCHORED, binding.policy)
        assertEquals(windowPose, binding.anchorPose)
        // The surviving independent window keeps presenting the captured Stage anchor.
        assertPose(windowPose, ShellAccessoryPoseRules.presented(binding, parentPose, manipulating = false))
        assertPose(windowPose, ShellAccessoryPoseRules.logicalTarget(binding, parentPose))
        // Following and reattaching are genuinely unavailable without an owner.
        assertFalse(accessories.setPolicy(tool, ShellAccessoryPolicy.FLEX, ownerPose = null, windowPose = windowPose))
    }

    @Test fun sourceCloseKeepsOtherToolsAndTheirOwners() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val other = Ids.newWindowId()
        val first = Ids.newWindowId()
        val second = Ids.newWindowId()
        accessories.detach(first, source, windowPose, parentPose)
        accessories.detach(second, other, windowPose, parentPose)
        accessories.remove(source)
        assertNull(accessories.binding(first))
        assertEquals(other, checkNotNull(accessories.binding(second)).owner)
    }

    @Test fun closingTheToolForgetsOnlyThatTool() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val first = Ids.newWindowId()
        val second = Ids.newWindowId()
        accessories.detach(first, source, windowPose, parentPose)
        accessories.detach(second, source, windowPose, parentPose)
        accessories.attached(first)
        assertNull(accessories.binding(first))
        assertEquals(source, checkNotNull(accessories.binding(second)).owner)
    }

    @Test fun invalidPosesAreRejectedWithoutPublishing() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        assertFalse(accessories.detach(tool, source, windowPose.copy(scale = 0f), parentPose))
        assertFalse(accessories.detach(tool, source, windowPose.copy(scale = Float.NaN), parentPose))
        assertNull(accessories.binding(tool))
    }

    @Test fun fixedIsNotStoredAsALiveBinding() {
        val accessories = ShellAccessories()
        val source = Ids.newWindowId()
        val tool = Ids.newWindowId()
        accessories.detach(tool, source, windowPose, parentPose)
        assertFalse(accessories.setPolicy(tool, ShellAccessoryPolicy.FIXED, parentPose, windowPose))
        assertEquals(ShellAccessoryPolicy.DETACHED, checkNotNull(accessories.binding(tool)).policy)
    }

    @Test fun aWindowCannotBecomeItsOwnSource() {
        val accessories = ShellAccessories()
        val id = Ids.newWindowId()
        assertFalse(accessories.detach(id, id, windowPose, parentPose))
        assertNull(accessories.binding(id))
    }



    private fun assertPose(expected: ShellPose, actual: ShellPose?, epsilon: Float = .0002f) {
        assertNotNull(actual)
        assertEquals("x", expected.position.x, actual!!.position.x, epsilon)
        assertEquals("y", expected.position.y, actual.position.y, epsilon)
        assertEquals("z", expected.position.z, actual.position.z, epsilon)
        assertEquals("scale", expected.scale, actual.scale, epsilon)
        assertTrue("quaternion must match", abs(Quat.dot(expected.rotation, actual.rotation)) > .9999f)
    }
}
