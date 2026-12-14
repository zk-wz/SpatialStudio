package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Snapshot in the model's uncompressed, unscaled local space. The model root itself never moves on menu open/close. */
internal class WidgetGripFrame private constructor(private val localCenter: Vector3) {
    val bodyOffset get() = localCenter * -1f

    fun centerOf(body: ShellPose): Vector3 = if (localCenter == Vector3.ZERO) body.position
        else body.position + body.rotation.rotateVector(localCenter * body.scale)

    fun groupPose(body: ShellPose) = body.copy(position = centerOf(body))

    fun beginDrag(body: ShellPose, point: Vector3, depthPivot: Vector3? = null,
        profile: ModelDistanceProfile = ModelDistanceProfile.WINDOW) =
        ModelSpatialDrag.fromPointerHit(centerOf(body), point, body.scale, depthPivot, profile)

    inline fun alignedBody(motion: ModelSpatialDrag, body: ShellPose, designTurn: Quat?, scale: Float = body.scale, facing: (Vector3) -> Quat?): ShellPose =
        bodyFrom(motion.alignedPose(body, scale, designTurn, facing))

    fun bodyFrom(group: ShellPose): ShellPose = if (localCenter == Vector3.ZERO) group
        else group.copy(position = group.position - group.rotation.rotateVector(localCenter * group.scale))

    fun scaledBody(group: ShellPose, eye: Vector3, curve: ModelDistanceScale, range: ClosedFloatingPointRange<Float>): ShellPose {
        var scale = group.scale
        repeat(8) {
            val body = bodyFrom(group.copy(scale = scale))
            scale = curve.factor((body.position - eye).length()).coerceIn(range)
        }
        return bodyFrom(group.copy(scale = scale))
    }

    companion object {
        val BODY = WidgetGripFrame(Vector3.ZERO)
        fun from(bounds: ContactBounds) = WidgetGripFrame((bounds.min + bounds.max) * .5f)
    }
}

/** Union with the four corners of the displayed rectangle, expressed in the body's local axes. */
internal fun ContactBounds.includePanel(local: ShellPose, geometry: ModelGeometry): ContactBounds {
    val x = local.rotation.rotateVector(Vector3(geometry.widthM * local.scale * .5f, 0f, 0f))
    val y = local.rotation.rotateVector(Vector3(0f, geometry.heightM * local.scale * .5f, 0f))
    val extent = Vector3(abs(x.x) + abs(y.x), abs(x.y) + abs(y.y), abs(x.z) + abs(y.z))
    val low = local.position - extent
    val high = local.position + extent
    return ContactBounds(Vector3(minOf(min.x, low.x), minOf(min.y, low.y), minOf(min.z, low.z)),
        Vector3(maxOf(max.x, high.x), maxOf(max.y, high.y), maxOf(max.z, high.z)))
}
