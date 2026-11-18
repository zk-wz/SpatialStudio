package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/** Back-to-front presentation order. Pin state and focus rank remain separate from distance exceptions. */
internal class ModelWindowStack {
    data class Window(val id: Any,val pinned: Boolean,val distance: Float,val sortDepth: Float=distance)
    private val near=mutableSetOf<Pair<Any,Any>>()
    var base: List<Any> = emptyList();private set
    var incoming: Any?=null;private set
    var next: List<Any> = emptyList();private set
    var blend=0f;private set
    private var from=0f
    private var target=1f
    private var started=0L
    private var duration=DURATION_NS
    private var presentationPins=emptySet<Any>()
    val inputOrder get()=if(incoming!=null && blend>=.5f)next else base

    fun desired(windows: List<Window>, background: Set<Any> = emptySet(), foreground: Set<Any> = emptySet(),
        feedback: Set<Any> = emptySet(), container: ModelContainerPolicy? = null): List<Any> {
        val live=windows.associateBy {it.id}
        near.removeAll {(normal,pin) ->live[normal]?.pinned!=false || live[pin]?.pinned!=true}
        val pins=windows.filter {it.pinned}
        val buckets=List(pins.size+1) {mutableListOf<Any>()}
        // Ordinary-to-ordinary layering keeps physical depth; focus still governs their feathering.
        for(window in windows.filterNot {it.pinned}.sortedByDescending {it.sortDepth.takeIf(Float::isFinite)?:0f}) {
            var passed=0
            var blocked=false
            for(pin in pins) {
                val pair=window.id to pin.id
                val valid=window.distance.isFinite() && pin.distance.isFinite() && window.distance>0f && pin.distance>0f
                val wasNear=pair in near
                val enabled=valid && pin.distance-window.distance >= (if(wasNear)EXIT_GAP_M else ENTER_GAP_M) &&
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
        val live=desired.toSet()
        presentationPins=(presentationPins+pinned).intersect(live)
        fun reconcile(order: List<Any>): List<Any> {
            val result=order.filterTo(mutableListOf()) {it in live}
            desired.forEachIndexed {index,id ->if(id !in result)result.add(index.coerceAtMost(result.size),id)}
            return result
        }
        base=reconcile(base).let {container?.arrange(it) ?: it}
        next=reconcile(next).let {container?.arrange(it) ?: it}
        if(incoming !in live || base==next) {incoming=null;blend=0f}
        if(incoming!=null) {
            advance(now)
            val id=checkNotNull(incoming)
            val crossed=next.take(next.indexOf(id)).filter {base.indexOf(it)>base.indexOf(id)}
            val wanted=if(crossed.all {desired.indexOf(id)>desired.indexOf(it)})1f else 0f
            if(wanted!=target) {from=blend;target=wanted;started=now;duration=(DURATION_NS*abs(target-from)).toLong().coerceAtLeast(1)}
            if(blend==target) {
                if(target==1f)base=next
                incoming=null;blend=0f
            }
        }
        if(incoming!=null)return
        if(base==desired) {presentationPins=pinned;return}
        // Any permutation can be reached by promoting the first incorrect foreground entry.
        // Ordinary focus changes retain their existing immediate response; pin crossings crossfade.
        repeat(desired.size) {
            val index=desired.indices.reversed().firstOrNull {base[it]!=desired[it]}?:run {presentationPins=pinned;return}
            val id=desired[index]
            val old=base.indexOf(id)
            val moved=base.toMutableList().apply {removeAt(old);add(index,id)}.toList()
            val crossed=base.subList(old+1,index+1)
            val animated=crossed.any {(id in presentationPins || it in presentationPins) && overlaps(id,it)}
            if(animated) {
                incoming=id;next=moved;blend=0f;from=0f;target=1f;started=now;duration=DURATION_NS
                return
            }
            base=moved
        }
    }
    private fun advance(now: Long) {
        val t=((now-started).coerceAtLeast(0).toFloat()/duration).coerceIn(0f,1f)
        blend=if(t==1f)target else from+(target-from)*t*t*(3f-2f*t)
    }
    fun reset() {near.clear();presentationPins=emptySet();base=emptyList();next=emptyList();incoming=null;blend=0f}
    companion object {
        const val ENTER_GAP_M=.8f
        const val ENTER_RATIO=.6f
        const val EXIT_GAP_M=.55f
        const val EXIT_RATIO=.7f
        const val DURATION_NS=320_000_000L
    }
}
