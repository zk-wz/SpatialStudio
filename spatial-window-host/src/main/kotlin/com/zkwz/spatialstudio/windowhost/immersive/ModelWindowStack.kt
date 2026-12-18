package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/** Back-to-front presentation order. Pin state and focus rank remain separate from distance exceptions. */
internal class ModelWindowStack {
    data class Window(val id: Any,val pinned: Boolean,val distance: Float,val sortDepth: Float=distance)
    private val near=mutableSetOf<Pair<Any,Any>>()
    var base: List<Any> = emptyList();private set
    var incoming: Any?=null;private set
    var next: List<Any> = emptyList();private set
    var incomingFamilies: Set<Any> = emptySet();private set
    var blend=0f;private set
    private var from=0f
    private var target=1f
    private var started=0L
    private var duration=DURATION_NS
    private var presentationPins=emptySet<Any>()
    val inputOrder get()=if(incoming!=null && blend>=.5f)next else base

    fun desired(windows: List<Window>, background: Set<Any> = emptySet(), foreground: Set<Any> = emptySet(),
        feedback: Set<Any> = emptySet(), container: ModelContainerPolicy? = null): List<Any> {
        if(near.isNotEmpty()) {
            val live=windows.associateBy {it.id}
            near.removeAll {(normal,pin) ->live[normal]?.pinned!=false || live[pin]?.pinned!=true}
        }
        // The usual frame has no pins. Sort a single copy, retaining family order at equal depth.
        val ordinary=windows.filterNotTo(ArrayList(windows.size)) {it.pinned}
        ordinary.sortWith(byDepth)
        if (ordinary.size == windows.size && background.isEmpty() && foreground.isEmpty() &&
            feedback.isEmpty() && container == null) {
            if (base.size == ordinary.size && ordinary.indices.all { base[it] == ordinary[it].id }) return base
            return ordinary.map { it.id }
        }
        val pins=windows.filter {it.pinned}
        val buckets=List(pins.size+1) {mutableListOf<Any>()}
        // Ordinary-to-ordinary layering keeps physical depth; focus still governs their feathering.
        for(window in ordinary) {
            var passed=0
            var blocked=false
            for(pin in pins) {
                val pair=window.id to pin.id
                val valid=window.distance.isFinite() && pin.distance.isFinite() && window.distance>0f && pin.distance>0f
                val wasNear=pair in near
                val enabled=valid && container?.freeWindowPrecedesMember(pin.id,window.id)!=true &&
                    pin.distance-window.distance >= (if(wasNear)EXIT_GAP_M else ENTER_GAP_M) &&
                    window.distance/pin.distance <= (if(wasNear)EXIT_RATIO else ENTER_RATIO)
                if(enabled)near+=pair else near-=pair
                // Never jump across a protected pin to reach a different pin: that creates order cycles.
                if(!enabled)blocked=true
                if(!blocked)passed++
            }
            buckets[passed]+=window.id
        }
        val ordered=buildList {
            addAll(background)
            addAll(buckets[0])
            pins.forEachIndexed {index,pin ->add(pin.id);addAll(buckets[index+1])}
        }
        val grouped=if(foreground.isEmpty())ordered else ordered.filterNot {it in foreground}+ordered.filter {it in foreground}
        val internalOrder=container?.arrange(grouped,windows.map {it.id}) ?: grouped
        return if(feedback.isEmpty())internalOrder else internalOrder.filterNot {it in feedback}+internalOrder.filter {it in feedback}
    }

    fun update(desired: List<Any>,pinned: Set<Any>,now: Long,container: ModelContainerPolicy? = null,
        overlaps: (Any,Any)->Boolean) {
        // desired already includes the current groups. Never skip an active blend, even on reversal.
        if(incoming==null && base==desired) {presentationPins=pinned;return}
        val live=desired.toSet()
        presentationPins=(presentationPins+pinned).intersect(live)
        fun reconcile(order: List<Any>): List<Any> {
            val result=order.filterTo(mutableListOf()) {it in live}
            desired.forEachIndexed {index,id ->if(id !in result)result.add(index.coerceAtMost(result.size),id)}
            return result
        }
        base=reconcile(base).let {container?.arrange(it) ?: it}
        next=reconcile(next).let {container?.arrange(it) ?: it}
        val group = incoming?.let { container?.group(it) }
        if(incoming !in live || base==next || group?.members?.intersect(live)?.let { it != incomingFamilies }==true ||
            group==null && incomingFamilies.size>1) clearIncoming()
        if(incoming!=null) {
            advance(now)
            val id=checkNotNull(incoming)
            val baseStart = base.indexOfFirst { it in incomingFamilies }
            val nextStart = next.indexOfFirst { it in incomingFamilies }
            val crossed = next.take(nextStart).filter { base.indexOf(it) > baseStart }
            val wanted=if(crossed.all {desired.indexOf(id)>desired.indexOf(it)})1f else 0f
            if(wanted!=target) {from=blend;target=wanted;started=now;duration=(DURATION_NS*abs(target-from)).toLong().coerceAtLeast(1)}
            if(blend==target) {
                if(target==1f)base=next
                clearIncoming()
            }
        }
        if(incoming!=null)return
        if(base==desired) {presentationPins=pinned;return}
        // Any permutation can be reached by promoting the first incorrect foreground entry.
        // Ordinary focus changes retain their existing immediate response; pin crossings crossfade.
        fun block(family: Any) = container?.group(family)?.main ?: family
        val desiredBlocks = desired.map(::block).distinct()
        repeat(desired.size) {
            val baseBlocks = base.map(::block).distinct()
            val index=desiredBlocks.indices.reversed().firstOrNull {baseBlocks[it]!=desiredBlocks[it]}
            if (index == null) {
                base=desired
                presentationPins=pinned
                return
            }
            val id=desired.last { block(it)==desiredBlocks[index] }
            val memberSet=container?.group(id)?.members
            val members=if(memberSet==null)listOf(id) else desired.filter {it in memberSet}
            val old=base.indexOfFirst {it in members}
            val rest=base.filterNot {it in members}
            val prefix=baseBlocks.filter {it!=desiredBlocks[index]}.take(index).toSet()
            val start=rest.count {block(it) in prefix}
            val moved=rest.toMutableList().apply {addAll(start,members)}
            val crossed=if(old<start) rest.subList(old,start) else emptyList()
            val animated=crossed.any { crossedFamily ->
                members.any { member -> (member in presentationPins || crossedFamily in presentationPins) &&
                    overlaps(member,crossedFamily) }
            }
            if(animated) {
                incoming=id;incomingFamilies=members.toSet();next=moved
                blend=0f;from=0f;target=1f;started=now;duration=DURATION_NS
                return
            }
            base=moved
        }
    }
    private fun advance(now: Long) {
        val t=((now-started).coerceAtLeast(0).toFloat()/duration).coerceIn(0f,1f)
        blend=if(t==1f)target else from+(target-from)*t*t*(3f-2f*t)
    }
    private fun clearIncoming() {incoming=null;incomingFamilies=emptySet();blend=0f}
    fun reset() {near.clear();presentationPins=emptySet();base=emptyList();next=emptyList();clearIncoming()}
    companion object {
        private val byDepth=Comparator<Window> { a,b ->
            (if(b.sortDepth.isFinite()) b.sortDepth else 0f).compareTo(if(a.sortDepth.isFinite()) a.sortDepth else 0f)
        }
        const val ENTER_GAP_M=.8f
        const val ENTER_RATIO=.6f
        const val EXIT_GAP_M=.55f
        const val EXIT_RATIO=.7f
        const val DURATION_NS=320_000_000L
    }
}
