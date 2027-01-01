package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/** One reveal timeline. Capture locks a complete form, never a frozen handle/title crossfade. */
internal class ModelChromeMotion {
    var progress=0f;private set
    private var target=0f
    private var from=0f
    private var started=0L
    private var duration=OPEN_NS
    private var lastNear=0L

    fun approach(now: Long) { lastNear=now }
    fun clearApproach() { lastNear=0L }
    fun recentlyNear(now: Long)=lastNear!=0L && now-lastNear<LEAVE_NS

    /** The title and the managed region share the same approach, hold and departure decision. */
    fun present(now: Long, near: Boolean, held: Boolean, allowed: Boolean = true,
        forced: Boolean = false, reducedMotion: Boolean = false): Float {
        if (near || held) approach(now)
        val expanded = allowed && (forced || near || held || recentlyNear(now))
        if (!held && reducedMotion) settle(expanded) else update(expanded, now, held)
        return progress
    }

    fun update(expanded: Boolean,now: Long,captured: Boolean): Float {
        val next=if(expanded)1f else 0f
        if(captured) {
            // Visibility already chose the permanent owner's hit rectangle. Settling a nonzero
            // reveal to 1 keeps that rectangle, while a resting-handle capture stays exactly 0.
            progress=if(progress>0f)1f else 0f
            from=progress;target=next;started=now;duration=duration(next)
            return progress
        }
        val t=((now-started).coerceAtLeast(0).toFloat()/duration.coerceAtLeast(1)).coerceIn(0f,1f)
        val remaining=1f-t
        progress=if(t>=1f)target else from+(target-from)*(1f-remaining*remaining*remaining)
        if(next!=target) {from=progress;target=next;started=now;duration=duration(next)}
        return progress
    }
    private fun duration(next: Float)=((if(next>progress)OPEN_NS else CLOSE_NS)*abs(next-progress)).toLong().coerceAtLeast(1)
    fun reset(expanded: Boolean = false) {
        clearApproach()
        settle(expanded)
    }
    private fun settle(expanded: Boolean) {
        progress=if(expanded)1f else 0f
        target=progress;from=progress;started=0L;duration=OPEN_NS
    }
    companion object {
        const val OPEN_NS=320_000_000L
        const val LEAVE_NS=100_000_000L
        const val CLOSE_NS=140_000_000L
    }
}
