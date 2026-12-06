package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent

/** A native touch contact can be replaced while the original physical mouse button is held. */
internal class ModelTitleMouseContact(private val downTime: Long) {
    enum class Release(val tag: String) {
        BUTTON("primary_button_up"), CONTACT("contact_up")
    }

    private var lastCancelAt: Long? = null
    val cancelled get() = lastCancelAt != null
    private var lastWheelAt: Long? = null
    private var deferredReleaseAt: Long? = null
    var deferredReleaseCount = 0
        private set
    var wheelToButtonReleaseMs: Long? = null
        private set
    var cancelToButtonReleaseMs: Long? = null
        private set
    var motionTimeNanos = Long.MIN_VALUE
        private set

    fun cancel(time: Long) {
        lastCancelAt = time
    }

    fun confirmPrimaryHeld(time: Long) {
        if (deferredReleaseAt?.let { time > it } == true) deferredReleaseAt = null
    }

    fun wheelAccepted(time: Long, primaryHeld: Boolean) {
        lastWheelAt = time
        if (primaryHeld) confirmPrimaryHeld(time)
        else deferredReleaseAt = deferredReleaseAt?.let { maxOf(time, it) }
    }

    fun releaseExpired(time: Long): Boolean =
        deferredReleaseAt?.let { time - it >= WHEEL_CONTINUATION_MS } == true

    fun allowsMotion(action: Int, primaryHeld: Boolean, time: Long) = when (action) {
        MotionEvent.ACTION_MOVE, MotionEvent.ACTION_SCROLL -> true
        MotionEvent.ACTION_HOVER_MOVE -> primaryHeld || cancelled &&
            lastWheelAt?.let { time - it in 0 until WHEEL_CONTINUATION_MS } == true
        else -> false
    }

    /** Window and Stage may carry the same motion, and a wheel report may also carry a mouse delta. */
    fun takeMotion(action: Int, primaryHeld: Boolean, time: Long, timeNanos: Long): Boolean {
        if (timeNanos <= motionTimeNanos) return false
        val accepted = allowsMotion(action, primaryHeld, time)
        if (accepted) motionTimeNanos = timeNanos
        return accepted
    }

    /** A cancelled contact can report its position in a wheel packet. Independent motion wins. */
    fun takeWheelPosition(timeNanos: Long, moved: () -> Boolean): Boolean {
        if (!cancelled || timeNanos <= motionTimeNanos || !moved()) return false
        motionTimeNanos = timeNanos
        return true
    }

    fun startsNewPress(action: Int, time: Long): Boolean =
        action == MotionEvent.ACTION_BUTTON_PRESS && time != downTime

    fun release(action: Int, actionButton: Int, originalPointer: Boolean, buttonState: Int, time: Long): Release? {
        if (action == MotionEvent.ACTION_BUTTON_RELEASE && actionButton == MotionEvent.BUTTON_PRIMARY) {
            val wheelAt = lastWheelAt
            val cancelAt = lastCancelAt
            wheelToButtonReleaseMs = wheelAt?.let { time - it }
            cancelToButtonReleaseMs = cancelAt?.let { time - it }
            if (wheelAt != null && cancelAt != null && (paired(time, wheelAt) || paired(time, cancelAt))) {
                val pendingAt = maxOf(time, wheelAt)
                if (pendingAt != deferredReleaseAt) deferredReleaseCount++
                deferredReleaseAt = pendingAt
                return null
            }
            return Release.BUTTON
        }
        return if (action == MotionEvent.ACTION_UP && !cancelled && originalPointer &&
            (buttonState and MotionEvent.BUTTON_PRIMARY) == 0) Release.CONTACT else null
    }

    private fun paired(time: Long, other: Long) = time - other in -WHEEL_RELEASE_PAIR_MS..WHEEL_RELEASE_PAIR_MS

    private companion object {
        const val WHEEL_RELEASE_PAIR_MS = 50L
        const val WHEEL_CONTINUATION_MS = 240L
    }
}
