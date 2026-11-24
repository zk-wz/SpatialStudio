package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.hypot

/** Owns one explicitly armed stroke and its preview until the matching aperture is presented. */
internal class PassthroughDrawing(private val scene: ImmersiveScene) : AutoCloseable {
    private enum class Hand { LEFT, RIGHT }
    private enum class Pinch { OPEN, BETWEEN, CLOSED }
    private data class HandSample(val tip: Vector3, val contact: Vector3, val pinch: Pinch?)

    var aperture by mutableStateOf<PassthroughDebugAperture?>(null)
    private val brush = PassthroughBrush(scene, this)
    private val points = ArrayList<Vector3>()
    private val released = BooleanArray(Hand.entries.size)
    private var drawingHand: Hand? = null
    private lateinit var strokeView: PassthroughView
    private var spacing = MIN_SPACING_M
    private var lastSampleAt = System.nanoTime()
    private var lastHandAt = lastSampleAt
    private var guideHand: Hand? = null
    private var guideFrame: Long = 0L
    var guidePose: ShellPose? = null
        private set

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
            brush.moveTip((right?.tip ?: left?.tip)?.let(::stagePoint), eye)
            if (view == null) return null
            if (begin(Hand.RIGHT, right, view) || begin(Hand.LEFT, left, view)) lastHandAt = now
            return null
        }
        val reading = if (held == Hand.RIGHT) right else left
        if (reading?.pinch == null) {
            brush.moveTip(reading?.contact?.let(::stagePoint), eye, pressed = true)
            discardLostHand(now)
            return null
        }
        lastHandAt = now
        if (reading.pinch != Pinch.OPEN) {
            val point = stagePoint(reading.contact)
            brush.moveTip(point, eye, pressed = true)
            append(point)
            return null
        }

        drawingHand = null
        released[held.ordinal] = true
        val opening = fitPassthroughStroke(strokeView, points)
        points.clear()
        if (opening == null) brush.hideTrail()
        brush.moveTip(if (opening == null) stagePoint(reading.tip) else null, eye)
        return opening
    }

    private fun observe(pose: HandPose?, pinch: HandPinch?): HandSample? {
        val ready = pinch?.takeIf { it.isReady }
        val sdkPoint = ready?.pinchPose?.position?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
        val fingers = HandPinchGeometry.from(pose)
        val index = fingers.indexTip?.let { Vector3(it.x, it.y, it.z) }
        val tip = index ?: sdkPoint ?: return null
        val ratio = fingers.separationRatio
        val strength = ready?.pinchValue?.takeIf { it.isFinite() }
        val state = when {
            ratio != null -> when {
                ratio <= CLOSE_RATIO -> Pinch.CLOSED
                ratio >= OPEN_RATIO -> Pinch.OPEN
                else -> Pinch.BETWEEN
            }
            strength != null -> when {
                strength >= CLOSE_STRENGTH -> Pinch.CLOSED
                strength <= OPEN_STRENGTH -> Pinch.OPEN
                else -> Pinch.BETWEEN
            }
            else -> null
        }
        val thumb = fingers.thumbTip
        val contact = if (ratio != null && index != null && thumb != null) {
            (index + Vector3(thumb.x, thumb.y, thumb.z)) * .5f
        } else sdkPoint ?: tip
        return HandSample(tip, contact, state)
    }

    private fun stagePoint(point: Vector3) = scene.owner.convertPositionFrom(point, null)

    private fun begin(hand: Hand, sample: HandSample?, view: PassthroughView): Boolean {
        if (sample == null) return false
        if (sample.pinch == Pinch.OPEN) released[hand.ordinal] = true
        if (!released[hand.ordinal] || sample.pinch != Pinch.CLOSED) return false
        drawingHand = hand
        strokeView = view
        spacing = MIN_SPACING_M
        val point = stagePoint(sample.contact)
        brush.moveTip(point, view.eye, pressed = true)
        append(point)
        return true
    }

    private fun discardLostHand(now: Long) {
        val held = drawingHand ?: return
        if (now - lastHandAt <= ShellHandTracking.SAMPLE_TIMEOUT_NS) return
        points.clear()
        brush.hideTrail()
        brush.moveTip(null)
        drawingHand = null
        released[held.ordinal] = false
    }

    private fun append(point: Vector3) {
        if (points.lastOrNull()?.let { length(point - it) < spacing } == true) return
        if (points.size == MAX_POINTS) {
            // Keep the whole contour in the same mesh budget even for a slow, long stroke.
            val retained = points.filterIndexed { index, _ -> index % 2 == 0 }
            points.clear()
            points.addAll(retained)
            spacing *= 2f
        }
        points.add(point)
        brush.updateTrail(points, strokeView.eye)
    }

    override fun close() {
        points.clear()
        brush.close()
    }

    private companion object {
        const val CLOSE_RATIO = .30f
        const val OPEN_RATIO = .43f
        const val CLOSE_STRENGTH = .70f
        const val OPEN_STRENGTH = .35f
        const val MIN_SPACING_M = .003f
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
    return EnvironmentCutoutOpening(view.eye, direction, PassthroughDebugAperture.INITIAL_DISTANCE_M,
        widthDegrees.coerceIn(PassthroughDebugAperture.WIDTH_DEGREES),
        heightDegrees.coerceIn(PassthroughDebugAperture.HEIGHT_DEGREES),
        polygon.takeUnless { it.resemblesRectangle(halfWidth, halfHeight) })
}

private fun length(value: Vector3) = hypot(hypot(value.x, value.y), value.z)
