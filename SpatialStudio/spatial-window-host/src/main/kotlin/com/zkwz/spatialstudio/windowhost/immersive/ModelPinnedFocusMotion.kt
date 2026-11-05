package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

internal object ModelPinnedSort {
    fun bias(delta: Vector3,forward: Vector3,targetDepth: Float,childOffset: Float): Float =
        delta.x*forward.x+delta.y*forward.y+delta.z*forward.z-targetDepth+childOffset.coerceAtMost(targetDepth*.25f)
}

/** Incoming foreground fades over the still-opaque outgoing foreground: C = new*t + old*(1-t). */
internal class ModelPinnedFocusMotion {
    private val starts=mutableMapOf<Any,Long>()
    private var time=0L
    fun begin(id: Any,now: Long) {if(id !in starts)starts[id]=now}
    fun tick(now: Long,live: Set<Any>) {
        time=now
        starts.keys.filter {it !in live || now-checkNotNull(starts[it])>=DURATION_NS}.forEach(starts::remove)
    }
    fun alpha(id: Any): Float {
        val start=starts[id]?:return 1f
        val t=((time-start).coerceAtLeast(0).toFloat()/DURATION_NS).coerceIn(0f,1f)
        // Keep the native eye/hand target visible while its press develops into a drag.
        return .15f+.85f*t*t*(3f-2f*t)
    }
    companion object {const val DURATION_NS=220_000_000L}
}
