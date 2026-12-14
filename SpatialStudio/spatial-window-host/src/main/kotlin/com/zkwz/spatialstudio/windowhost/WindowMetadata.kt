package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A domain declares the meaning and runtime type once; values contain no presentation resources. */
internal data class WindowMetadataKey<T : Any>(val name: String, val valueType: Class<T>) {
    init { require(name.isNotBlank() && !valueType.isPrimitive) }
}

internal sealed interface WindowMetadataMutation {
    val id: WindowId
    val key: WindowMetadataKey<*>
    data class Put<T : Any>(override val id: WindowId, override val key: WindowMetadataKey<T>, val value: T) : WindowMetadataMutation
    data class Remove<T : Any>(override val id: WindowId, override val key: WindowMetadataKey<T>) : WindowMetadataMutation
}

/** Main-thread transaction store. A valid no-op succeeds without changing revision or publishing. */
internal class WindowMetadataStore(private val isLive: (WindowId) -> Boolean) {
    private val registered = mutableMapOf<String, WindowMetadataKey<*>>()
    private val values = mutableMapOf<WindowId, Map<WindowMetadataKey<*>, Any>>()
    private val mutableRevision = MutableStateFlow(0L)
    val revisions: StateFlow<Long> = mutableRevision.asStateFlow()
    val revision: Long get() = mutableRevision.value

    fun <T : Any> register(key: WindowMetadataKey<T>) {
        val previous = registered[key.name]
        require(previous == null || previous.valueType == key.valueType) { "metadata key type conflict: ${key.name}" }
        if (previous == null) registered[key.name] = key
    }

    fun <T : Any> get(id: WindowId, key: WindowMetadataKey<T>): T? {
        require(registered[key.name] == key) { "unregistered metadata key: ${key.name}" }
        return values[id]?.get(key)?.let(key.valueType::cast)
    }

    fun commit(expectedRevision: Long, mutations: List<WindowMetadataMutation>): Boolean {
        if (revision != expectedRevision) return false
        for (mutation in mutations) {
            if (!isLive(mutation.id) || registered[mutation.key.name] != mutation.key) return false
            if (mutation is WindowMetadataMutation.Put<*> && !mutation.key.valueType.isInstance(mutation.value)) return false
        }
        // Copy only touched rows. Sequential mutations to one key resolve before no-op comparison.
        val changed = LinkedHashMap<WindowId, MutableMap<WindowMetadataKey<*>, Any>>()
        for (mutation in mutations) {
            val row = changed.getOrPut(mutation.id) { values[mutation.id]?.toMutableMap() ?: mutableMapOf() }
            when (mutation) {
                is WindowMetadataMutation.Put<*> -> row[mutation.key] = mutation.value
                is WindowMetadataMutation.Remove<*> -> row.remove(mutation.key)
            }
        }
        var dirty = false
        for ((id, row) in changed) {
            if (row == (values[id] ?: emptyMap<WindowMetadataKey<*>, Any>())) continue
            // The row was created/read-copied by this transaction and never escapes, so storing it
            // directly keeps the copy-on-write contract: the next commit copies before mutating.
            if (row.isEmpty()) values.remove(id) else values[id] = row
            dirty = true
        }
        if (dirty) mutableRevision.value = revision + 1
        return true
    }

    /** Only a real business close calls this; Stage retirement and parking retain all rows. */
    fun removeWindow(id: WindowId) {
        if (values.remove(id) != null) mutableRevision.value = revision + 1
    }
}

/** World pose of the Stage owner when a Stage-local pose was captured; scale is the owner's. */
internal data class ShellStageReference(
    val position: com.pico.spatial.core.math.Vector3,
    val rotation: com.pico.spatial.core.math.Quat,
    val scale: Float = 1f,
) {
    companion object { val IDENTITY = ShellStageReference(com.pico.spatial.core.math.Vector3.ZERO, com.pico.spatial.core.math.Quat()) }
}

/**
 * Resource-free free-window presentation. [position]/[rotation] are in the Stage-owner space named
 * by [reference]; resolving against a different Stage composes the saved world pose and the
 * current owner's inverse through [ShellPose], so no stale Stage-local vector is ever used.
 * User minimize/pin intent lives only in [ShellWindowOptions], never here.
 */
internal data class ShellPresentationMemory(
    val position: com.pico.spatial.core.math.Vector3,
    val rotation: com.pico.spatial.core.math.EulerAngles,
    val pixelsPerMeter: Float,
    val reference: ShellStageReference = ShellStageReference.IDENTITY,
    val referenceDistance: Float? = null,
    val visualScale: Float = 1f,
    val distanceScaleBase: Float = 1f,
) {
    /** Saved world pose expressed in [ownerPosition]/[ownerRotation] owner space. */
    fun resolve(ownerPosition: com.pico.spatial.core.math.Vector3,
                ownerRotation: com.pico.spatial.core.math.Quat,
                ownerScale: Float = 1f): ShellPose {
        val owner = ShellPose(ownerPosition, ownerRotation, ownerScale)
        val current = ShellStageReference(ownerPosition, ownerRotation, ownerScale)
        if (current == reference) return ShellPose(position, rotation.toQuat(), visualScale)
        val world = ShellPose(reference.position, reference.rotation, reference.scale)
            .compose(ShellPose(position, rotation.toQuat(), visualScale))
        // The owner's own scale is part of the reference change: returning the saved visualScale
        // would silently change the world size, so keep the complete relative pose.
        return owner.relative(world)
    }
}

internal data class ShellFreeLayoutMemory(val widthPx: Int, val heightPx: Int, val pixelsPerMeter: Float,
    val referenceDistance: Float?, val baseScale: Float)
internal data class ShellTiledLayoutMemory(val workspace: Long, val rowOrder: Int, val column: Long,
    val columnOrder: Int, val widthCells: Int, val heightCells: Int,
    val widthLocked: Boolean = false, val heightLocked: Boolean = false)
internal data class ShellFocusLayoutMemory(val task: Long, val order: Int, val xM: Double, val yM: Double,
    val widthPx: Int, val heightPx: Int)
internal data class ShellWindowOptions(val minimized: Boolean = false, val pinned: Boolean = false)

internal object ShellMetadata {
    val presentation = WindowMetadataKey("shell.presentation", ShellPresentationMemory::class.java)
    val freeLayout = WindowMetadataKey("shell.free-layout", ShellFreeLayoutMemory::class.java)
    val tiledLayout = WindowMetadataKey("shell.tiled-layout", ShellTiledLayoutMemory::class.java)
    val canopyLayout = WindowMetadataKey("shell.canopy-layout", ShellCanopyMember::class.java)
    val focusLayout = WindowMetadataKey("shell.focus-layout", ShellFocusLayoutMemory::class.java)
    val windowOptions = WindowMetadataKey("shell.window-options", ShellWindowOptions::class.java)
    val resizePolicy = WindowMetadataKey("window.resize-policy", WindowResizePolicy::class.java)
    fun register(store: WindowMetadataStore) {
        store.register(presentation); store.register(freeLayout); store.register(tiledLayout)
        store.register(canopyLayout); store.register(focusLayout); store.register(windowOptions); store.register(resizePolicy)
    }
}
