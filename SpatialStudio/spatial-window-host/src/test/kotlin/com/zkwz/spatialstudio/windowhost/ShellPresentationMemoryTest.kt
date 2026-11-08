package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellPresentationMemoryTest {
    private val reference = ShellStageReference(Vector3(1f, 2f, 3f), EulerAngles(0f, 90f, 0f).toQuat())
    private val memory = ShellPresentationMemory(Vector3(0f, 0f, -1f), EulerAngles(10f, 20f, 0f),
        1000f, reference, referenceDistance = 1.5f, visualScale = .8f, distanceScaleBase = 1.1f)

    @Test fun sameStageReferenceKeepsTheStageLocalPoseExactly() {
        val resolved = memory.resolve(reference.position, reference.rotation, reference.scale)
        assertEquals(memory.position.x, resolved.position.x, 1e-6f)
        assertEquals(memory.position.y, resolved.position.y, 1e-6f)
        assertEquals(memory.position.z, resolved.position.z, 1e-6f)
        assertEquals(memory.visualScale, resolved.scale, 1e-6f)
    }

    @Test fun anotherStageProjectsTheSameWorldPoseWithoutUsingTheOldStageLocalVector() {
        val owner = ShellPose(Vector3(-3f, 0f, 4f), EulerAngles(0f, -35f, 0f).toQuat())
        val world = ShellPose(reference.position, reference.rotation, reference.scale)
            .compose(ShellPose(memory.position, memory.rotation.toQuat(), memory.visualScale))
        val expected = owner.relative(world)
        val resolved = memory.resolve(owner.position, owner.rotation, owner.scale)
        assertEquals(expected.position.x, resolved.position.x, 1e-4f)
        assertEquals(expected.position.y, resolved.position.y, 1e-4f)
        assertEquals(expected.position.z, resolved.position.z, 1e-4f)
        assertEquals(expected.rotation.x, resolved.rotation.x, 1e-4f)
        assertEquals(expected.rotation.y, resolved.rotation.y, 1e-4f)
        assertEquals(expected.rotation.z, resolved.rotation.z, 1e-4f)
        assertEquals(expected.rotation.w, resolved.rotation.w, 1e-4f)
        assertEquals(memory.visualScale, resolved.scale, 1e-6f)
    }

    @Test fun scaledStageRestoresTheSameWorldPoseIncludingScale() {
        val owner = ShellPose(Vector3(-3f, 1.5f, 4f), EulerAngles(0f, -35f, 12f).toQuat(), 1.6f)
        val savedWorld = ShellPose(reference.position, reference.rotation, reference.scale)
            .compose(ShellPose(memory.position, memory.rotation.toQuat(), memory.visualScale))
        val resolved = memory.resolve(owner.position, owner.rotation, owner.scale)
        // The owner's own scale is part of the reference change: the local scale must shrink rather
        // than silently resizing the window in world space.
        assertEquals(savedWorld.scale / owner.scale, resolved.scale, 1e-5f)
        val restored = ShellPose(owner.position, owner.rotation, owner.scale)
            .compose(ShellPose(resolved.position, resolved.rotation, resolved.scale))
        assertEquals(savedWorld.position.x, restored.position.x, 1e-4f)
        assertEquals(savedWorld.position.y, restored.position.y, 1e-4f)
        assertEquals(savedWorld.position.z, restored.position.z, 1e-4f)
        assertEquals(0f, savedWorld.rotation.minus(restored.rotation).length(), 1e-4f)
        assertEquals(savedWorld.scale, restored.scale, 1e-5f)
    }

    @Test fun movedStageStillResolvesTheSameWorldDirection() {
        val owner = ShellPose(Vector3(-3f, 0f, 4f), EulerAngles(0f, -35f, 0f).toQuat())
        val resolved = memory.resolve(owner.position, owner.rotation, owner.scale)
        val world = ShellPose(owner.position, owner.rotation, owner.scale)
            .compose(ShellPose(resolved.position, resolved.rotation, resolved.scale))
        val savedWorld = ShellPose(reference.position, reference.rotation, reference.scale)
            .compose(ShellPose(memory.position, memory.rotation.toQuat(), memory.visualScale))
        assertEquals(savedWorld.position.x, world.position.x, 1e-4f)
        assertEquals(savedWorld.position.y, world.position.y, 1e-4f)
        assertEquals(savedWorld.position.z, world.position.z, 1e-4f)
        assertEquals(0f, savedWorld.rotation.minus(world.rotation).length(), 1e-4f)
    }
}
