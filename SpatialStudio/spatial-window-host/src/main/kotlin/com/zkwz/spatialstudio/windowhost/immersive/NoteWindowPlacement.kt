package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

internal const val MODEL_TURN_STEP_DEGREES = 15f
internal const val NOTE_GAP_M = .035f
internal const val BOOK_RIGHT_TURN = 2f * MODEL_TURN_STEP_DEGREES
private val editorCounterTurn = EulerAngles(yaw = -BOOK_RIGHT_TURN).toQuat()

/** The edge gap and panel width are physical lengths, independent of the book's press and resize scales. */
internal fun noteEditorPose(book: ShellPose, half: Vector3, panelHalfWidth: Float): ShellPose {
    val neutral = book.rotation.times(editorCounterTurn)
    val rightEdge = book.position + book.rotation.rotateVector(Vector3(half.x * book.scale + NOTE_GAP_M, 0f, half.z * book.scale))
    return ShellPose(rightEdge + neutral.rotateVector(Vector3(panelHalfWidth, 0f, 0f)), neutral)
}

/** Horizontal bearings in owner space, increasing to the observer's right. */
internal class NoteView(private val eye: Vector3, private val forward: Vector3) {
    private val right = Vector3(-forward.z, 0f, forward.x)
    fun lateral(point: Vector3) = (point.x - eye.x) * right.x + (point.z - eye.z) * right.z
    fun bearing(point: Vector3) = atan2(lateral(point), (point.x - eye.x) * forward.x + (point.z - eye.z) * forward.z)

    fun newBookCenter(bookRadius: Float, panelRadius: Float, windows: List<ClosedFloatingPointRange<Float>>, left: Float): Vector3 {
        // Reserve a left-hand lane for the book and the attached editor together.
        val depth = maxOf(.94f, 2f * (bookRadius + panelRadius + NOTE_GAP_M))
        var x = minOf(left, -depth * tan((BOOK_RIGHT_TURN * PI / 180).toFloat()))
        for (window in windows.asReversed()) {
            val range = hypot(x, depth)
            val book = asin(bookRadius / range)
            val editor = asin(panelRadius / range)
            val gap = atan2(NOTE_GAP_M, range)
            val angle = atan2(x, depth)
            if (angle - book >= window.endInclusive || angle + book + 2f * (gap + editor) <= window.start) continue
            // Keep the entire book + editor sector outside the left-edge sightline, not just outside the window's metre width.
            if (abs(window.start) < PI / 2) x = minOf(x,
                (depth * sin(window.start) - bookRadius - 2f * (panelRadius + NOTE_GAP_M)) / cos(window.start))
        }
        return eye + right * x + forward * depth + Vector3(0f, -.12f, 0f)
    }

    fun uprightFacing(center: Vector3): Quat = shellFacingViewer(center, Vector3(eye.x, center.y, eye.z))
}

/** Reserve space at summon; never move an open editor away from its book to dodge a window. */
internal fun ImmersiveScene.noteObstacles(view: NoteView, source: WindowId?): List<ClosedFloatingPointRange<Float>> =
    windows.values.mapNotNull { window ->
        if (window.minimized || !window.root.enabled || window.desktopAlpha <= 0f || (window.id != source &&
                host.registry.windows.value[window.id]?.contentSource != WindowContentSource.HOST_WIDGETS)) return@mapNotNull null
        val middle = view.bearing(window.root.convertPositionTo(Vector3.ZERO, owner))
        var left = middle
        var right = middle
        for (corner in window.presentedGeometry.corners()) {
            val delta = view.bearing(window.root.convertPositionTo(corner, owner)) - middle
            val angle = middle + atan2(sin(delta), cos(delta))
            left = minOf(left, angle)
            right = maxOf(right, angle)
        }
        left..right
    }.sortedBy { it.start }

internal fun ImmersiveScene.openDeskNoteEditor(widgetId: String) = host.noteWindows.edit(this, widgetId)
internal fun ImmersiveScene.closeDeskNoteEditor(widgetId: String) = host.noteWindows.bookUnbound(this, widgetId)

/** The issued paper is independent from the moment it appears. */
internal fun ImmersiveScene.notePaperPlacement(book: String, size: LinuxWindowSizing, density: Float): ShellPresentationMemory? {
    val bounds = modelPlacement.deskNoteBounds(book) ?: return null
    val head = placementPose() ?: return null
    val viewer = owner.convertPositionFrom(head.position, null)
    val facing = spatialFacing(bounds.center, viewer, head) ?: return null
    val right = facing.rotateVector(Vector3(1f, 0f, 0f))
    val normal = facing.rotateVector(Vector3(0f, 0f, 1f))
    fun project(v: Vector3, axis: Vector3) = v.x * axis.x + v.y * axis.y + v.z * axis.z
    val eyeDepth = project(viewer - bounds.center, normal)
    // Enclose the *projected* book, including its nearer corners. Separating only the two centers
    // or using its unrotated mesh width can still put the paper over a large tilted notebook.
    var edge = 0f
    for (x in -1..1 step 2) for (y in -1..1 step 2) for (z in -1..1 step 2) {
        val dx = x * bounds.half.x; val dy = y * bounds.half.y; val dz = z * bounds.half.z
        val d = eyeDepth - (dx * normal.x + dy * normal.y + dz * normal.z)
        if (d <= 0f) return null
        edge = maxOf(edge, (dx * right.x + dy * right.y + dz * right.z) * eyeDepth / d)
    }
    val ppm = ModelWindowPlacement.layoutPixelsPerMeter(defaultPixelsPerMeter(), density)
    val offsetToEye = viewer - bounds.center
    val scale = ModelWindowPlacement.poseScale(kotlin.math.sqrt(project(offsetToEye, offsetToEye)))
    val pose = ShellPose(bounds.center + right * (edge + NOTE_GAP_M + size.width * scale / (2f * ppm)), facing, scale)
    val reference = ShellStageReference(owner.convertPositionTo(Vector3.ZERO, null), owner.convertRotationTo(Quat(), null),
        owner.convertScaleTo(Vector3(1f), null).x)
    return ShellPresentationMemory(pose.position, pose.rotation.toEulerAngles(), ppm, reference, visualScale = scale, distanceScaleBase = scale)
}
