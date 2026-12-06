package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Quat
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
        val projected = ModelTitleCursorRay(eye, value).atRadius((point - eye).length()) ?: return false
        velocity.sample(projected, eye, scale, timeMillis, frameSeconds)
        point = projected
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

/** Merge Window and Stage views of a physical report before advancing the grip. A scroll can
 * carry both motion axes; a forwarded copy can add the SDK hit missing from the native view. */
internal class ModelGripCursor(start: Vector3, center: Vector3, startMillis: Long, plane: ModelMousePlane,
    private var rebaseOptical: Boolean = false, private val resolved: (Vector3, Vector3, Offset?, Float) -> Unit) {
    private val grabOffset = start - center
    private val viewPlane = ModelMousePlane(Vector3(plane.right.length(),0f,0f), Vector3(0f,plane.up.length(),0f))
    private var previousTime = startMillis * 1_000_000L
    private var time = Long.MIN_VALUE
    private var pending = false
    private var appliedMotion = Long.MIN_VALUE
    private var appliedWheel = Long.MIN_VALUE
    private var eye = Vector3.ZERO
    private var view = Quat()
    private var pixels: Offset? = null
    private var hit: Vector3? = null
    private var wheel = 0f
    private var hitFromScroll = false
    private var opticalAlignment: Quat? = null
    var point = start
        private set

    fun since(at: Long) = if (at == time || time == Long.MIN_VALUE) previousTime else time

    fun offer(at: Long, eye: Vector3, view: Quat, delta: Offset?, hit: Vector3?, wheelUnits: Float = 0f): Boolean {
        val motion = at != appliedMotion && (hit != null || delta != null)
        val scroll = at != appliedWheel && wheelUnits != 0f
        if (at < previousTime || at < time || !motion && !scroll) return false
        if (at > time) {
            flush()
            previousTime = since(at)
            time = at
        }
        if (!pending) {
            this.eye = eye
            this.view = view
            this.hit = null
            pixels = null
            wheel = 0f
            pending = true
        }
        var accepted = false
        if (motion && hit != null && (this.hit == null || hitFromScroll && wheelUnits == 0f)) {
            this.hit = hit
            this.eye = eye
            hitFromScroll = wheelUnits != 0f
            accepted = true
        }
        if (motion && pixels == null && delta != null) { pixels = delta; accepted = true }
        if (scroll && wheel == 0f) { wheel = wheelUnits; accepted = true }
        return accepted
    }

    fun flush() {
        if (!pending) return
        pending = false
        val fromEye = point - eye
        val radius = fromEye.length()
        if (radius <= .00001f) return
        val previousDirection = fromEye / radius
        val optical = hit?.let { ModelTitleCursorRay(eye, it).atRadius(radius) }
        if (optical != null || pixels != null) appliedMotion = time
        if (wheel != 0f) appliedWheel = time
        val direction = if (optical != null) {
            val ray = (optical - eye) / radius
            // A relative-only driver need not have moved the SDK's absolute cursor. Reacquire
            // its origin without undoing the held motion, then follow its optical changes.
            if (rebaseOptical) {
                opticalAlignment = directionFrame(previousDirection).times(directionFrame(ray).conjugate())
                rebaseOptical = false
            }
            opticalAlignment?.rotateVector(ray) ?: ray
        } else if (pixels != null && pixels != Offset.Zero) {
            val local = view.conjugate().rotateVector(fromEye)
            val aim = viewPlane.relativeAim(local / radius, kotlin.math.abs(local.z), checkNotNull(pixels)) ?: return
            rebaseOptical = true
            view.rotateVector(aim)
        } else previousDirection
        val depth = if (wheel == 0f) radius else {
            val input = ModelTitleDepthMotion.wheelInputDepth(radius, wheel)
            ModelTitleDepthMotion.wheelTargetDepth(radius, radius, input).coerceIn(
                ModelTitleDepthMotion.grabRayDistance(direction, grabOffset, ModelWindowLimits.MIN_DISTANCE_M),
                ModelTitleDepthMotion.grabRayDistance(direction, grabOffset, ModelWindowLimits.MAX_DISTANCE_M))
        }
        point = eye + direction * depth
        resolved(eye, point, pixels, wheel)
    }

    // A rigid change of basis preserves angular travel in every direction, including across a pole.
    private fun directionFrame(ray: Vector3): Quat {
        val yaw = kotlin.math.atan2(-ray.x, -ray.z)
        val pitch = kotlin.math.atan2(ray.y, kotlin.math.hypot(ray.x, ray.z))
        return Quat(Vector3(0f,1f,0f), yaw).times(Quat(Vector3(1f,0f,0f), pitch))
    }
}
