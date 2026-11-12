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
import com.zkwz.spatialstudio.runtime.api.WindowId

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

    fun ownsEntity(entity: Entity) = instances.values.any { it.visible && it.ownsEntity(entity) }
    fun isDragTarget(entity: Entity) = instances.values.any { it.visible && it.isDragTarget(entity) }
    fun captureHit(entity: Entity?) {
        if (entity == null || !scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured || scene.uiInput.hasCapture) return
        val target = instances.values.firstOrNull { it.visible && it.ownsEntity(entity) } ?: return
        scene.activate(target.instanceId)
        if (!target.handleTap(entity)) capture(target.instanceId)
    }
    fun capture(id: WindowId) {
        if (!scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured || scene.uiInput.hasCapture) return
        val target = instances[id]?.takeIf {it.visible} ?: return
        if (target.captured) return
        instances.values.forEach { it.pause() }
        scene.activate(target.instanceId)
        target.captureInput()
        report(target, if (target.captured) "input_acquired" else "input_rejected")
    }
    fun onFocus(id: WindowId?) {
        if (drag?.id?.let {it != id} == true) endDrag(cancelled = true)
        val previous = inputOwnerId
        focusedId = id?.takeIf(::contains)
        instances.values.filter { it.instanceId != id }.forEach { it.pause() }
        if (previous != null && previous != inputOwnerId) instances[previous]?.let { report(it, "input_released") }
    }
    fun pauseInput(): Boolean {
        val target = instances[inputOwnerId] ?: return false
        target.pause(); report(target, "input_released"); return true
    }
    fun pauseAll() { endDrag(cancelled = true); instances.values.forEach { it.pause() } }
    fun pause(id: WindowId) { instances[id]?.let { it.pause(); report(it, "paused") } }
    fun onMinimize(id: WindowId) { if(drag?.id==id)endDrag(cancelled=true); instances[id]?.let { it.pause(); it.visibilityChanged(false); report(it, "minimized") } }
    fun onRestore(id: WindowId) { instances[id]?.let { it.visibilityChanged(true); report(it, "restored") } }
    fun minimize(id: WindowId) {
        if (!contains(id)) return
        if (scene.windows.containsKey(id)) scene.minimize(id)
        else { onMinimize(id); if (focusedId == id) scene.activate(null) }
    }
    fun restore(id: WindowId) {
        if (!contains(id)) return
        if (scene.windows.containsKey(id)) scene.restore(id)
        else { onRestore(id); scene.activate(id) }
    }
    fun recenter(id: WindowId) { instances[id]?.let { restore(id); it.pause(); it.recenter() } }
    fun close(id: WindowId) {
        if (!contains(id)) return
        if (scene.windows.containsKey(id)) scene.remove(id)
        else { val focused = focusedId == id; onRemoved(id); if (focused) scene.activate(null) }
    }
    fun onRemoved(id: WindowId): Boolean {
        if (drag?.id == id) endDrag(cancelled = true)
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
        if (!scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured || scene.uiInput.hasCapture) return
        val entity = value.targetEntity ?: return
        val instance = instances.values.firstOrNull { it.visible && it.isDragTarget(entity) } ?: return
        val root = instance.modelRoot ?: return
        val resume = instance.captured
        scene.activate(instance.instanceId)
        instance.pause()
        drag = Drag(instance.instanceId, root, root.components.get<TransformComponent>()!!.position, resume)
        report(instance, "drag_started")
    }
    fun drag(value: SpatialDragValue) {
        val held = drag ?: return
        if (!scene.acceptsInput || instances[held.id]?.visible != true || !held.root.valid) { endDrag(cancelled = true); return }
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
        val held = drag ?: return
        drag = null
        val instance = instances[held.id] ?: return
        report(instance, if(cancelled) "drag_cancelled" else "drag_ended")
        if (!cancelled && held.resumeInput && scene.acceptsInput && instance.visible && focusedId == held.id) capture(held.id)
    }
    fun dispose() {
        endDrag(cancelled = true)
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
