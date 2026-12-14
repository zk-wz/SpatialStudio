package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/** Bounded visual fade on the scene clock; no gesture, topology or content ownership. */
internal class ShellPreviewFade(private val showNanos: Long = SHOW_NS) {
    var value=0f;private set
    private var from=0f
    private var goal=0f
    private var started=0L
    private var duration=0L

    fun target(shown: Boolean,now: Long,reduced: Boolean) {
        val next=if(shown)1f else 0f
        sample(now)
        if(reduced) {value=next;from=next;goal=next;duration=0;return}
        if(next==goal)return
        from=value;goal=next;started=now
        duration=((if(shown)showNanos else HIDE_NS)*abs(goal-from)).toLong().coerceAtLeast(1)
    }
    fun sample(now: Long): Float {
        if(duration==0L)return value
        val t=((now-started).toDouble()/duration).coerceIn(0.0,1.0).toFloat()
        value=from+(goal-from)*t*t*(3f-2f*t)
        if(t>=1f) {value=goal;duration=0}
        return value
    }
    fun clear() {value=0f;from=0f;goal=0f;duration=0}
    companion object {
        const val SHOW_NS=140_000_000L
        const val HIDE_NS=160_000_000L
    }
}
