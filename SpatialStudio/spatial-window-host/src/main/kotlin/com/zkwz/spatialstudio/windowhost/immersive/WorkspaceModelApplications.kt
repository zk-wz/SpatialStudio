package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialDragValue
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.sqrt

/** V2 model-only contract: native model UI and whole-Entity dragging in the existing Stage. */
internal interface WorkspaceModelApplication {
    val contractVersion: Int get() = 2
    val applicationId: String
    val instanceId: WindowId
    val title: String
    val modelRoot: Entity?
    val captured: Boolean
    val running: Boolean
    val visible: Boolean
    fun open(): Boolean
    fun ownsEntity(entity: Entity): Boolean
    fun isDragTarget(entity: Entity): Boolean = ownsEntity(entity)
    fun handleTap(entity: Entity): Boolean = false
    fun captureInput()
    fun pause()
    fun visibilityChanged(value: Boolean)
    fun recenter()
    fun tick(time: Long)
    fun dispose()
}

internal data class WorkspaceModelApplicationDefinition(val applicationId: String, val title: String,
    val create: (ImmersiveScene, WindowId, String) -> WorkspaceModelApplication)

/** Owns instance identity, lifecycle and the sole controller owner; a planar HUD is only a child UI. */
internal class WorkspaceModelApplications(private val scene: ImmersiveScene) {
    private val definitions = linkedMapOf<String, WorkspaceModelApplicationDefinition>()
    private val entries = mutableStateMapOf<WindowId, WorkspaceModelApplication>()
    val instances: Map<WindowId, WorkspaceModelApplication> get() = entries
    var focusedId by mutableStateOf<WindowId?>(null); private set
    val inputOwnerId: WindowId? get() = instances.values.firstOrNull { it.captured }?.instanceId
    private data class Drag(val id: WindowId, val root: Entity, val start: Vector3, val resumeInput: Boolean,
        var delta: Vector3 = Vector3.ZERO)
    private var drag: Drag? = null
    private data class Contact(val id: WindowId, val pointer: Long, val entity: Entity, val start: Vector3)
    private var contact: Contact? = null
    private val canAcquireInput: Boolean get() = scene.acceptsInput && !scene.modelDragActive &&
        scene.interactions.capture == null && !scene.uiInput.hasCapture && !scene.shell.spanEditActive &&
        !scene.shell.transitions.preparing && !scene.panels.modal(scene.focused)
    val draggingId: WindowId? get() = drag?.id
    val isDragging get() = drag != null
    fun register(definition: WorkspaceModelApplicationDefinition) {
        check(definitions.putIfAbsent(definition.applicationId, definition) == null)
    }
    fun contains(id: WindowId?) = id != null && instances.containsKey(id)
    fun title(id: WindowId?) = instances[id]?.title

    fun open(applicationId: String, slot: String) {
        if (!BuildConfig.DEBUG || !scene.acceptsInput || !scene.presentationReady) return
        require(slot.matches(Regex("[A-Z]")))
        val definition = checkNotNull(definitions[applicationId])
        val id = WindowId("model-app-$applicationId-${slot.lowercase()}")
        if (instances.containsKey(id)) { restore(id); return }
        val instance = definition.create(scene, id, "${definition.title} $slot")
        check(instance.contractVersion == 2 && instance.instanceId == id && instance.applicationId == applicationId)
        entries[id] = instance
        if (!instance.open()) { entries.remove(id); instance.dispose(); return }
        check(instance.modelRoot != null)
        report(instance, "opened")
    }

    fun isDragTarget(entity: Entity) = instances.values.any { it.visible && it.isDragTarget(entity) }
    /** Model taps share the same real Down/Up and capture owner as window/content operations. */
    fun pointer(info: SpatialPointerInfo): Boolean {
        val pointer = info.pointerId.value
        val held = contact
        if (held != null) {
            if (held.pointer != pointer) return false
            if (!scene.acceptsInput || instances[held.id]?.visible != true ||
                !scene.interactions.refresh(ShellInputOwner.MODEL_APPLICATION, held.id, pointer)) {
                cancelPointer(); return true
            }
            if (info.isUpEvent() || !info.pressed) endPointer(pointer, cancelled = false)
            else point(info)?.let { current ->
                val delta = current - held.start
                scene.memberClick.move(ShellInputOwner.MODEL_APPLICATION, pointer,
                    sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z), 0f)
            }
            return true
        }
        if (!info.isDownEvent() || !canAcquireInput) return false
        val entity = info.targetedEntity ?: return false
        val target = instances.values.firstOrNull { it.visible && it.ownsEntity(entity) } ?: return false
        val start = point(info) ?: return false
        if (!scene.interactions.begin(ShellInputOwner.MODEL_APPLICATION, target.instanceId, pointer)) return false
        contact = Contact(target.instanceId, pointer, entity, start)
        scene.memberClick.down(ShellInputOwner.MODEL_APPLICATION, target.instanceId, pointer, 0f, 0f)
        scene.activate(target.instanceId)
        return true
    }
    private fun point(info: SpatialPointerInfo): Vector3? {
        if (!info.x.isFinite() || !info.y.isFinite() || !info.z.isFinite()) return null
        return scene.content?.convertPosition(Vector3(info.x, info.y, info.z), ViewCoordinateSpace.Local, scene.owner)
    }
    fun refreshPointer(pointer: Long) {
        contact?.takeIf { it.pointer == pointer }?.let {
            scene.interactions.refresh(ShellInputOwner.MODEL_APPLICATION, it.id, pointer)
        }
    }
    fun endPointer(pointer: Long, cancelled: Boolean) {
        val held = contact?.takeIf { it.pointer == pointer } ?: return
        contact = null
        val completed = drag
        drag = null
        val clicked = if (cancelled) {
            scene.memberClick.cancel(ShellInputOwner.MODEL_APPLICATION, pointer); null
        } else scene.memberClick.up(ShellInputOwner.MODEL_APPLICATION, pointer)
        scene.interactions.finish(ShellInputOwner.MODEL_APPLICATION, held.id, pointer)
        val instance = instances[held.id] ?: return
        if (completed != null) {
            report(instance, if (cancelled) "drag_cancelled" else "drag_ended")
            if (!cancelled && completed.resumeInput && scene.acceptsInput && instance.visible && focusedId == held.id)
                capture(held.id)
        } else if (clicked == held.id && instance.visible) captureHit(held.entity)
    }
    fun cancelPointer() { contact?.let { endPointer(it.pointer, cancelled = true) } }
    private fun captureHit(entity: Entity?) {
        if (entity == null || !canAcquireInput) return
        val target = instances.values.firstOrNull { it.visible && it.ownsEntity(entity) } ?: return
        scene.activate(target.instanceId)
        if (!target.handleTap(entity)) capture(target.instanceId)
    }
    fun capture(id: WindowId) {
        if (!canAcquireInput) return
        val target = instances[id]?.takeIf {it.visible} ?: return
        if (target.captured) return
        instances.values.forEach { it.pause() }
        scene.activate(target.instanceId)
        target.captureInput()
        report(target, if (target.captured) "input_acquired" else "input_rejected")
    }
    fun onFocus(id: WindowId?) {
        if (contact?.id?.let { it != id } == true) cancelPointer()
        val previous = inputOwnerId
        focusedId = id?.takeIf(::contains)
        instances.values.filter { it.instanceId != id }.forEach { it.pause() }
        if (previous != null && previous != inputOwnerId) instances[previous]?.let { report(it, "input_released") }
    }
    fun pauseInput(): Boolean {
        val target = instances[inputOwnerId] ?: return false
        target.pause(); report(target, "input_released"); return true
    }
    fun pauseAll() { cancelPointer(); instances.values.forEach { it.pause() } }
    fun pause(id: WindowId) { instances[id]?.let { it.pause(); report(it, "paused") } }
    private fun onMinimize(id: WindowId) { if(contact?.id==id)cancelPointer(); instances[id]?.let { it.pause(); it.visibilityChanged(false); report(it, "minimized") } }
    private fun onRestore(id: WindowId) { instances[id]?.let { it.visibilityChanged(true); report(it, "restored") } }
    fun minimize(id: WindowId) {
        if (!contains(id)) return
        onMinimize(id)
        if (focusedId == id) scene.activate(null)
    }
    fun restore(id: WindowId) {
        if (!contains(id)) return
        onRestore(id); scene.activate(id)
    }
    fun recenter(id: WindowId) { instances[id]?.let { restore(id); it.pause(); it.recenter() } }
    fun close(id: WindowId) {
        if (!contains(id)) return
        val focused = focusedId == id
        onRemoved(id)
        if (focused) scene.activate(null)
    }
    private fun onRemoved(id: WindowId): Boolean {
        if (contact?.id == id) cancelPointer()
        val instance = entries.remove(id) ?: return false
        if (focusedId == id) focusedId = null
        instance.dispose(); report(instance, "closed")
        return true
    }
    fun tick(time: Long) {
        val previous = inputOwnerId
        instances.values.toList().forEach { it.tick(time) }
        if (previous != null && previous != inputOwnerId) instances[previous]?.let { report(it, "input_released") }
    }
    fun beginDrag(value: SpatialDragValue) {
        if (!scene.acceptsInput || scene.modelDragActive || !isFrameGrabInput(value.interactionKind)) return
        val held = contact ?: return
        val instance = instances[held.id]?.takeIf { it.visible && it.isDragTarget(held.entity) } ?: return
        if (!scene.interactions.refresh(ShellInputOwner.MODEL_APPLICATION, held.id, held.pointer)) return
        val root = instance.modelRoot ?: return
        val resume = instance.captured
        scene.activate(instance.instanceId)
        instance.pause()
        scene.memberClick.cancel(ShellInputOwner.MODEL_APPLICATION, held.pointer)
        drag = Drag(instance.instanceId, root, root.components.get<TransformComponent>()!!.position, resume)
        report(instance, "drag_started")
    }
    fun drag(value: SpatialDragValue) {
        val held = drag ?: return
        if (!scene.acceptsInput || instances[held.id]?.visible != true || !held.root.valid) { endDrag(cancelled = true); return }
        val pressed = contact ?: return
        if (!scene.interactions.refresh(ShellInputOwner.MODEL_APPLICATION, held.id, pressed.pointer)) { cancelPointer(); return }
        val content = scene.content ?: return
        val raw = value.dragAmount
        if (!raw.x.isFinite() || !raw.y.isFinite() || !raw.z.isFinite()) return
        // Convert the signed vector through public positions: no guessed pixel-to-meter ratio.
        val origin = content.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, scene.owner)
        val delta = content.convertPosition(Vector3(raw.x, raw.y, raw.z), ViewCoordinateSpace.Local, scene.owner) - origin
        if (!delta.x.isFinite() || !delta.y.isFinite() || !delta.z.isFinite()) { endDrag(cancelled = true); return }
        held.delta += delta
        held.root.components.get<TransformComponent>()!!.position = held.start + held.delta
    }
    fun endDrag(cancelled: Boolean = false) {
        if (drag == null) return
        contact?.let { endPointer(it.pointer, cancelled) }
    }
    fun dispose() {
        cancelPointer()
        val values = instances.values.toList()
        entries.clear(); focusedId = null
        values.forEach { it.dispose() }
    }
    private fun report(instance: WorkspaceModelApplication, action: String) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
            com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
            com.zkwz.spatialstudio.diagnostics.Events.WORKSPACE_PRESENTATION,
            windowId = instance.instanceId.raw, result = action,
            fields = mapOf("kind" to "model_application", "application" to instance.applicationId,
                "contract" to instance.contractVersion.toString()))
    }
}
