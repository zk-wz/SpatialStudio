package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

/** Snapshot real input velocity without making display-only catchup into a new input event. */
internal class ModelMouseDragVelocity(private val displayed: ModelSpatialDrag,startMillis: Long) {
    private var sampleMillis=startMillis
    private var intervalSeconds=0f
    private var measured=Vector3.ZERO
    private var samplePoint: Vector3?=null

    fun sample(point: Vector3,viewer: Vector3,scale: Float,timeMillis: Long,frameSeconds: Float=0f) {
        // Equal-time different positions replace the endpoint in the SAME interval (millisecond quantization).
        if(timeMillis<sampleMillis || (timeMillis==sampleMillis && point==samplePoint))return
        if(timeMillis>sampleMillis || intervalSeconds<=0f)
            intervalSeconds=if(frameSeconds>0f && frameSeconds.isFinite())frameSeconds else (timeMillis-sampleMillis)/1000f
        if(intervalSeconds<=0f)return
        measured=displayed.velocityForMousePoint(point,viewer,scale,intervalSeconds)
        sampleMillis=timeMillis
        samplePoint=point
    }

    // WorldSpace onDragEnd reads the stored velocity. Callback latency is not another braking term.
    fun releaseVelocity(): Vector3=measured
    fun sampleAgeMillis(timeMillis: Long)=(timeMillis-sampleMillis).coerceAtLeast(0L)

    fun reset(timeMillis: Long) {
        sampleMillis=maxOf(sampleMillis,timeMillis)
        intervalSeconds=0f;measured=Vector3.ZERO;samplePoint=null
    }
}

/** Hold the latest pointer sample for the display clock and keep release velocity tied to input. */
internal class ModelMouseDragInput(
    private val motion: ModelSpatialDrag, grab: Vector3, startMillis: Long,
) {
    private val velocity = ModelMouseDragVelocity(motion, startMillis)
    private var point = grab
    private var sampleMillis = startMillis
    var pending = false
        private set
    var releaseMillis: Long? = null
        private set

    fun record(value: Vector3, timeMillis: Long, released: Boolean, scale: Float,
        frameSeconds: Float, viewer: () -> Vector3?): Boolean {
        if (!value.x.isFinite() || !value.y.isFinite() || !value.z.isFinite() || timeMillis < sampleMillis) return false
        if (released) {
            releaseMillis = timeMillis
            return false
        }
        sampleMillis = timeMillis
        val eye = viewer() ?: return false
        velocity.sample(value, eye, scale, timeMillis, frameSeconds)
        point = value
        pending = true
        return true
    }

    fun present(viewer: Vector3, scale: Float, frameSeconds: Float, followWeight: Float = .3f) {
        motion.point(point, viewer, scale, frameSeconds, followWeight)
        pending = false
        if (motion.followSettled) velocity.reset(sampleMillis)
    }

    fun releaseVelocity() = velocity.releaseVelocity()
    fun sampleAgeMillis(timeMillis: Long) = velocity.sampleAgeMillis(timeMillis)
    fun discardPending() { pending = false }
}
