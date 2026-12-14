package com.zkwz.spatialstudio.windowhost

internal const val ENVIRONMENT_FADE_DURATION_MS = 650L

/** Shared timing for scenery changes and temporary fades within the current scene. */
internal class EnvironmentFade(private val from: Float = 0f, val target: Float = 1f,
    private val durationMillis: Long = ENVIRONMENT_FADE_DURATION_MS) {
    private var previousFrame: Long? = null
    private var elapsed = 0L

    fun advance(frame: Long): Float {
        // A suspended/headset-sleep interval is not an animation frame to skip over.
        previousFrame?.let { elapsed += (frame - it).coerceIn(0L, 50_000_000L) }
        previousFrame = frame
        val duration = durationMillis * 1_000_000L
        if (elapsed >= duration) return target
        val t = elapsed.toFloat() / duration
        val smooth = t * t * (3f - 2f * t)
        return from + (target - from) * smooth
    }
}
