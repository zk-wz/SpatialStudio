package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/** Both positions use the same Stage owner coordinates. */
internal data class ModelTitleCursorRay(val eye: Vector3, val point: Vector3) {
    /** A new surface under a held mouse changes its direction, never the grip's depth. */
    fun atRadius(radius: Float): Vector3? {
        val ray = point - eye
        val length = ray.length()
        return if (length > .00001f) eye + ray * (radius / length) else null
    }
}

/** Physical mouse axes expressed in Stage metres, shared by title and solid handle captures. */
internal class ModelMousePlane(val right: Vector3, val up: Vector3) {
    fun relativeAim(direction: Vector3, depth: Float, pixels: Offset): Vector3? {
        val aim = direction * depth + (right * pixels.x + up * pixels.y)
        val size = sqrt(aim.x * aim.x + aim.y * aim.y + aim.z * aim.z)
        return if (size > .00001f && size.isFinite()) aim / size else null
    }
}

/** Shared held-pointer depth operations; a target need not be a business window. */
internal interface ModelTitleDepthTarget {
    fun adjustDepth(wheelUnits: Float): Boolean?
    fun moveTitleDepth(relative: Offset, cursorRay: () -> ModelTitleCursorRay?): Boolean
    fun moveTitleDepthFromWheel(cursor: ModelTitleCursorRay): Boolean
    val titleLimitedCursorCorrections: Int
    fun clearProjectedTitlePointer()
}

/** A single pointer trajectory supplies the direction and distance of the held window grab. */
internal class ModelTitleDepthMotion private constructor(
    initialPose: ShellPose,
    private val eye: Vector3,
    viewRotation: Quat,
    private val mousePlane: ModelMousePlane,
    private val localPivot: Vector3,
    initialGrab: Vector3,
    initialDistance: Float,
    private val minimumDistance: Float,
    private val maximumDistance: Float,
    private val facingOverride: ((Vector3) -> Quat?)?,
    private val scaleRange: ClosedFloatingPointRange<Float>,
    distanceScale: ModelDistanceScale?,
    private val bodyOffset: Vector3,
) {
    private val scale = (distanceScale ?: ModelDistanceScale(initialDistance, initialPose.scale)).also {
        it.capture(length(initialPose.position + initialPose.rotation.rotateVector(bodyOffset * initialPose.scale) - eye))
    }
    private val minimumDisplayedDistance = minOf(initialDistance, minimumDistance)
    private val headForward = viewRotation.rotateVector(Vector3(0f, 0f, -1f))
    private val headUp = viewRotation.rotateVector(Vector3(0f, 1f, 0f))
    private val facingOffset = nativeFacing(initialPose.position)?.conjugate()?.times(initialPose.rotation) ?: Quat()
    private val inputPlaneDepth = abs(dot(initialGrab - eye, headForward))
    private var pointerDepth = length(initialGrab - eye)
    private var pointerDirection = (initialGrab - eye) / pointerDepth
    private var previousInput = initialGrab
    private var observedRay: ModelTitleCursorRay? = null
    private var hasRelativeMotion = false
    private var hasPhysicalRelativeInput = false
    private var surfaceConstrained = false
    private var targetGrab = initialGrab
    fun traceSample(trace: ModelDragTrace, observer: Vector3, center: Vector3) =
        trace.solve(observer, previousInput, targetGrab, center)
    private var displayedGrab = initialGrab
    val targetGrabPoint get() = targetGrab
    val displayedGrabPoint get() = displayedGrab
    private var pose = initialPose
    private var followsPointer = false
    val settled get() = targetGrab == displayedGrab
    var limitedCursorCorrections = 0
        private set

    fun pointerMove(relativePixels: Offset, cursorRay: () -> ModelTitleCursorRay?): Boolean {
        val direction = if (relativePixels == Offset.Zero) {
            if (hasRelativeMotion) return false
            directionFromPosition(cursorRay() ?: return false) ?: return false
        } else {
            hasRelativeMotion = true
            hasPhysicalRelativeInput = true
            observedRay = null
            directionFromRelative(relativePixels, cursorRay()) ?: return false
        }
        return steer(direction)
    }

    fun continuedWheelPosition(cursor: ModelTitleCursorRay): Boolean {
        if (surfaceConstrained && hasPhysicalRelativeInput) {
            // An absolute-only rehit after the body moves is not another physical mouse step.
            // Devices without relative axes keep their original optical fallback.
            observedRay=cursor
            return false
        }
        return directionFromPosition(cursor)?.let(::steer) == true
    }

    private fun steer(direction: Vector3): Boolean {
        followsPointer = true
        return retarget(direction, pointerDepth, minimumDisplayedDistance, adjustsDepth = false)
    }

    fun clearProjectedPointer() {
        observedRay = null
        hasRelativeMotion = false
    }

    private fun directionFromRelative(pixels: Offset, cursor: ModelTitleCursorRay?): Vector3? {
        val relativeAim = mousePlane.relativeAim(pointerDirection, inputPlaneDepth, pixels) ?: return null
        if (surfaceConstrained) return relativeAim
        val cursorAim = cursor?.let(::cursorDirection) ?: return relativeAim
        val correction = cursorAim - relativeAim
        val correctionSize = length(correction)
        // The hit is only a refinement of this physical step. A rehit cannot reverse the step or
        // make a small move seek an unrelated absolute position.
        val correctionLimit = length(relativeAim - pointerDirection) * CURSOR_CORRECTION_FRACTION
        if (correctionSize <= correctionLimit) return cursorAim
        limitedCursorCorrections++
        return unit(relativeAim + correction * (correctionLimit / correctionSize)) ?: relativeAim
    }

    private fun directionFromPosition(cursor: ModelTitleCursorRay): Vector3? {
        val direction = unit(cursor.point - cursor.eye) ?: return null
        val previous = observedRay
        if (previous == null) {
            observedRay = cursor
            return null
        }
        val previousDirection = unit(previous.point - previous.eye) ?: return null
        val opticalChange = direction - previousDirection
        if (dot(opticalChange, opticalChange) < DIRECTION_EPSILON_SQUARED) return null
        val currentAim = cursorDirection(cursor) ?: return null
        // Project both samples using the same displayed pose, even if the wheel moved it between reports.
        val previousAim = cursorDirection(previous) ?: return null
        observedRay = cursor
        return unit(pointerDirection + (currentAim - previousAim))
    }

    fun queue(wheelUnits: Float): Boolean {
        val depth = wheelInputDepth(pointerDepth, wheelUnits)
        return retarget(pointerDirection, depth, minimumDistance, adjustsDepth = true)
    }

    private fun retarget(direction: Vector3, depth: Float, minimumDistance: Float, adjustsDepth: Boolean): Boolean {
        val input = eye + direction * depth
        val targetDepth = length(targetGrab - eye)
        // WorldSpace extends the delta by the current target range, then projects it onto the new ray.
        val proposedDepth = if (adjustsDepth) wheelTargetDepth(targetDepth, pointerDepth, depth)
            else length(targetGrab - eye + (input - previousInput) * targetDepth)
        val near = grabDepthAtWindowDistance(direction, pose.rotation, minimumDistance)
        val far = grabDepthAtWindowDistance(direction, pose.rotation, maximumDistance)
        val bounded = proposedDepth.coerceIn(near, far)
        val next = eye + direction * bounded
        pointerDirection = direction
        // At the product's hard stops, keep the input close enough that reversing the wheel responds immediately.
        pointerDepth = if (adjustsDepth && targetDepth > 0f)
            (depth + (bounded - proposedDepth) / targetDepth).coerceAtLeast(0f) else depth
        previousInput = eye + direction * pointerDepth
        if (next == targetGrab) return false
        targetGrab = next
        return true
    }

    fun advance(seconds: Float, finish: Boolean = false): ShellPose {
        if (settled || !finish && seconds <= 0f) return pose
        val next = if (finish) targetGrab else displayedGrab + (targetGrab - displayedGrab) * FOLLOW_WEIGHT
        displayedGrab = if (length(targetGrab - next) < 0.00001f) targetGrab else next
        val direction = unit(displayedGrab - eye) ?: return pose
        val previousOffset = pose.rotation.rotateVector(localPivot * pose.scale)
        val rotation = if (followsPointer)
            nativeFacing(displayedGrab - previousOffset)?.times(facingOffset)?.normalize() ?: pose.rotation
            else pose.rotation
        var radius = length(displayedGrab - previousOffset - eye)
            .coerceIn(minimumDisplayedDistance, maximumDistance)
        // Scale and the local grab offset depend on the same window-center distance.
        repeat(4) {
            val offset = rotation.rotateVector(localPivot * scaleAtGroup(direction, rotation, radius))
            radius = length(displayedGrab - offset - eye).coerceIn(minimumDisplayedDistance, maximumDistance)
        }
        val visualScale = scaleAtGroup(direction, rotation, radius)
        val offset = rotation.rotateVector(localPivot * visualScale)
        val grab = eye + direction * grabRayDistance(direction, offset, radius)
        return ShellPose(grab - offset, rotation, visualScale).also { pose = it }
    }

    fun floorSight(localGrip: Vector3 = localPivot) = SceneFloorSight(eye,eye+pointerDirection,localGrip,::scaleAt)

    /** A real support surface consumed the inward depth request. Make its actual grip the
     * next integration baseline, so no latent remote target can keep moving after input stops. */
    fun constrainTo(actual: ShellPose) {
        surfaceConstrained=true
        val grip=actual.compose(ShellPose(localPivot)).position
        // Retain the physical optical direction. Reprojecting it from the moved
        // model would feed the rendered surface back into the mouse aim.
        pointerDepth=dot(grip-eye,pointerDirection).coerceAtLeast(0f)
        previousInput=eye+pointerDirection*pointerDepth
        pose=actual
        targetGrab=grip
        displayedGrab=grip
    }

    fun releaseSurfaceConstraint() { surfaceConstrained=false }

    fun scaleAt(radius: Float) = scale.factor(radius).coerceIn(scaleRange)

    private fun nativeFacing(position: Vector3) = if (facingOverride != null) facingOverride.invoke(position)
        else ModelSpatialDrag.facing(position, eye, headForward, headUp)

    private fun cursorDirection(cursor: ModelTitleCursorRay): Vector3? {
        val ray = unit(cursor.point - cursor.eye) ?: return null
        val offset = pose.rotation.rotateVector(localPivot * pose.scale) + (eye - cursor.eye)
        val depth = grabRayDistance(ray, offset, length(pose.position - eye))
        return unit(cursor.eye + ray * depth - eye)
    }

    /** The grip group can include an open panel, but only the body center determines size. */
    private fun scaleAtGroup(ray: Vector3, rotation: Quat, radius: Float): Float {
        var visual = scaleAt(radius)
        if (bodyOffset == Vector3.ZERO) return visual
        repeat(8) {
            val gripOffset = rotation.rotateVector(localPivot * visual)
            val group = ray * grabRayDistance(ray, gripOffset, radius) - gripOffset
            visual = scaleAt(length(group + rotation.rotateVector(bodyOffset * visual)))
        }
        return visual
    }

    private fun grabDepthAtWindowDistance(ray: Vector3, rotation: Quat, radius: Float): Float =
        grabRayDistance(ray, rotation.rotateVector(localPivot * scaleAtGroup(ray, rotation, radius)), radius)

    companion object {
        private const val FOLLOW_WEIGHT = .3f
        private const val WHEEL_DEPTH_METRES = .06f
        private const val CURSOR_CORRECTION_FRACTION = .5f
        private const val DIRECTION_EPSILON_SQUARED = 1e-8f

        fun wheelUnits(scroll: Float) = -scroll.coerceIn(-4f, 4f)
        fun wheelInputDepth(before: Float, units: Float) = (before + units * WHEEL_DEPTH_METRES).coerceAtLeast(0f)
        fun wheelTargetDepth(target: Float, before: Float, after: Float) = target * (1f + after - before)

        fun grabRayDistance(ray: Vector3, offset: Vector3, distance: Float): Float {
            val along = dot(ray, offset)
            val perpendicular = offset - ray * along
            return along + sqrt((distance * distance - dot(perpendicular, perpendicular)).coerceAtLeast(0f))
        }

        fun localPivot(pose: ShellPose, eye: Vector3, pointer: Vector3, planeZ: Float): Vector3? {
            val plane = pose.compose(ShellPose(Vector3(0f, 0f, planeZ))).position
            val normal = pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
            val pressedPoint = ModelGesturePlane.intersect(plane, normal, pointer, eye) ?: return null
            return pose.relative(ShellPose(pressedPoint)).position
        }

        fun begin(
            pose: ShellPose,
            eye: Vector3,
            localPivot: Vector3,
            viewRotation: Quat = Quat(),
            mousePlane: ModelMousePlane = ModelMousePlane(Vector3(1f, 0f, 0f), Vector3(0f, 1f, 0f)),
            minimumDistance: Float = ModelWindowLimits.MIN_DISTANCE_M,
            maximumDistance: Float = ModelWindowLimits.MAX_DISTANCE_M,
            facing: ((Vector3) -> Quat?)? = null,
            scaleRange: ClosedFloatingPointRange<Float> = 0f..Float.POSITIVE_INFINITY,
            distanceScale: ModelDistanceScale? = null,
            bodyOffset: Vector3 = Vector3.ZERO,
        ): ModelTitleDepthMotion? {
            val grab = pose.compose(ShellPose(localPivot)).position
            if (unit(grab - eye) == null) return null
            return ModelTitleDepthMotion(pose, eye, viewRotation, mousePlane, localPivot, grab,
                length(pose.position - eye), minimumDistance, maximumDistance, facing, scaleRange, distanceScale, bodyOffset)
        }

        private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
        private fun length(value: Vector3) = sqrt(dot(value, value))
        private fun unit(value: Vector3) = length(value).takeIf { it > .00001f && it.isFinite() }?.let { value / it }
    }
}
