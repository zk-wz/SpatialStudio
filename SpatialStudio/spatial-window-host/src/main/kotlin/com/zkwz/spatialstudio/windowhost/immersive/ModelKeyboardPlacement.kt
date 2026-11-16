package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Head-local rectangular comfort FOV; independent of the display's physical projection. */
internal object ModelKeyboardPlacement {
    const val REFERENCE_DISTANCE=.45f
    const val INITIAL_DISTANCE=.9f
    private val horizontal=tan(40f*PI.toFloat()/180f)
    private val vertical=tan(35f*PI.toFloat()/180f)
    private val pitch=25f*PI.toFloat()/180f

    fun outsideView(headLocal: Vector3): Boolean = headLocal.z>=0f ||
        abs(headLocal.x)>-headLocal.z*horizontal || abs(headLocal.y)>-headLocal.z*vertical

    fun frontOffset(distance: Float)=Vector3(0f,-sin(pitch)*distance,-cos(pitch)*distance)

    /** Normalize the owner-local direction, preserving distance even under an owner transform. */
    fun recentered(previous: Vector3,eye: Vector3,front: Vector3): Vector3 =
        eye+front*(length(previous-eye)/length(front))

    private fun length(value: Vector3)=sqrt(value.x*value.x+value.y*value.y+value.z*value.z)
}
