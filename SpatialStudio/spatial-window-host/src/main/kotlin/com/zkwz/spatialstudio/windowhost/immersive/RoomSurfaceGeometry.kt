package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import kotlin.math.abs

/** Rigid back face in the unscaled logical root's local coordinates (+Z points out of the front). */
internal data class RoomContactBounds(val min: Vector3, val max: Vector3)

/** A detected triangle mesh, flattened once per SDK anchor update, not once per input sample. */
internal class RoomSurfaceGeometry private constructor(
    private val origin: Vector3, private val normal: Vector3, private val u: Vector3, private val v: Vector3,
    private val horizontal: Boolean, private val xy: FloatArray, private val faces: IntArray, private val edges: IntArray,
    private val minU: Float, private val maxU: Float, private val minV: Float, private val maxV: Float,
) {
    data class Contact(val pose: ShellPose, val distance: Float)

    fun contact(free: ShellPose, bounds: RoomContactBounds, eye: Vector3, reach: Float): Contact? {
        val n = if (horizontal || Vector3.dot(normal, eye-origin) >= 0f) normal else -normal
        // Evaluate the actual supporting face after orientation, not the root/pivot or a guessed depth.
        val gap = Vector3.dot(free.position-origin,n) + bounds.min.z*free.scale
        if (abs(gap) > reach) return null
        val previousRight=free.rotation.rotateVector(RIGHT)
        var right=if (horizontal) previousRight - n*Vector3.dot(n,previousRight) else Vector3.cross(UP,n)
        if (right.length() < 1e-4f) {
            right=Vector3.cross(free.position-eye,n)
            if (right.length() < 1e-4f) right = u
        }
        right = right.normalize()
        val top = Vector3.cross(n,right)
        val position = free.position - n*gap
        if (!coversFace(position,right,top,bounds,free.scale)) return null
        return Contact(ShellPose(position,ModelSpatialDrag.rotationFromBasis(right,top,n),free.scale),abs(gap))
    }
    fun supports(pose: ShellPose,bounds: RoomContactBounds): Boolean {
        val right=pose.rotation.rotateVector(RIGHT); val top=pose.rotation.rotateVector(UP)
        val back=Vector3.cross(right,top)
        val center=pose.position+back*(bounds.min.z*pose.scale)
        val slope=abs(Vector3.dot(right,normal))*maxOf(abs(bounds.min.x),abs(bounds.max.x)) +
            abs(Vector3.dot(top,normal))*maxOf(abs(bounds.min.y),abs(bounds.max.y))
        return abs(Vector3.dot(center-origin,normal))+slope*pose.scale <= .004f &&
            coversFace(center,right,top,bounds,pose.scale)
    }
    private fun coversFace(position: Vector3,right: Vector3,top: Vector3,bounds: RoomContactBounds,scale: Float): Boolean {
        val localCenter = (bounds.min+bounds.max)*(.5f*scale)
        val center = position-origin + right*localCenter.x + top*localCenter.y
        val cx = Vector3.dot(center,u); val cy = Vector3.dot(center,v)
        val rx = Vector3.dot(right,u); val ry = Vector3.dot(right,v)
        val tx = Vector3.dot(top,u); val ty = Vector3.dot(top,v)
        val hw = (bounds.max.x-bounds.min.x)*(.5f*scale)
        val hh = (bounds.max.y-bounds.min.y)*(.5f*scale)
        return covers(cx,cy,rx,ry,tx,ty,hw,hh)
    }

    /** The rectangle center must lie in the triangulation and no true mesh boundary may enter its interior.
     * Unlike a bounding box or four corner tests this also rejects holes, notches and disconnected islands. */
    private fun covers(cx: Float, cy: Float, rx: Float, ry: Float, tx: Float, ty: Float, hw: Float, hh: Float): Boolean {
        val extentU=abs(rx)*hw+abs(tx)*hh; val extentV=abs(ry)*hw+abs(ty)*hh
        if (cx-extentU<minU || cx+extentU>maxU || cy-extentV<minV || cy+extentV>maxV) return false
        var inside = false
        for (i in faces.indices step 3) {
            val a=faces[i]*2; val b=faces[i+1]*2; val c=faces[i+2]*2
            val ab=(xy[b]-xy[a])*(cy-xy[a+1])-(xy[b+1]-xy[a+1])*(cx-xy[a])
            val bc=(xy[c]-xy[b])*(cy-xy[b+1])-(xy[c+1]-xy[b+1])*(cx-xy[b])
            val ca=(xy[a]-xy[c])*(cy-xy[c+1])-(xy[a+1]-xy[c+1])*(cx-xy[c])
            if (ab+bc+ca != 0f && (minOf(ab,bc,ca)>=0f || maxOf(ab,bc,ca)<=0f)) { inside=true; break }
        }
        if (!inside) return false
        for (i in edges.indices step 2) {
            val a=edges[i]*2; val b=edges[i+1]*2
            val x=(xy[a]+xy[b])*.5f-cx; val y=(xy[a+1]+xy[b+1])*.5f-cy
            val dx=(xy[b]-xy[a])*.5f; val dy=(xy[b+1]-xy[a+1])*.5f
            val mx=x*rx+y*ry; val my=x*tx+y*ty
            val vx=dx*rx+dy*ry; val vy=dx*tx+dy*ty
            if (abs(mx)<hw+abs(vx) && abs(my)<hh+abs(vy) && abs(mx*vy-my*vx)<hw*abs(vy)+hh*abs(vx)) return false
        }
        return true
    }

    companion object {
        private val UP = Vector3(0f,1f,0f)
        private val RIGHT = Vector3(1f,0f,0f)
        fun from(anchor: PlaneAnchor, owner: Entity): RoomSurfaceGeometry? {
            if (anchor.semantics==SemanticLabelType.OPENING || anchor.semantics==SemanticLabelType.VIRTUAL_WALL) return null
            val horizontal = when (anchor.planeOrientation) {
                PlaneOrientation.HORIZONTAL_UPWARD -> true
                PlaneOrientation.VERTICAL -> false
                else -> return null
            }
            val faces = anchor.indices.toIntArray()
            if (faces.size<3 || faces.size%3!=0) return null
            val transform = anchor.transform
            val rotation = transform.rotation.toQuat()
            val points = anchor.vertices.map { owner.convertPositionFrom(transform.position+rotation.rotateVector(it*transform.scale),null) }
            if (faces.any { it !in points.indices }) return null
            for (i in faces.indices step 3) {
                val a = points[faces[i]]; val edge = points[faces[i+1]]-a
                val cross = Vector3.cross(edge,points[faces[i+2]]-a)
                if (cross.length() < 1e-8f) continue
                val n = cross.normalize().let { if (horizontal && it.y < 0f) -it else it }
                val u = edge.normalize(); val v = Vector3.cross(n,u)
                val xy = FloatArray(points.size*2)
                var minU=0f; var maxU=0f; var minV=0f; var maxV=0f
                points.forEachIndexed { k,p ->
                    val relative=p-a; val x=Vector3.dot(relative,u); val y=Vector3.dot(relative,v)
                    xy[k*2]=x; xy[k*2+1]=y
                    minU=minOf(minU,x); maxU=maxOf(maxU,x); minV=minOf(minV,y); maxV=maxOf(maxV,y)
                }
                val boundary = mutableSetOf<Long>()
                // Shared triangle edges cancel; weld identical vertex positions across mesh seams.
                val canonical = HashMap<Vector3,Int>()
                val vertex = IntArray(points.size) { k -> canonical.getOrPut(points[k]) { k } }
                for (j in faces.indices step 3) for (k in 0..2) {
                    val first=vertex[faces[j+k]]; val second=vertex[faces[j+(k+1)%3]]
                    val pair=(minOf(first,second).toLong() shl 32) or maxOf(first,second).toLong()
                    if (!boundary.add(pair)) boundary.remove(pair)
                }
                val edges=IntArray(boundary.size*2); var k=0
                boundary.forEach { pair -> edges[k++]=(pair ushr 32).toInt(); edges[k++]=pair.toInt() }
                return RoomSurfaceGeometry(a,n,u,v,horizontal,xy,faces,edges,minU,maxU,minV,maxV)
            }
            return null
        }
    }
}
