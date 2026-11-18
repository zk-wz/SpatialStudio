package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val ENVIRONMENT_FADE_DURATION_MS = 650L

private class EnvironmentInstance(val root: Entity, val drawOrder: EnvironmentDrawOrder,
    val model: PreparedEnvironment, val opacity: OpacityControllerComponent) : AutoCloseable {
    var alpha = 0f; private set
    fun show(value: Float) {
        if (!root.valid) return
        alpha = value.coerceIn(0f, 1f)
        root.enabled = true
        opacity.opacity = alpha
    }
    fun hide() { if (root.valid) root.enabled = false }
    override fun close() {
        try { drawOrder.close(); if (root.valid) root.destroy() }
        finally { model.close() }
    }
}

private class EnvironmentLifetime {
    val preparation = Mutex()
    var current: EnvironmentInstance? = null
    var incoming: EnvironmentInstance? = null
    var closed = false
    fun discardIncoming() { val previous = incoming; incoming = null; previous?.close() }
    fun clear() {
        try { discardIncoming() }
        finally { val previous = current; current = null; previous?.close() }
    }
    fun close() { closed = true; clear() }
}

/** Drive only scenery opacity on the existing Compose frame clock, never the workspace root. */
private suspend fun fadeEnvironment(instances: List<EnvironmentInstance>, target: Float) {
    val changes = instances.map { it to it.alpha }.filter { (_, alpha) -> alpha != target }
    if (changes.isEmpty()) return
    val duration = ENVIRONMENT_FADE_DURATION_MS * 1_000_000L
    var elapsed = 0L
    var previous = withFrameNanos { it }
    while (elapsed < duration) {
        val frame = withFrameNanos { it }
        // A suspended/headset-sleep interval is not an animation frame to skip over.
        elapsed += (frame - previous).coerceIn(0L, 50_000_000L)
        previous = frame
        val t = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        changes.forEach { (instance, start) -> instance.show(start + (target - start) * smooth) }
    }
    changes.forEach { (instance, _) -> if (target == 0f) instance.hide() }
    // Yield the final alpha update to a display frame before retiring the hidden hierarchy.
    withFrameNanos { }
}

private fun reportEnvironmentTransition(phase: String, candidate: WorkspaceEnvironmentCandidate? = null) {
    StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT,
        result = "scene_transition", fields = mapOf("phase" to phase,
            "scene_id" to candidate?.choice?.id.orEmpty(), "policy" to "persistent-stage-passthrough-fade-v1",
            "fade_duration_ms" to ENVIRONMENT_FADE_DURATION_MS.toString()))
}

internal suspend fun awaitEntryBackdropFrame(scene: ImmersiveScene) {
    if (scene.entryEnvironmentPresented) return
    snapshotFlow { scene.entryBackdropAttached }.first { it }
    withFrameNanos { }
    scene.markEntryEnvironmentPresented()
}

/** One persistent Progressive Stage: old scenery → real passthrough → fully loaded new scenery. */
@Composable
internal fun ImmersiveEnvironment(scene: ImmersiveScene, source: WorkspaceEnvironmentSource) {
    val state by source.state.collectAsState()
    val lifetime = remember(scene) { EnvironmentLifetime() }
    DisposableEffect(lifetime, source) { onDispose { source.deactivate(); lifetime.close() } }
    LaunchedEffect(scene, source) { source.activate() }
    val candidate = state.candidate
    val clearing = state.stage == "Saving" && candidate == null
    val passthrough = state.ready && state.stage == "Idle" && state.selectedId == null &&
        state.activeId == null && state.pendingId == null && candidate == null
    val fallback = state.ready && state.stage == "Idle" && state.pendingId == null && candidate == null && state.error != null
    LaunchedEffect(scene, state.ready, state.pendingId, candidate?.ticket, clearing, passthrough, fallback) {
        if (!state.ready || lifetime.closed) return@LaunchedEffect
        var root: Entity? = null
        var drawOrder: EnvironmentDrawOrder? = null
        var prepared: PreparedEnvironment? = null
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            if (clearing || passthrough || state.pendingId != null ||
                candidate != null && lifetime.current?.model?.candidate?.ticket != candidate.ticket) {
                reportEnvironmentTransition("fade_out", candidate)
                fadeEnvironment(listOfNotNull(lifetime.current, lifetime.incoming), 0f)
                lifetime.discardIncoming()
                reportEnvironmentTransition("passthrough", candidate)
                if (passthrough) {
                    lifetime.clear()
                    awaitEntryBackdropFrame(scene)
                    return@LaunchedEffect
                }
                if (clearing || candidate == null) return@LaunchedEffect
            }
            if (candidate == null) {
                // Cancel/save/load failures restore the retained old scene rather than leaving it hidden.
                fadeEnvironment(listOfNotNull(lifetime.incoming), 0f)
                lifetime.discardIncoming()
                fadeEnvironment(listOfNotNull(lifetime.current), 1f)
                if (fallback) awaitEntryBackdropFrame(scene)
                return@LaunchedEffect
            }
            lifetime.current?.takeIf { it.model.candidate.ticket == candidate.ticket }?.let {
                fadeEnvironment(listOf(it), 1f)
                return@LaunchedEffect
            }
            reportEnvironmentTransition("loading", candidate)
            val model = lifetime.preparation.withLock { prepareEnvironment(candidate) }
            prepared = model
            val entryEyeHeight = checkNotNull(snapshotFlow { scene.environmentEyeHeight }.first { it != null })
            ensureActive()
            if (lifetime.closed || scene.content == null || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val placed = Entity().also { root = it }
            placed.addChild(model.root)
            checkNotNull(placed.components[TransformComponent::class.java]).position = Vector3(0f, entryEyeHeight, 0f)
            placed.components.set(OpacityControllerComponent(0f))
            scene.environmentOwner.addChild(placed)
            val order = EnvironmentDrawOrder(scene, placed, model.renderables).also { drawOrder = it }
            val incoming = EnvironmentInstance(placed, order, model,
                checkNotNull(placed.components[OpacityControllerComponent::class.java]))
            model.root.enabled = model.initiallyEnabled
            // Lifetime owns partially faded candidates too. Cancellation fades them out in the next
            // request instead of abruptly destroying visible pixels in this coroutine's finally.
            lifetime.incoming = incoming
            root = null; drawOrder = null; prepared = null
            withFrameNanos { }
            withFrameNanos { }
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            reportEnvironmentTransition("fade_in", candidate)
            fadeEnvironment(listOf(incoming), 1f)
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val previous = lifetime.current
            lifetime.current = incoming
            lifetime.incoming = null
            previous?.close()
            scene.markEntryEnvironmentPresented()
            source.applied(candidate.ticket)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "attached",
                fields = mapOf("scene_id" to candidate.choice.id, "models" to model.models.toString(), "lights" to model.lights.toString(),
                    "origin_alignment" to "stage-entry-eye-height", "layer_policy" to "background-draw-order-anchor-v2",
                    "load_policy" to "persistent-stage-passthrough-fade-v1",
                    "attach_elapsed_ms" to (android.os.SystemClock.elapsedRealtime() - startedAt).toString(),
                    "home_frame_ready" to scene.presentationReady.toString()))
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            candidate?.let { source.failed(it.ticket) }
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "load_failed",
                fields = mapOf("scene_id" to candidate?.choice?.id.orEmpty(), "reason" to failure.javaClass.simpleName))
        } finally {
            try { drawOrder?.close(); root?.takeIf { it.valid }?.destroy() }
            finally { prepared?.close() }
        }
    }
}
