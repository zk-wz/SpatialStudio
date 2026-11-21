package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.abs
import kotlin.math.atan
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
    private var origin = Vector3.ZERO
    private var spacing = MIN_SPACING_M
    private var lastSampleAt = System.nanoTime()
    private var lastHandAt = lastSampleAt

    fun tick(sample: ShellHandTracking.Sample?, eye: Vector3?, now: Long): EnvironmentCutoutOpening? {
        if (sample == null) {
            brush.moveTip(null)
            discardLostHand(now)
            return null
        }
        if (sample.receivedAt <= lastSampleAt) return null
        lastSampleAt = sample.receivedAt

        val left = observe(sample.data.left, sample.data.leftPinch)
        val right = observe(sample.data.right, sample.data.rightPinch)
        val held = drawingHand
        if (held == null) {
            brush.moveTip((right?.tip ?: left?.tip)?.let(::stagePoint))
            if (eye == null) return null
            if (begin(Hand.RIGHT, right, eye) || begin(Hand.LEFT, left, eye)) lastHandAt = now
            return null
        }
        val reading = if (held == Hand.RIGHT) right else left
        if (reading?.pinch == null) {
            brush.moveTip(reading?.contact?.let(::stagePoint), pressed = true)
            discardLostHand(now)
            return null
        }
        lastHandAt = now
        if (reading.pinch != Pinch.OPEN) {
            val point = stagePoint(reading.contact)
            brush.moveTip(point, pressed = true)
            append(point)
            return null
        }

        drawingHand = null
        released[held.ordinal] = true
        val opening = fitPassthroughStroke(origin, points)
        points.clear()
        if (opening == null) brush.hideTrail()
        brush.moveTip(if (opening == null) stagePoint(reading.tip) else null)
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

    private fun begin(hand: Hand, sample: HandSample?, eye: Vector3): Boolean {
        if (sample == null) return false
        if (sample.pinch == Pinch.OPEN) released[hand.ordinal] = true
        if (!released[hand.ordinal] || sample.pinch != Pinch.CLOSED) return false
        drawingHand = hand
        origin = eye
        spacing = MIN_SPACING_M
        val point = stagePoint(sample.contact)
        brush.moveTip(point, pressed = true)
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
        brush.updateTrail(points, origin)
    }

    override fun close() {
        points.clear()
        brush.close()
    }

    private companion object {
        const val CLOSE_RATIO = .30f
        const val OPEN_RATIO = .55f
        const val CLOSE_STRENGTH = .70f
        const val OPEN_STRENGTH = .35f
        const val MIN_SPACING_M = .003f
        const val MAX_POINTS = 320
    }
}

/** Perspective projection preserves the hand-drawn region when the automatic distance changes. */
private fun fitPassthroughStroke(origin: Vector3, points: List<Vector3>): EnvironmentCutoutOpening? {
    if (points.size < 3) return null
    val rays = points.map { it - origin }
    val center = rays.fold(Vector3.ZERO) { sum, ray -> sum + ray }
    var direction = EnvironmentCutoutDirection.fromOffset(center)

    fun project(): List<Vector3> {
        val inverse = direction.rotation().conjugate()
        return rays.mapNotNull { ray ->
            val local = inverse.rotateVector(ray)
            if (local.z < 0f) local / -local.z else null
        }
    }

    // Recenter the tangent plane on the envelope, so the result follows the drawn region off-axis.
    repeat(2) {
        val outline = project()
        if (outline.size < 3) return null
        val x = (outline.minOf { it.x } + outline.maxOf { it.x }) / 2f
        val y = (outline.minOf { it.y } + outline.maxOf { it.y }) / 2f
        direction = EnvironmentCutoutDirection.fromOffset(direction.rotation().rotateVector(Vector3(x, y, -1f)))
    }
    val outline = project()
    if (outline.size < 3) return null
    val width = outline.maxOf { it.x } - outline.minOf { it.x }
    val height = outline.maxOf { it.y } - outline.minOf { it.y }
    if (width <= 0f || height <= 0f) return null
    val area = outline.indices.sumOf { index ->
        val a = outline[index]
        val b = outline[(index + 1) % outline.size]
        (a.x.toDouble() * b.y - b.x.toDouble() * a.y)
    }
    if (abs(area) <= 1e-6 * width * height) return null

    val shape = classifyPassthroughOutline(outline)
    val widthDegrees = Math.toDegrees((2f * atan(width / 2f)).toDouble()).toFloat()
    val heightDegrees = Math.toDegrees((2f * atan(height / 2f)).toDouble()).toFloat()
    return EnvironmentCutoutOpening(origin, direction, PassthroughDebugAperture.INITIAL_DISTANCE_M,
        widthDegrees.coerceIn(PassthroughDebugAperture.WIDTH_DEGREES),
        heightDegrees.coerceIn(PassthroughDebugAperture.HEIGHT_DEGREES), shape)
}

private fun length(value: Vector3) = hypot(hypot(value.x, value.y), value.z)
