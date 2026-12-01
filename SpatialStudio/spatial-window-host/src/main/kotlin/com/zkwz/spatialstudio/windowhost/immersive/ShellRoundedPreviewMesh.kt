package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/** One deformable mesh per preview; physical circular corners do not stretch with its aspect. */
internal class ShellRoundedPreviewMesh : AutoCloseable {
    private data class Shape(val width: Float,val height: Float,val radius: Float)
    private var shape: Shape?=null
    private var mesh: MeshResource?=null
    private var material: Material?=null

    val ready get()=mesh!=null
    fun update(entity: Entity,width: Float,height: Float,radius: Float,face: Material): Boolean {
        val next=Shape(width,height,radius.coerceIn(0f,min(width,height)/2f))
        if(next==shape && material===face)return false
        val old=mesh
        if(next!=shape) {
            val model=roundedPreviewModel(next.width,next.height,next.radius)
            if(old!=null && old.replaceWithMeshModel(model))mesh=old
            else mesh=MeshResource.createWithMeshModel(model,name="window-rounded-preview").also {it.toGlobal()}
            shape=next
        }
        val component=entity.components.get<ModelComponent>()
        if(component!=null && material===face)component.mesh=checkNotNull(mesh)
        else entity.components.set(ModelComponent(checkNotNull(mesh),face))
        if(old!==mesh)old?.close()
        material=face
        return true
    }
    override fun close() {mesh?.close();mesh=null}
}

/** Remap the rounded silhouette onto the rectangular texture rim. Every rounded corner has
 * an explicit vertex at the corresponding square UV corner, so no perimeter triangle cuts
 * diagonally across the rim texture. Mirror the same canonical arc for exactly symmetric corners. */
internal fun roundedPreviewModel(width: Float,height: Float,radius: Float): MeshModel {
    val hw=width/2f;val hh=height/2f
    val r=radius.coerceIn(0f,min(hw,hh))
    val halfSegments=8
    val cornerSegments=halfSegments*2
    // Find the ray through the square's corner in physical coordinates: x/hw == y/hh.
    // Radius cancels from this equation, so the split is stable throughout resize.
    var low=0.0
    var high=PI/2.0
    repeat(24) {
        val mid=(low+high)*.5
        if((1.0-cos(mid))/hw<(1.0-sin(mid))/hh)low=mid else high=mid
    }
    val split=(low+high)*.5
    val arc=List(cornerSegments+1) {i ->
        val angle=if(i<=halfSegments)split*i/halfSegments
            else split+(PI/2.0-split)*(i-halfSegments)/halfSegments
        val x=(hw-r+r*cos(angle)).toFloat().coerceIn(0f,hw)
        val y=(hh-r+r*sin(angle)).toFloat().coerceIn(0f,hh)
        val u=when {
            i<=halfSegments -> 1f
            else -> (.5f+.5f*(x/hw)/(y/hh)).coerceIn(.5f,1f)
        }
        val v=when {
            i>=halfSegments -> 0f
            else -> (.5f-.5f*(y/hh)/(x/hw)).coerceIn(0f,.5f)
        }
        Vector3(x/width,y/height,0f) to Vector2(u,v)
    }
    val positions=ArrayList<Vector3>(1+4*arc.size)
    val uv=ArrayList<Vector2>(1+4*arc.size)
    positions+=Vector3.ZERO;uv+=Vector2(.5f,.5f)
    for(corner in 0..3) {
        val sx=if(corner==0 || corner==3)1f else -1f
        val sy=if(corner<2)1f else -1f
        for(i in 0..cornerSegments) {
            val (point,tex)=arc[if(corner%2==0)i else cornerSegments-i]
            positions+=Vector3(sx*point.x,sy*point.y,0f)
            uv+=Vector2(if(sx>0f)tex.x else 1f-tex.x,if(sy>0f)tex.y else 1f-tex.y)
        }
    }
    val indices=ArrayList<Int>(3*(positions.size-1))
    for(i in 1 until positions.size) {indices+=0;indices+=i;indices+=if(i==positions.lastIndex)1 else i+1}
    return MeshModel(positions,indices,uv0=uv)
}
