package com.zkwz.spatialstudio.windowhost

import kotlin.math.*

/** Exact affine instances of one right triangle. Positive scales avoid reflected physics hulls. */
internal object ModelHitTriangle {
    data class Point(val x: Float,val y: Float)
    data class Instance(val x: Float,val y: Float,val width: Float,val height: Float,val angle: Float)
    private data class Precise(val x: Double,val y: Double)
    fun partition(a: Point,b: Point,c: Point): List<Instance> = buildList(2) {
        partition(Precise(a.x.toDouble(),a.y.toDouble()),Precise(b.x.toDouble(),b.y.toDouble()),
            Precise(c.x.toDouble(),c.y.toDouble()),this)
    }

    /** Append a fan directly to the caller's reusable buffer, in member-local metres. */
    fun appendFan(polygon: List<Point>,widthM: Float,heightM: Float,out: MutableList<Instance>) {
        if(polygon.size<3)return
        fun local(p: Point)=Precise(((p.x-.5f)*widthM).toDouble(),((p.y-.5f)*heightM).toDouble())
        val first=local(polygon[0])
        var edge=local(polygon[1])
        for(i in 2 until polygon.size) {
            val next=local(polygon[i])
            partition(first,edge,next,out)
            edge=next
        }
    }
    private fun partition(a: Precise,b: Precise,c: Precise,out: MutableList<Instance>) {
        fun length2(p: Precise,q: Precise)=(p.x-q.x).let {it*it}+(p.y-q.y).let {it*it}
        // Rectangular apertures already consist of two right triangles. Preserve their
        // exact right angles instead of bisecting each one and doubling the native leaves.
        fun right(o: Precise, p: Precise, q: Precise) =
            (p.x-o.x)*(q.x-o.x)+(p.y-o.y)*(q.y-o.y)==0.0
        if(right(a,b,c))return instance(a,b,c,out)
        if(right(b,c,a))return instance(b,c,a,out)
        if(right(c,a,b))return instance(c,a,b,out)
        val ab=length2(a,b);val bc=length2(b,c);val ca=length2(c,a)
        val p: Precise;val q: Precise;val r: Precise
        val base=maxOf(ab,bc,ca)
        when(base) {
            ab -> {p=a;q=b;r=c}
            bc -> {p=b;q=c;r=a}
            else -> {p=c;q=a;r=b}
        }
        if(!base.isFinite() || base<=1e-16f)return
        val dx=q.x-p.x;val dy=q.y-p.y
        // The altitude to the longest edge lies on that edge, so neither piece exceeds the triangle.
        val t=((r.x-p.x)*dx+(r.y-p.y)*dy)/base
        val foot=Precise(p.x+dx*t,p.y+dy*t)
        instance(foot,p,r,out)
        instance(foot,r,q,out)
    }
    private fun instance(o: Precise,a: Precise,b: Precise,out: MutableList<Instance>) {
        var ux=a.x-o.x;var uy=a.y-o.y;var vx=b.x-o.x;var vy=b.y-o.y
        if(ux*vy-uy*vx<0f) {val x=ux;val y=uy;ux=vx;uy=vy;vx=x;vy=y}
        val w=hypot(ux,uy);val h=hypot(vx,vy)
        if(!w.isFinite() || !h.isFinite() || w*h<=1e-12f)return
        out.add(Instance(o.x.toFloat(),o.y.toFloat(),w.toFloat(),h.toFloat(),atan2(uy,ux).toFloat()))
    }

    /** One member's collision leaves. A hidden group retains local transforms, not permission to hit. */
    abstract class Pool<T : Any>(private val retained: Int) : AutoCloseable {
        private class Leaf<T>(val target: T) {
            var applied: Instance?=null
            var enabled=false
        }
        private val leaves=ArrayList<Leaf<T>>()
        private var visible=false
        protected abstract fun create(): T
        protected abstract fun transform(target: T,value: Instance)
        protected abstract fun enable(target: T,enabled: Boolean)
        protected abstract fun showGroup(enabled: Boolean)
        protected abstract fun destroy(target: T)

        fun hide() {
            if(visible) {
                showGroup(false)
                visible=false
            }
            trim(retained)
        }

        /** Consume the scratch list. Reserve exact matches before overwriting any changed slots. */
        fun apply(wanted: MutableList<Instance>) {
            var used=0
            var missing=0
            for(i in wanted.indices) {
                val value=wanted[i]
                var match=used
                while(match<leaves.size && leaves[match].applied!=value)match++
                if(match==leaves.size)wanted[missing++]=value
                else activate(used++,match,value)
            }
            for(i in 0 until missing) {
                var slot=used
                // On a return from suspension keep the displaced layout if there is room.
                // Ordinary tracking changes reuse the live slots without growing a second set.
                if(!visible) {
                    while(slot<leaves.size && leaves[slot].enabled)slot++
                    if(slot==leaves.size && leaves.size>=retained)slot=used
                }
                if(slot==leaves.size)leaves.add(Leaf(create()))
                activate(used++,slot,wanted[i])
            }
            trim(used+retained)
            for(i in used until leaves.size) {
                val leaf=leaves[i]
                if(leaf.enabled) {
                    enable(leaf.target,false)
                    leaf.enabled=false
                }
            }
            if(!visible) {
                showGroup(true)
                visible=true
            }
        }
        private fun activate(index: Int,slot: Int,value: Instance) {
            val leaf=leaves[slot]
            if(index!=slot) {
                leaves[slot]=leaves[index]
                leaves[index]=leaf
            }
            if(leaf.applied!=value) {
                transform(leaf.target,value)
                leaf.applied=value
            }
            if(!leaf.enabled) {
                enable(leaf.target,true)
                leaf.enabled=true
            }
        }
        private fun trim(limit: Int) {
            while(leaves.size>limit)destroy(leaves.removeAt(leaves.lastIndex).target)
        }
        override fun close()=trim(0)
    }
}
