package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** A resize gesture keeps its original plane even when the system ray hits a different window. */
internal class ModelGesturePlane(private val origin: Vector3,private val normal: Vector3,start: Vector3,viewer: Vector3) {
    var pointer=start; private set
    private var previous=project(start,viewer)?:start
    fun move(delta: Vector3,viewer: Vector3): Vector3 {
        pointer+=delta
        val next=project(pointer,viewer)?:return Vector3.ZERO
        return (next-previous).also {previous=next}
    }
    private fun project(point: Vector3,viewer: Vector3): Vector3? = intersect(origin,normal,point,viewer)
    companion object {
        fun intersect(origin: Vector3,normal: Vector3,point: Vector3,viewer: Vector3): Vector3? {
            val ray=point-viewer
            val denominator=dot(normal,ray)
            if(abs(denominator)<.00001f)return null
            val t=dot(normal,origin-viewer)/denominator
            if(!t.isFinite() || t<=0f)return null
            return (viewer+ray*t).takeIf {it.x.isFinite() && it.y.isFinite() && it.z.isFinite()}
        }
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
    }
}
