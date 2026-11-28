package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

internal data class WidgetBounds(val center: Vector3, val half: Vector3)

private const val LID_OPEN_DWELL_NS = 500_000_000L

/** One visual owner per stage. Qualify the object, not a point on the moving lid. */
internal class WidgetHoverDwell<T : Any>(private val present: (T, Boolean) -> Unit) {
    private var visible: T? = null
    private var candidate: T? = null
    private var samples = 0
    private var first = 0L
    private var last = 0L
    private var awaySince = Long.MIN_VALUE

    fun sample(target: T?, at: Long, frame: Long) {
        if (target === visible) { candidate = null; samples = 0; awaySince = Long.MIN_VALUE; return }
        visible?.let { old ->
            if (awaySince == Long.MIN_VALUE) awaySince = frame
            else if (frame - awaySince >= ShellGazeDwell.MIN_NS) {
                present(old, false); visible = null; awaySince = Long.MIN_VALUE
            }
        }
        if (target == null) { candidate = null; samples = 0; return }
        if (target !== candidate || samples == 0 || at - last > ShellGazeDwell.STALE_NS) {
            candidate = target; first = at; last = at; samples = 1
            return
        }
        if (at <= last) return
        last = at
        if (!ShellGazeDwell.reached(++samples, first, at, LID_OPEN_DWELL_NS)) return
        visible?.let { present(it, false) }
        visible = target
        present(target, true)
        candidate = null; samples = 0; awaySince = Long.MIN_VALUE
    }

    fun clear() {
        visible?.let { present(it, false) }
        visible = null; candidate = null; samples = 0; awaySince = Long.MIN_VALUE
    }

    fun forget(target: T) {
        if (target === candidate) { candidate = null; samples = 0 }
        if (target === visible) { visible = null; awaySince = Long.MIN_VALUE }
    }
}

/** State belongs to a placed widget, not to one renderer (the portal mirrors sample the very same phase). */
internal class WidgetMotion(private val hoverSeconds: Float) {
    val spring = ShellPressSpring()
    var hovered = false
    var editing = false
    private var last = 0L
    private var completion: (() -> Unit)? = null
    private var tearStarted = 0L
    var tearing = false
        private set
    var phase = 0f
        private set
    val issuing get() = completion != null
    val awake get() = spring.moving || issuing || tearing || phase != if (hovered || editing) 1f else 0f

    fun issue(onComplete: () -> Unit): Boolean {
        if (issuing || tearing) return false
        completion = onComplete
        return true
    }

    fun pause() { hovered = false; last = 0L }

    fun interrupt() {
        completion = null
        if (tearing) { tearing = false; phase = 1f }
        last = 0L
    }

    /** Only the business callback is returned; the caller writes the terminal pose before dispatching it. */
    fun step(now: Long, reduced: Boolean): (() -> Unit)? {
        val dt = if (last == 0L) 0f else (now - last).coerceAtLeast(0L) / 1_000_000_000f
        last = now
        spring.step(now, reduced)
        if (tearing && !issuing) { tearing = false; phase = 1f }
        if (!tearing) {
            val opening = hovered || editing || issuing
            val previous = phase
            phase = when {
                reduced -> if (opening) 1f else 0f
                opening -> (phase + dt / hoverSeconds).coerceAtMost(1f)
                else -> (phase - dt / hoverSeconds).coerceAtLeast(0f)
            }
            if (issuing && phase == 1f) {
                tearing = true
                val remainingFrame = (dt - (1f - previous) * hoverSeconds).coerceAtLeast(0f)
                tearStarted = now - (remainingFrame * 1_000_000_000L).toLong()
            }
        }
        if (tearing) {
            // F1..61 at 60 fps. The authored material decodes the tear skeleton's coverage channel:
            // F43..54 fade, F55..57 invisible reset, F61 opaque at home. Do not fade the book.
            phase = if (reduced) 1f else ((now - tearStarted) / 1_000_000_000f).coerceIn(0f, 1f)
            if (phase == 1f) return completion.also { completion = null }
        }
        return null
    }

    fun sleep() { last = 0L }
}
