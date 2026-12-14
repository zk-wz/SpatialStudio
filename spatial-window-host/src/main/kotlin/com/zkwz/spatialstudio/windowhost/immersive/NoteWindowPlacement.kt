package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

internal const val NOTE_GAP_M = .035f
internal const val AUDIO_PANEL_BOTTOM_GAP_M = .006f
internal const val WIDGET_PANEL_FOLD_DEGREES = 20f
internal const val WIDGET_SUMMON_DISTANCE_M = .94f

/** Manual yaw remains part of the physical body, not the panels' facing reference. */
internal fun widgetTurnedRotation(rotation: Quat, yaw: Float): Quat =
    if (yaw == 0f) rotation else EulerAngles(yaw = yaw).toQuat().times(rotation).normalize()

internal fun widgetMenuReference(body: ShellPose, manualYaw: Float): ShellPose =
    body.copy(rotation = widgetTurnedRotation(body.rotation, -manualYaw))

/** One observer-relative vertical plane for both leaves. Refresh on open or body translation,
 * never during a stationary toolbar turn, content resize or head-only movement. */
internal class WidgetMenuFacing {
    private var position: Vector3? = null
    private var rotation: Quat? = null

    fun resolve(body: ShellPose, viewer: Vector3?): Quat {
        val previous = rotation ?: EulerAngles(yaw = body.rotation.toEulerAngles().yaw).toQuat()
        if (viewer != null && position != body.position) {
            position = body.position
            rotation = uprightFacing(body.position, viewer, previous)
        }
        return rotation ?: previous
    }

    fun reset() { position = null; rotation = null }
}

/** Hinge at the inner edge: each outer edge folds toward the viewer (+Z of the neutral frame). */
private fun foldedWidgetPanel(edge: Vector3, neutral: Quat, side: Float, width: Float, scale: Float): ShellPose {
    val rotation = neutral.times(EulerAngles(yaw = -side * WIDGET_PANEL_FOLD_DEGREES).toQuat()).normalize()
    return ShellPose(edge + rotation.rotateVector(Vector3(side * width * scale * .5f, 0f, 0f)), rotation, scale)
}

/** Project the unturned body onto the observer's shared upright frame, including pitch/roll.
 * Both inner edges use the same front line, independently of the shape's authored rotation. */
internal fun WidgetMenuTarget.menuPose(body: ShellPose, half: Vector3, width: Float, height: Float,
    neutral: Quat): ShellPose {
    val notebook = kind == DeskWidgetKind.NOTEBOOK
    val factor = body.accessoryScale(kind.defaultScale)
    val gap = NOTE_GAP_M * factor
    val scale = if (notebook) 4f * half.y * kind.defaultScale / height * factor else factor
    val side = if (libraryFor != null) -1f else 1f
    val relative = neutral.conjugate().times(body.rotation)
    val modelX = relative.rotateVector(Vector3(half.x, 0f, 0f))
    val modelY = relative.rotateVector(Vector3(0f, half.y, 0f))
    val modelZ = relative.rotateVector(Vector3(0f, 0f, half.z))
    val halfWidth = (abs(modelX.x) + abs(modelY.x) + abs(modelZ.x)) * body.scale
    val halfHeight = (abs(modelX.y) + abs(modelY.y) + abs(modelZ.y)) * body.scale
    val front = (abs(modelX.z) + abs(modelY.z) + abs(modelZ.z)) * body.scale
    val edge = body.position + neutral.rotateVector(Vector3(side * (halfWidth + gap),
        if (notebook) height * scale * .5f - halfHeight else 0f, front))
    return foldedWidgetPanel(edge, neutral, side, width, scale)
}

/** The upright card sits beside the fixed platter, not at the front of its animated volume. */
internal fun audioDiscMenuPose(body: ShellPose, modelCenter: Vector3, width: Float, height: Float, neutral: Quat): ShellPose {
    val platter = Vector3(0f, AudioDiscShape.restHeightM, 0f) - modelCenter
    // The default 180% speaker is a physical model size, not a UI magnification factor.
    val panelScale = body.accessoryScale(DeskWidgetKind.AUDIO_VISUALIZER.defaultScale)
    val offset = Vector3(AudioDiscShape.meterPickRadiusM * body.scale + NOTE_GAP_M * panelScale,
        (AUDIO_PANEL_BOTTOM_GAP_M + height * .5f) * panelScale, 0f)
    val center = body.position + body.rotation.rotateVector(platter * body.scale)
    return foldedWidgetPanel(center + neutral.rotateVector(offset), neutral, 1f, width, panelScale)
}

/** Snapshot the head ray once at summon. Only the object, not its position, stays upright. */
internal fun DeskWidgetKind.summonPose(eye: Vector3, headRotation: Quat): ShellPose = ShellPose(
    eye + headRotation.rotateVector(Vector3(0f, 0f, -WIDGET_SUMMON_DISTANCE_M)),
    EulerAngles(yaw = headRotation.toEulerAngles().yaw + presentationYaw).toQuat(),
    defaultScale,
)

internal fun ImmersiveScene.closeDeskNoteEditor(widgetId: String) = host.noteWindows.bookUnbound(this, widgetId)

internal fun WidgetMenuTarget.menuSpec() = when {
    libraryFor != null -> WindowContainerSpecs.NOTE_LIBRARY
    kind == DeskWidgetKind.NOTEBOOK -> WindowContainerSpecs.NOTE_EDITOR
    kind == DeskWidgetKind.AUDIO_VISUALIZER -> WindowContainerSpecs.AUDIO_PLAYER
    else -> WindowContainerSpecs.WIDGET_TOOLS
}

internal val DeskWidgetKind.menuTitle get() = when (this) {
    DeskWidgetKind.NOTEBOOK -> R.string.note_editor_title
    DeskWidgetKind.CALENDAR -> R.string.desk_widget_calendar
    DeskWidgetKind.CLOCK -> R.string.desk_widget_clock
    DeskWidgetKind.AUDIO_VISUALIZER -> R.string.desk_widget_audio
}

private fun ImmersiveScene.menuFor(widgetId: String) =
    host.registry.windows.value.values.firstOrNull { it.widgetMenu?.widgetId == widgetId && it.widgetMenu.libraryFor == null }

internal fun ImmersiveScene.widgetMenuOpen(widgetId: String): Boolean =
    menuFor(widgetId)?.state.let { it == WindowState.OPEN || it == WindowState.OPENING }

/** Explicit open/close intent also serves restoration; restoring an open panel must not toggle it shut. */
internal fun ImmersiveScene.setWidgetMenuOpen(widgetId: String, kind: DeskWidgetKind, open: Boolean): Boolean {
    if (kind == DeskWidgetKind.NOTEBOOK) return host.noteWindows.setOpen(this, widgetId, open)
    val existing = menuFor(widgetId)
    if (existing != null) {
        if (open) return existing.state == WindowState.OPEN || existing.state == WindowState.OPENING
        if (existing.state != WindowState.OPEN) return false
        host.closeWindow(existing.windowId)
        return true
    }
    return !open || host.registerWidgetMenu(com.zkwz.spatialstudio.runtime.api.Ids.newWindowId(), WidgetMenuTarget(widgetId, kind), this)
}

internal fun ImmersiveScene.closeWidgetMenu(widgetId: String) {
    val record = menuFor(widgetId) ?: return
    if (record.state == WindowState.OPEN) host.closeWindow(record.windowId)
}

/** The issued paper is independent from the moment it appears. */
internal fun ImmersiveScene.notePaperPlacement(book: String, size: LinuxWindowSizing, density: Float): ShellPresentationMemory? {
    val bounds = modelPlacement.deskNoteBounds(book) ?: return null
    val head = placementPose() ?: return null
    val viewer = owner.convertPositionFrom(head.position, null)
    val facing = spatialFacing(bounds.center, viewer, head) ?: return null
    val editorOpen = host.registry.windows.value.values.any {
        it.widgetMenu?.widgetId == book && it.widgetMenu.libraryFor == null && it.state == WindowState.OPEN
    }
    val right = facing.rotateVector(Vector3(if (editorOpen) -1f else 1f, 0f, 0f))
    val normal = facing.rotateVector(Vector3(0f, 0f, 1f))
    fun project(v: Vector3, axis: Vector3) = v.x * axis.x + v.y * axis.y + v.z * axis.z
    val eyeDepth = project(viewer - bounds.center, normal)
    // When the book stays open, issue beyond the left library rather than covering either panel.
    // Enclose the *projected* book, including its nearer corners. Separating only the two centers
    // or using its unrotated mesh width can still put the paper over a large tilted notebook.
    var edge = 0f
    for (x in -1..1 step 2) for (y in -1..1 step 2) for (z in -1..1 step 2) {
        val dx = x * bounds.half.x; val dy = y * bounds.half.y; val dz = z * bounds.half.z
        val d = eyeDepth - (dx * normal.x + dy * normal.y + dz * normal.z)
        if (d <= 0f) return null
        edge = maxOf(edge, (dx * right.x + dy * right.y + dz * right.z) * eyeDepth / d)
    }
    if (editorOpen) {
        val libraryId = host.registry.windows.value.values.firstOrNull {
            it.widgetMenu?.widgetId == book && it.widgetMenu.libraryFor != null && it.state == WindowState.OPEN
        }?.windowId
        val library = libraryId?.let(windows::get)
        if (library != null) {
            val panel = library.shellPose()
            val geometry = library.geometry
            for (x in -1..1 step 2) for (y in -1..1 step 2) {
                val offset = panel.compose(ShellPose(Vector3(x * geometry.widthM * .5f, y * geometry.heightM * .5f, 0f))).position - bounds.center
                val depth = eyeDepth - project(offset, normal)
                if (depth > 0f) edge = maxOf(edge, project(offset, right) * eyeDepth / depth)
            }
        }
    }
    val ppm = ModelWindowPlacement.layoutPixelsPerMeter(defaultPixelsPerMeter(), density)
    val offsetToEye = viewer - bounds.center
    val scale = ModelWindowPlacement.poseScale(kotlin.math.sqrt(project(offsetToEye, offsetToEye)))
    val pose = ShellPose(bounds.center + right * (edge + NOTE_GAP_M + size.width * scale / (2f * ppm)), facing, scale)
    val reference = ShellStageReference(owner.convertPositionTo(Vector3.ZERO, null), owner.convertRotationTo(Quat(), null),
        owner.convertScaleTo(Vector3(1f), null).x)
    return ShellPresentationMemory(pose.position, pose.rotation.toEulerAngles(), ppm, reference, visualScale = scale, distanceScaleBase = scale)
}
