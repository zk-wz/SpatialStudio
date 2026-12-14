package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

/** Read-only samples: reference geometry chooses contact direction; presentation orders contacts. */
internal data class ShellCanopyDragSample(val previews: Map<WindowId,ShellCanopyMember>,
    val presented: Map<WindowId,ShellCanopyMember> = emptyMap())

/** Integer reference rectangles; no pixel, pose, or presentation ownership lives here. */
internal object ShellCanopyPacking {
    fun overlaps(a: ShellCanopyMember,b: ShellCanopyMember): Boolean =
        a.x<b.x+b.width && a.x+a.width>b.x && a.y<b.y+b.height && a.y+a.height>b.y

    /** Restored overlaps use the same finite placement as an ordinary add. */
    fun restore(members: List<ShellCanopyMember>, automatic: Set<WindowId> = emptySet()): List<ShellCanopyMember>? {
        val result=ArrayList<ShellCanopyMember>(members.size)
        for(member in members) {
            val slot = if (member.id !in automatic && result.none { overlaps(it, member) }) member
                else ShellCanopyLayout.place(member, result) ?: return null
            result+=slot
        }
        return result
    }

    fun edit(source: List<ShellCanopyMember>,target: List<ShellCanopyMember>,id: WindowId,
        sample: ShellCanopyDragSample? = null): List<ShellCanopyMember>? {
        val original=source.firstOrNull {it.id==id} ?: return restore(target)
        val destination=target.first {it.id==id}
        return push(source, target, original, destination, sample)
    }

    fun insert(source: List<ShellCanopyMember>, target: List<ShellCanopyMember>, id: WindowId,
        sample: ShellCanopyDragSample?): List<ShellCanopyMember>? {
        val destination = target.first { it.id == id }
        return push(source, target, destination, destination, sample)
    }

    private fun push(source: List<ShellCanopyMember>, target: List<ShellCanopyMember>,
        original: ShellCanopyMember, destination: ShellCanopyMember,
        sample: ShellCanopyDragSample?): List<ShellCanopyMember>? {
        val id = destination.id
        val origins=source.associateBy {it.id}
        val previous=sample?.previews?.get(id)?:original
        val positions=LinkedHashMap<WindowId,ShellCanopyMember>()
        target.forEach {positions[it.id]=it}
        fun shown(member: ShellCanopyMember)=sample?.presented?.get(member.id)?:member
        fun centre(member: ShellCanopyMember,horizontal: Boolean)=
            if(horizontal)member.x+member.width/2 else member.y+member.height/2
        fun distance(member: ShellCanopyMember,anchor: ShellCanopyMember): Double {
            val actual=shown(member)
            return abs(actual.x+actual.width/2-anchor.x-anchor.width/2)+
                abs(actual.y+actual.height/2-anchor.y-anchor.height/2)
        }
        fun preference(a: ShellCanopyMember,b: ShellCanopyMember): Int {
            val horizontal=abs(centre(b,true)-centre(a,true))/(a.width+b.width)
            val vertical=abs(centre(b,false)-centre(a,false))/(a.height+b.height)
            return horizontal.compareTo(vertical)
        }
        fun outside(current: ShellCanopyMember,other: ShellCanopyMember,horizontal: Boolean,sign: Int)=if(horizontal)
            other.copy(x=if(sign<0)current.x-other.width else current.x+current.width)
            else other.copy(y=if(sign<0)current.y-other.height else current.y+current.height)

        // Start every request from the neighbours' homes. Once the dragged rectangle has passed a
        // home, that neighbour returns instead of staying in a historical swept-order constraint.
        while(true) {
            val other=positions.values.filter {it.id!=id && overlaps(destination,it)}
                .minByOrNull {distance(it,previous)}?:break
            val reference=sample?.previews?.get(other.id)?:origins[other.id]?:other
            val origin=origins[other.id]?:other
            // Geometry, never pointer motion, selects the contact axis. Previous geometry only
            // breaks exact diagonal/centre ties; rendered animation lag cannot flip the direction.
            val alignment=preference(destination,reference).takeIf {it!=0}
                ?:preference(previous,reference).takeIf {it!=0}?:preference(original,origin)
            val horizontal=alignment>=0
            val side=(centre(reference,horizontal)-centre(destination,horizontal)).takeIf {it!=0.0}
                ?:(centre(reference,horizontal)-centre(previous,horizontal)).takeIf {it!=0.0}
                ?:(centre(origin,horizontal)-centre(original,horizontal))
            val sign=when {side<0 ->-1;side>0 ->1;id.raw<other.id.raw->1;else->-1}
            val next=outside(destination,other,horizontal,sign)
            if(!ShellCanopyBounds.contains(next))return null
            positions[other.id]=next
            val pending=ArrayDeque<WindowId>();pending.add(other.id)
            // Finish the nearest current contact before processing the next one. All translations
            // within this chain are monotone in one axis and bounded by the reference extent.
            while(pending.isNotEmpty()) {
                val current=positions.getValue(pending.last())
                val neighbour=positions.values.filter {it.id!=current.id && overlaps(current,it)}
                    .minByOrNull {distance(it,shown(current))}
                if(neighbour==null) {pending.removeLast();continue}
                if(neighbour.id==id)return null
                val pushed=outside(current,neighbour,horizontal,sign)
                if(!ShellCanopyBounds.contains(pushed))return null
                positions[neighbour.id]=pushed;pending.add(neighbour.id)
            }
        }
        val result=target.map {positions.getValue(it.id)}
        if(result.indices.any {i ->(i+1 until result.size).any {j ->overlaps(result[i],result[j])}})return null
        return result
    }
}
