package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

private fun Vector3.finitePosition() = x.isFinite() && y.isFinite() && z.isFinite()

/** A view aperture intersected with a receiver plane, without a 3D cone, grid or perspective divide. */
internal class ModelOcclusionProjection(eye: Vector3,origin: Vector3,u: Vector3,v: Vector3,halfWidth: Float,halfHeight: Float,
    outline: List<Offset>? = null) {
    private val edgeCount=outline?.size ?: 4
    private val depthPlane=edgeCount+1
    private val planeCount=depthPlane+1
    private val planes=FloatArray(planeCount*3)
    private val valid=abs(eye.z)>.00001f && halfWidth>0 && halfHeight>0 &&
        eye.finitePosition() && origin.finitePosition() && u.finitePosition() && v.finitePosition()
    init {
        val sign=if(eye.z>=0)1f else -1f
        // D, Nx, Ny describe intersection coordinates (Nx/D, Ny/D) at the aperture.
        val dOffset=edgeCount*3
        planes[dOffset]=-sign*u.z
        planes[dOffset+1]=-sign*v.z
        planes[dOffset+2]=sign*(eye.z-origin.z)
        val ux=sign*(eye.z*u.x-eye.x*u.z)
        val vx=sign*(eye.z*v.x-eye.x*v.z)
        val ox=sign*(eye.z*origin.x-eye.x*origin.z)
        val uy=sign*(eye.z*u.y-eye.y*u.z)
        val vy=sign*(eye.z*v.y-eye.y*v.z)
        val oy=sign*(eye.z*origin.y-eye.y*origin.z)
        if(outline==null) {
            fun axis(i: Int,nx: Float,ny: Float) {
                val d=planes[dOffset+i]
                planes[i]=halfWidth*d+nx
                planes[3+i]=halfWidth*d-nx
                planes[6+i]=halfHeight*d+ny
                planes[9+i]=halfHeight*d-ny
            }
            axis(0,ux,uy)
            axis(1,vx,vy)
            axis(2,ox,oy)
        } else {
            // A normalized convex outline may be supplied in either winding.
            var signedArea=0f
            for(i in outline.indices) {
                val a=outline[i];val b=outline[(i+1)%edgeCount]
                signedArea+=a.x*b.y-a.y*b.x
            }
            val winding=if(signedArea>=0f)1f else -1f
            for(i in outline.indices) {
                val a=outline[i];val b=outline[(i+1)%edgeCount]
                val dx=b.x-a.x;val dy=b.y-a.y
                val constant=dy*(a.x-.5f)-dx*(a.y-.5f)
                planes[i*3]=winding*(dx*uy-dy*ux+constant*planes[dOffset])
                planes[i*3+1]=winding*(dx*vy-dy*vx+constant*planes[dOffset+1])
                planes[i*3+2]=winding*(dx*oy-dy*ox+constant*planes[dOffset+2])
            }
        }
        planes[dOffset+2]-=.000001f
        // sign*p.z >= 0 means the receiver is in front of the aperture, between it and the eye.
        planes[depthPlane*3]=sign*u.z;planes[depthPlane*3+1]=sign*v.z;planes[depthPlane*3+2]=sign*origin.z
    }
    fun region(receiverInFront: Boolean?): ModelOverlapRegion {
        if(!valid)return ModelOverlapRegion.EMPTY
        val lastPlane=if(receiverInFront==null)depthPlane-1 else depthPlane
        var fullyInside=true
        // Reject disjoint quads and share fully-covered rectangles without allocating clipping buffers.
        for(plane in lastPlane downTo 0) {
            val flip=if(plane==depthPlane && receiverInFront==false)-1f else 1f
            val a=planes[plane*3]*flip;val b=planes[plane*3+1]*flip
            val c=planes[plane*3+2]*flip-if(plane==depthPlane && receiverInFront==false).00001f else 0f
            if(maxOf(c,c+a,c+b,c+a+b)<0f)return ModelOverlapRegion.EMPTY
            if(minOf(c,c+a,c+b,c+a+b)<0f)fullyInside=false
        }
        if(fullyInside)return ModelOverlapRegion.FULL
        var input=FloatArray((4+2*planeCount)*2)
        var output=FloatArray(input.size)
        input[2]=1f;input[4]=1f;input[5]=1f;input[7]=1f
        var count=4
        for(plane in 0..lastPlane) {
            val flip=if(plane==depthPlane && receiverInFront==false)-1f else 1f
            val a=planes[plane*3]*flip;val b=planes[plane*3+1]*flip;val c=planes[plane*3+2]*flip-if(plane==depthPlane && receiverInFront==false).00001f else 0f
            var ax=input[(count-1)*2];var ay=input[(count-1)*2+1];var da=a*ax+b*ay+c
            var next=0
            for(i in 0 until count) {
                val bx=input[i*2];val by=input[i*2+1];val db=a*bx+b*by+c
                if((da>=0)!=(db>=0)) {
                    val t=da/(da-db)
                    output[next*2]=ax+(bx-ax)*t;output[next*2+1]=ay+(by-ay)*t;next++
                }
                if(db>=0) {output[next*2]=bx;output[next*2+1]=by;next++}
                ax=bx;ay=by;da=db
            }
            if(next<3)return ModelOverlapRegion.EMPTY
            val swap=input;input=output;output=swap;count=next
        }
        return ModelOverlapRegion.create(input.copyOf(count*2))
    }
}

internal class ModelOverlapRegion private constructor(val vertices: FloatArray,val area: Float,val centerX: Float,val centerY: Float) {
    fun contains(x: Float,y: Float): Boolean {
        for(i in vertices.indices step 2) {
            val j=(i+2)%vertices.size
            if((vertices[j]-vertices[i])*(y-vertices[i+1])-(vertices[j+1]-vertices[i+1])*(x-vertices[i])<-.000001f)return false
        }
        return vertices.isNotEmpty()
    }
    companion object {
        val EMPTY=ModelOverlapRegion(floatArrayOf(),0f,0f,0f)
        val FULL=ModelOverlapRegion(floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f),1f,.5f,.5f)
        fun create(vertices: FloatArray): ModelOverlapRegion {
            var twiceArea=0.0;var x=0.0;var y=0.0
            for(i in vertices.indices step 2) {
                val j=(i+2)%vertices.size
                val cross=vertices[i].toDouble()*vertices[j+1]-vertices[j].toDouble()*vertices[i+1]
                twiceArea+=cross;x+=(vertices[i]+vertices[j])*cross;y+=(vertices[i+1]+vertices[j+1])*cross
            }
            if(twiceArea<=1e-10)return EMPTY
            return ModelOverlapRegion(vertices,(twiceArea*.5).toFloat().coerceIn(0f,1f),(x/(3*twiceArea)).toFloat(),(y/(3*twiceArea)).toFloat())
        }
        fun unionCoverage(regions: List<ModelOverlapRegion>): Float {
            if(regions.isEmpty())return 0f
            if(regions.any {it===FULL})return 1f
            if(regions.size==1)return regions[0].area
            // Only the multi-source union uses a bounded raster; pair detection and local coverage are exact.
            var covered=0
            for(y in 0 until 18)for(x in 0 until 32)if(regions.any {it.contains((x+.5f)/32,(y+.5f)/18)})covered++
            return covered/(32f*18f)
        }
    }
}
