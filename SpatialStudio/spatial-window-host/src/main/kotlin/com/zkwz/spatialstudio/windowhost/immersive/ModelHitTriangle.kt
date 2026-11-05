package com.zkwz.spatialstudio.windowhost

import kotlin.math.*

/** Exact affine instances of one right triangle. Positive scales avoid reflected physics hulls. */
internal object ModelHitTriangle {
    data class Point(val x: Float,val y: Float)
    data class Instance(val x: Float,val y: Float,val width: Float,val height: Float,val angle: Float)
    private data class Precise(val x: Double,val y: Double)
    fun partition(a: Point,b: Point,c: Point): List<Instance> = partition(
        Precise(a.x.toDouble(),a.y.toDouble()),Precise(b.x.toDouble(),b.y.toDouble()),Precise(c.x.toDouble(),c.y.toDouble()))
    private fun partition(a: Precise,b: Precise,c: Precise): List<Instance> {
        fun length2(p: Precise,q: Precise)=(p.x-q.x).let {it*it}+(p.y-q.y).let {it*it}
        val (p,q,r)=when(maxOf(length2(a,b),length2(b,c),length2(c,a))) {
            length2(a,b) -> Triple(a,b,c)
            length2(b,c) -> Triple(b,c,a)
            else -> Triple(c,a,b)
        }
        val dx=q.x-p.x;val dy=q.y-p.y;val base=dx*dx+dy*dy
        if(!base.isFinite() || base<=1e-16f)return emptyList()
        // The altitude to the longest edge lies on that edge, so neither piece exceeds the triangle.
        val t=((r.x-p.x)*dx+(r.y-p.y)*dy)/base
        val foot=Precise(p.x+dx*t,p.y+dy*t)
        return listOfNotNull(instance(foot,p,r),instance(foot,r,q))
    }
    private fun instance(o: Precise,a: Precise,b: Precise): Instance? {
        var ux=a.x-o.x;var uy=a.y-o.y;var vx=b.x-o.x;var vy=b.y-o.y
        if(ux*vy-uy*vx<0f) {val x=ux;val y=uy;ux=vx;uy=vy;vx=x;vy=y}
        val w=hypot(ux,uy);val h=hypot(vx,vy)
        if(!w.isFinite() || !h.isFinite() || w*h<=1e-12f)return null
        return Instance(o.x.toFloat(),o.y.toFloat(),w.toFloat(),h.toFloat(),atan2(uy,ux).toFloat())
    }
}
