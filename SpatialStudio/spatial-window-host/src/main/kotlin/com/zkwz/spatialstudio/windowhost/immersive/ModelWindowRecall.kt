package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Where an explicitly recalled window goes inside the shared head-local comfort view. */
internal enum class ModelWindowRecall(pitchDegrees: Float) {
    FRONT(0f),
    BELOW(25f);

    private val pitch = pitchDegrees * PI.toFloat() / 180f
    fun frontOffset(distance: Float) = Vector3(0f, -sin(pitch) * distance, -cos(pitch) * distance)

    companion object {
        private val horizontal = tan(40f * PI.toFloat() / 180f)
        private val vertical = tan(35f * PI.toFloat() / 180f)

        fun outsideView(headLocal: Vector3): Boolean = headLocal.z >= 0f ||
            abs(headLocal.x) >= -headLocal.z * horizontal || abs(headLocal.y) >= -headLocal.z * vertical

        /** Normalize the owner-local direction, preserving distance under a scaled owner. */
        fun recentered(previous: Vector3, eye: Vector3, front: Vector3): Vector3 =
            eye + front * (length(previous - eye) / length(front))

        private fun length(value: Vector3) = sqrt(value.x * value.x + value.y * value.y + value.z * value.z)
    }
}
