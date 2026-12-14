package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.hypot

internal enum class PassthroughPinch { OPEN, BETWEEN, CLOSED }

/** Confirm a continuous gesture transition rather than consuming a single noisy tracking sample. */
internal class PassthroughPinchLatch {
    private var candidate: PassthroughPinch? = null
    private var since = 0L
    private var armed = false
    private var drawing = false

    fun update(pinch: PassthroughPinch?, time: Long): Boolean {
        if (pinch != candidate) {
            candidate = pinch
            since = time
        }
        val elapsed = time - since
        if (drawing) {
            if (pinch == PassthroughPinch.OPEN && elapsed >= 80_000_000L) {
                drawing = false
                armed = true
            }
        } else if (pinch == PassthroughPinch.OPEN && elapsed >= 120_000_000L) {
            armed = true
        } else if (armed && pinch == PassthroughPinch.CLOSED && elapsed >= 80_000_000L) {
            drawing = true
            armed = false
        }
        return drawing
    }

    fun reset() {
        candidate = null
        armed = false
        drawing = false
    }
}

/** The visible brush and emitted stroke share the same physical pinch midpoint. */
internal fun passthroughPinchContact(index: Vector3?, thumb: Vector3?, sdkPoint: Vector3?): Vector3? =
    if (index != null && thumb != null) (index + thumb) * .5f else sdkPoint ?: index

/** Measure actual hand travel independently of the retained contour's point budget. */
internal class PassthroughStrokeTravel {
    companion object {
        const val MIN_LENGTH_M = .15f
        const val MIN_EXCURSION_M = .05f
        const val MIN_SAMPLE_SPACING_M = .003f
    }
    private var first = Vector3.ZERO
    private var previous: Vector3? = null
    var meters = 0f
        private set
    var maxExcursion = 0f
        private set
    val canRecognize get() = meters >= MIN_LENGTH_M && maxExcursion >= MIN_EXCURSION_M

    fun record(point: Vector3) {
        val last = previous
        if (last == null) {
            first = point
            previous = point
        } else {
            val step = length(point - last)
            // Keep the original small sample spacing, independent of adaptive contour decimation.
            if (step >= MIN_SAMPLE_SPACING_M) {
                meters += step
                previous = point
                maxExcursion = maxOf(maxExcursion, length(point - first))
            }
        }
    }

    fun reset() {
        first = Vector3.ZERO
        previous = null
        meters = 0f
        maxExcursion = 0f
    }
}

/** Owns one explicitly armed stroke and its preview until the matching aperture is presented. */
internal class PassthroughDrawing(private val scene: ImmersiveScene) : AutoCloseable {
    private enum class Hand { LEFT, RIGHT }
    private data class HandSample(val contact: Vector3, val pinch: PassthroughPinch?)

    var aperture by mutableStateOf<PassthroughAperture?>(null)
        private set
    private var creationNotice: AutoCloseable? = null
    private val brush = PassthroughBrush(scene, this)
    private val points = ArrayList<Vector3>()
    private val strokeTravel = PassthroughStrokeTravel()
    private val pinches = Array(Hand.entries.size) { PassthroughPinchLatch() }
    private var drawingHand: Hand? = null
    private lateinit var strokeView: PassthroughView
    private var spacing = MIN_SPACING_M
    private var lastSampleAt = System.nanoTime()
    private var lastHandAt = lastSampleAt
    private var guideHand: Hand? = null
    private var guideFrame: Long = 0L
    private var reportedWaiting=false
    private var reportedTracking=false

    /** One status receipt before samples and one on the first actual hand contact.
     * No hand/eye coordinates or user stroke contents are recorded. */
    fun reportDrawingInput(sample:ShellHandTracking.Sample?,view:PassthroughView?,status:()->Map<String,String>) {
        val ready=view!=null && sample?.data?.let { data ->
            handJointPoint(data.right,HandJoint.Index.PALM)!=null || handJointPoint(data.left,HandJoint.Index.PALM)!=null
        }==true
        if(ready && !reportedTracking || !ready && !reportedWaiting && !reportedTracking) {
            if(ready)reportedTracking=true else reportedWaiting=true
            StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,"passthrough_draw_input",
                result=if(ready)"tracking" else "waiting",fields=status()+("view_ready" to (view!=null).toString()))
        }
    }
    var guidePose: ShellPose? = null
        private set

    fun beginPlacement(aperture: PassthroughAperture) {
        this.aperture = aperture
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_placement",
            result = "submitted", fields = mapOf("region_id" to aperture.id.toString()))
        // A real placement transaction owns the notice until its mask is ready or cancelled.
        creationNotice = scene.notifications.show(
            scene.activity.getString(R.string.model_environment_passthrough_creating),
            scene.activity.getString(R.string.system_scene_wait)
        )
    }

    fun tickEffects(time: Long, reducedMotion: Boolean) = brush.tick(time, reducedMotion)

    fun updateGuide(sample: ShellHandTracking.Sample?, eye: Vector3?, frame: Long) {
        val data = sample?.data
        val right = handJointPoint(data?.right, HandJoint.Index.PALM)
        val hand = drawingHand ?: if (right != null) Hand.RIGHT else Hand.LEFT
        val palm = if (hand == Hand.RIGHT) right else handJointPoint(data?.left, HandJoint.Index.PALM)
        if (eye == null || palm == null || aperture != null) {
            guideHand = null
            guidePose = null
            return
        }
        val target = stagePoint(Vector3(palm.x, palm.y, palm.z)) + Vector3(0f, .09f, 0f)
        val previous = guidePose?.position?.takeIf { guideHand == hand }
        val dt = (frame - guideFrame).coerceIn(0L, 50_000_000L) / 1_000_000_000f
        val position = if (previous == null) target else previous + (target - previous) * (1f - exp(-dt / .045f))
        guidePose = ShellPose(position, EnvironmentCutoutDirection.fromOffset(position - eye).rotation())
        guideHand = hand
        guideFrame = frame
    }

    fun tick(sample: ShellHandTracking.Sample?, view: PassthroughView?, now: Long): EnvironmentCutoutOpening? {
        if (sample == null) {
            brush.moveTip(null)
            val held = drawingHand
            if (held == null) pinches.forEach { it.reset() }
            else pinches[held.ordinal].update(null, now)
            discardLostHand(now)
            return null
        }
        if (sample.receivedAt <= lastSampleAt) return null
        lastSampleAt = sample.receivedAt

        val left = observe(sample.data.left, sample.data.leftPinch)
        val right = observe(sample.data.right, sample.data.rightPinch)
        val eye = view?.eye
        val held = drawingHand
        if (held == null) {
            brush.moveTip((right?.contact ?: left?.contact)?.let(::stagePoint), eye)
            if (view == null) return null
            if (begin(Hand.RIGHT, right, view, sample.receivedAt) || begin(Hand.LEFT, left, view, sample.receivedAt)) lastHandAt = now
            return null
        }
        val reading = if (held == Hand.RIGHT) right else left
        if (reading?.pinch == null) {
            pinches[held.ordinal].update(null, sample.receivedAt)
            brush.moveTip(reading?.contact?.let(::stagePoint), eye, pressed = true)
            discardLostHand(now)
            return null
        }
        lastHandAt = now
        if (pinches[held.ordinal].update(reading.pinch, sample.receivedAt)) {
            val point = stagePoint(reading.contact)
            brush.moveTip(point, eye, pressed = true)
            if (reading.pinch != PassthroughPinch.OPEN) append(point, sample.receivedAt)
            return null
        }

        drawingHand = null
        return completeStroke(stagePoint(reading.contact), eye)
    }

    private fun completeStroke(point: Vector3?, eye: Vector3?): EnvironmentCutoutOpening? {
        val tooShort = !strokeTravel.canRecognize
        val opening = if (tooShort) null else fitPassthroughStroke(strokeView, points)
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_draw_stroke",
            result = if (tooShort) "rejected_short_stroke" else if (opening == null) "retry" else "completed",
            fields = mapOf("samples" to points.size.toString()))
        strokeTravel.reset()
        points.clear()
        if (opening == null) brush.hideTrail()
        brush.moveTip(if (opening == null) point else null, eye)
        return opening
    }

    private fun observe(pose: HandPose?, pinch: HandPinch?): HandSample? {
        val ready = pinch?.takeIf { it.isReady }
        val sdkPoint = ready?.pinchPose?.position?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
        val fingers = HandPinchGeometry.from(pose)
        val index = fingers.indexTip?.let { Vector3(it.x, it.y, it.z) }
        val thumb = fingers.thumbTip?.let { Vector3(it.x, it.y, it.z) }
        val contact = passthroughPinchContact(index, thumb, sdkPoint) ?: return null
        val ratio = fingers.separationRatio
        val strength = ready?.pinchValue?.takeIf { it.isFinite() }
        val state = when {
            ratio != null -> when {
                ratio <= CLOSE_RATIO -> PassthroughPinch.CLOSED
                ratio >= OPEN_RATIO -> PassthroughPinch.OPEN
                else -> PassthroughPinch.BETWEEN
            }
            strength != null -> when {
                strength >= CLOSE_STRENGTH -> PassthroughPinch.CLOSED
                strength <= OPEN_STRENGTH -> PassthroughPinch.OPEN
                else -> PassthroughPinch.BETWEEN
            }
            else -> null
        }
        return HandSample(contact, state)
    }

    private fun stagePoint(point: Vector3) = scene.owner.convertPositionFrom(point, null)

    private fun begin(hand: Hand, sample: HandSample?, view: PassthroughView, time: Long): Boolean {
        if (sample?.pinch == null) {
            pinches[hand.ordinal].reset()
            return false
        }
        if (!pinches[hand.ordinal].update(sample.pinch, time)) return false
        drawingHand = hand
        pinches[if (hand == Hand.RIGHT) Hand.LEFT.ordinal else Hand.RIGHT.ordinal].reset()
        startStroke(view, stagePoint(sample.contact), time)
        return true
    }

    private fun startStroke(view: PassthroughView, point: Vector3, time: Long) {
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_draw_stroke", result = "started")
        strokeView = view
        strokeTravel.reset()
        spacing = MIN_SPACING_M
        brush.moveTip(point, view.eye, pressed = true)
        append(point, time)
    }

    private fun discardLostHand(now: Long) {
        val held = drawingHand ?: return
        if (now - lastHandAt <= ShellHandTracking.SAMPLE_TIMEOUT_NS) return
        points.clear()
        strokeTravel.reset()
        brush.hideTrail()
        brush.moveTip(null)
        drawingHand = null
        pinches[held.ordinal].reset()
    }

    private fun append(point: Vector3, time: Long) {
        strokeTravel.record(point)
        val last = points.lastOrNull()
        if (last != null && length(point - last) < spacing) return
        if (points.size == MAX_POINTS) {
            // Keep the whole contour in the same mesh budget even for a slow, long stroke.
            val retained = points.filterIndexed { index, _ -> index % 2 == 0 }
            points.clear()
            points.addAll(retained)
            spacing *= 2f
        }
        points.add(point)
        brush.appendTrail(point, time)
    }

    override fun close() {
        try {
            creationNotice?.close()
        } finally {
            creationNotice = null
            points.clear()
            strokeTravel.reset()
            brush.close()
        }
    }

    private companion object {
        const val CLOSE_RATIO = .30f
        const val OPEN_RATIO = .43f
        const val CLOSE_STRENGTH = .70f
        const val OPEN_STRENGTH = .35f
        const val MIN_SPACING_M = PassthroughStrokeTravel.MIN_SAMPLE_SPACING_M
        const val MAX_POINTS = 320
    }
}

/** Perspective projection preserves the hand-drawn region when the automatic distance changes. */
internal fun fitPassthroughStroke(view: PassthroughView, points: List<Vector3>): EnvironmentCutoutOpening? {
    if (points.size < 3) return null
    var direction = view.direction
    fun project(rays: List<Vector3>): List<Vector3> {
        val inverse = direction.rotation().conjugate()
        return rays.mapNotNull { ray ->
            val local = inverse.rotateVector(ray)
            if (local.z < 0f) local / -local.z else null
        }
    }
    val projected = project(points.map { it - view.eye })
    if (projected.size < 3) return null
    var outline = simplifyPassthroughStroke(projected)
    // Choose the radial plane from the cleaned outline; carry its existing sight rays into that plane.
    repeat(2) {
        if (outline.size < 3) return null
        val x = (outline.minOf { it.x } + outline.maxOf { it.x }) / 2f
        val y = (outline.minOf { it.y } + outline.maxOf { it.y }) / 2f
        val rotation = direction.rotation()
        direction = EnvironmentCutoutDirection.fromOffset(rotation.rotateVector(Vector3(x, y, -1f)))
        outline = project(outline.map(rotation::rotateVector))
    }
    if (outline.size < 3) return null
    val halfWidth = outline.maxOf { abs(it.x) }
    val halfHeight = outline.maxOf { abs(it.y) }
    if (halfWidth <= 0f || halfHeight <= 0f) return null
    val polygon = PassthroughPolygon.fromOutline(outline.map {
        Vector3(it.x / halfWidth, it.y / halfHeight, 0f)
    }) ?: return null
    val widthDegrees = Math.toDegrees((2f * atan(halfWidth)).toDouble()).toFloat()
    val heightDegrees = Math.toDegrees((2f * atan(halfHeight)).toDouble()).toFloat()
    return EnvironmentCutoutOpening(view.eye, direction, PassthroughAperture.INITIAL_DISTANCE_M,
        widthDegrees.coerceAtLeast(PassthroughAperture.MIN_ANGLE_DEGREES),
        heightDegrees.coerceAtLeast(PassthroughAperture.MIN_ANGLE_DEGREES),
        polygon.takeUnless { it.resemblesRectangle(halfWidth, halfHeight) }, stereoView = view.stereo)
}

private fun length(value: Vector3) = hypot(hypot(value.x, value.y), value.z)
