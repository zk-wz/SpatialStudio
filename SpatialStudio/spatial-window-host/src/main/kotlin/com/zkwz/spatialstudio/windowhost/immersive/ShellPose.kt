package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** Complete transform in the explicitly named Stage owner space; compose and relative are inverses. */
internal data class ShellPose(val position: Vector3, val rotation: Quat = Quat(), val scale: Float = 1f) {
    fun compose(local: ShellPose): ShellPose = ShellPose(
        position + rotation.rotateVector(local.position * scale),
        rotation.times(local.rotation).normalize(), scale * local.scale)
    fun relative(world: ShellPose): ShellPose {
        val inverse = rotation.conjugate()
        return ShellPose(inverse.rotateVector(world.position - position) * (1f / scale),
            inverse.times(world.rotation).normalize(), world.scale / scale)
    }
    companion object {
        fun compose(parent: ShellPose, local: ShellPose): ShellPose = parent.compose(local)
        fun relative(parent: ShellPose, world: ShellPose): ShellPose = parent.relative(world)
    }
}

/** One distance/scale frame for initial placement, empty controls and every parameter reprojection. */
internal fun DesktopPreferences.centralReference(eyeHeight: Float): ShellPose =
    ShellPose(Vector3(0f, eyeHeight, -distanceM), scale = presentationScale)
