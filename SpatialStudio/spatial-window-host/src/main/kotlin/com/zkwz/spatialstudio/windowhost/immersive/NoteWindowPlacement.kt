package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

internal const val NOTE_GAP_M = .035f

/** Both notebook leaves fill the open book's two body heights; the first leaf begins at the binding's right edge. */
internal fun WidgetMenuTarget.menuPose(body: ShellPose, half: Vector3, width: Float, height: Float,
    precedingAspect: Float? = null, contact: DeskPropKind? = null): ShellPose {
    val neutral = if (contact == DeskPropKind.BLACKBOARD) body.rotation
        else kind.menuCounterTurn?.let { body.rotation.times(it) } ?: body.rotation
    val notebook = kind == DeskWidgetKind.NOTEBOOK
    val gap = NOTE_GAP_M * if (notebook) body.scale else 1f
    val openHeight = 4f * half.y * body.scale
    val scale = if (notebook) openHeight / height else 1f
    val edge = body.position + body.rotation.rotateVector(Vector3(half.x * body.scale + gap,
        if (notebook) half.y * body.scale else 0f, half.z * body.scale))
    val precedingWidth = precedingAspect?.let { openHeight * it + gap } ?: 0f
    return ShellPose(edge + neutral.rotateVector(Vector3(precedingWidth + width * scale * .5f, 0f, 0f)), neutral, scale)
}

/** The upright card sits beside the fixed platter, not at the front of its animated volume. */
internal fun audioDiscMenuPose(body: ShellPose, modelCenter: Vector3, width: Float, height: Float): ShellPose {
    val platter = discTopTilt.rotateVector(Vector3(0f, AudioDiscShape.restHeightM, 0f)) - modelCenter
    val compact = WindowContainerSpecs.AUDIO_PLAYER
    val compactHeight = width * compact.heightDp / compact.widthDp
    val offset = platter + Vector3(AudioDiscShape.bounds.halfExtent.x + NOTE_GAP_M + width*.5f,
        (compactHeight-height)*.5f, 0f)
    return ShellPose(body.position + body.rotation.rotateVector(offset * body.scale), body.rotation, body.scale)
}

/** Snapshot the head ray once at summon. Only the object, not its position, stays upright. */
internal fun DeskWidgetKind.summonPose(eye: Vector3, headRotation: Quat): ShellPose = ShellPose(
    eye + headRotation.rotateVector(Vector3(0f, 0f, -.94f)),
    EulerAngles(yaw = headRotation.toEulerAngles().yaw + presentationYaw).toQuat(),
)

internal fun ImmersiveScene.openDeskNoteEditor(widgetId: String) = host.noteWindows.edit(this, widgetId)
internal fun ImmersiveScene.closeDeskNoteEditor(widgetId: String) = host.noteWindows.bookUnbound(this, widgetId)

internal fun WidgetMenuTarget.menuSpec(audioSettingsExpanded: Boolean = false) = when {
    clipboardFor != null -> WindowContainerSpecs.NOTE_CLIPBOARD
    kind == DeskWidgetKind.NOTEBOOK -> WindowContainerSpecs.NOTE_EDITOR
    kind == DeskWidgetKind.AUDIO_VISUALIZER -> if (audioSettingsExpanded) WindowContainerSpecs.AUDIO_SETTINGS else WindowContainerSpecs.AUDIO_PLAYER
    else -> WindowContainerSpecs.WIDGET_TOOLS
}

internal val DeskWidgetKind.menuTitle get() = when (this) {
    DeskWidgetKind.NOTEBOOK -> R.string.note_editor_title
    DeskWidgetKind.CALENDAR -> R.string.desk_widget_calendar
    DeskWidgetKind.CLOCK -> R.string.desk_widget_clock
    DeskWidgetKind.AUDIO_VISUALIZER -> R.string.desk_widget_audio
}

private fun ImmersiveScene.menuFor(widgetId: String) =
    host.registry.windows.value.values.firstOrNull { it.widgetMenu?.widgetId == widgetId }

internal fun ImmersiveScene.openWidgetMenu(widgetId: String, kind: DeskWidgetKind): Boolean {
    val existing = menuFor(widgetId)
    if (existing != null) {
        if (existing.state == WindowState.OPEN) host.closeWindow(existing.windowId)
        return true
    }
    return host.registerWidgetMenu(com.zkwz.spatialstudio.runtime.api.Ids.newWindowId(), WidgetMenuTarget(widgetId, kind), this)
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
