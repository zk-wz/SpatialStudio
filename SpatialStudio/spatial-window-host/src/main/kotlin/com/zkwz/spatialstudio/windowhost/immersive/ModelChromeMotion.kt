package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

/** One reveal timeline for both input modes. A captured control keeps its current presentation. */
internal class ModelChromeMotion {
    var progress=0f;private set
    private var target=0f
    private var from=0f
    private var started=0L
    private var duration=OPEN_NS

    fun update(expanded: Boolean,now: Long,captured: Boolean): Float {
        val next=if(expanded)1f else 0f
        if(captured) {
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
    fun reset() {progress=0f;target=0f;from=0f;started=0L;duration=OPEN_NS}
    companion object {
        const val OPEN_NS=320_000_000L
        const val CLOSE_NS=200_000_000L
    }
}
