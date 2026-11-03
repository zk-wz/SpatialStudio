package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** Absolute pointer-ray directions rotate the grabbed window around the observer at a fixed radius. */
internal class ModelMouseOrbit(center: Vector3,start: Vector3,viewer: Vector3) {
    private val startDirection=unit(start-viewer)?:Vector3(0f,0f,-1f)
    private val centerDirection=unit(center-viewer)?:startDirection
    var radius=length(center-viewer).coerceIn(ModelWindowLimits.MIN_DISTANCE_M,ModelWindowLimits.MAX_DISTANCE_M);private set
    var pointer=start;private set
    private var absolute=false
    fun point(value: Vector3) {if(finite(value)) {pointer=value;absolute=true}}
    fun move(delta: Vector3,viewer: Vector3): Vector3 {
        if(!absolute)pointer+=delta
        val direction=unit(pointer-viewer)?:startDirection
        val axis=cross(startDirection,direction)
        val c=dot(startDirection,direction).coerceIn(-1f,1f)
        val rotated=if(c>-.9999f) {
            // Minimal from-to rotation, using its vector form (no Euler wrapping or tangent-plane feedback).
            centerDirection+cross(axis,centerDirection)+cross(axis,cross(axis,centerDirection))/(1f+c)
        } else {
            val perpendicular=unit(cross(startDirection,if(abs(startDirection.x)<.8f)Vector3(1f,0f,0f)else Vector3(0f,1f,0f)))!!
            perpendicular*(2*dot(perpendicular,centerDirection))-centerDirection
        }
        return viewer+(unit(rotated)?:centerDirection)*radius
    }
    fun depth(delta: Float) {radius=(radius+delta).coerceIn(ModelWindowLimits.MIN_DISTANCE_M,ModelWindowLimits.MAX_DISTANCE_M)}
    private fun finite(v: Vector3)=v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
    private fun unit(v: Vector3)=length(v).takeIf {it>.00001f && it.isFinite()}?.let {v/it}
    private fun length(v: Vector3)=sqrt(dot(v,v))
    private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
    private fun cross(a: Vector3,b: Vector3)=Vector3(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x)
}
