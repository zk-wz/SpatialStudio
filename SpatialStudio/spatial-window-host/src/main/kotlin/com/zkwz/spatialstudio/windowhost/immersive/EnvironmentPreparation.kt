package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import java.util.ArrayDeque
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Owns the scene instance; generated photo resources have a separate release callback. */
internal class PreparedEnvironment(val candidate: WorkspaceEnvironmentCandidate,
    val root: Entity, val initiallyEnabled: Boolean, val renderables: List<Entity>, val models: Int, val lights: Int,
    val photoSurface: Entity? = null, sceneryParts: List<SceneryMeshPart> = emptyList(),
    private val release: (() -> Unit)? = null) : AutoCloseable {
    private var parts = sceneryParts
    fun takeSceneryParts() = parts.also { parts = emptyList() }
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        try { if (root.valid) root.destroy() }
        finally { release?.invoke() }
    }
}

/** Preloading is resource work; entity creation and inspection remain on the SDK's Main dispatcher. */
internal suspend fun prepareEnvironment(candidate: WorkspaceEnvironmentCandidate): PreparedEnvironment {
    if (candidate.choice.photoDirectory != null) return preparePhotoEnvironment(candidate)
    var bundle: AssetBundle? = null
    var root: Entity? = null
    try {
        withContext(Dispatchers.IO) {
            val loaded = AssetBundle.load(candidate.file.absolutePath, LoadType.FROM_STORAGE)
            bundle = loaded
            check(loaded.valid)
            loaded.preloadModel(candidate.choice.modelName)
        }
        val loadedBundle = checkNotNull(bundle)
        val loaded = Entity.loadSuspend(modelName = candidate.choice.modelName, bundle = loadedBundle)
        root = loaded
        // The instance owns its live resources. This bundle will never instantiate a second
        // model; close the archive and its preload cache instead of pinning them until exit.
        loadedBundle.close()
        bundle = null
        val initiallyEnabled = loaded.selfEnabled
        val pending = ArrayDeque<Entity>().apply { add(loaded) }
        val renderables = mutableListOf<Entity>()
        var models = 0
        var lights = 0
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val entity = pending.removeFirst()
            check(entity.valid)
            val model = entity.components[ModelComponent::class.java] != null
            if (model) models++
            if (model || entity.components[ParticleComponent::class.java] != null) renderables += entity
            if (entity.components[StageEnvironmentLightingComponent::class.java] != null) lights++
            entity.components.remove(CollisionComponent::class.java)
            entity.components.remove(InteractableComponent::class.java)
            entity.getChildren().forEach(pending::addLast)
        }
        check(models == candidate.choice.modelCount && lights == candidate.choice.lightCount)
        currentCoroutineContext().ensureActive()
        val parts = readSceneryParts(candidate.choice.id, renderables)
        loaded.enabled = false
        return PreparedEnvironment(candidate, loaded, initiallyEnabled, renderables, models, lights, sceneryParts = parts).also { root = null }
    } finally {
        try { root?.takeIf { it.valid }?.destroy() }
        finally { bundle?.close() }
    }
}

/** One entry-only backdrop reservation. It is consumed by the Stage, never by a scene selection. */
internal class EnvironmentPreparation {
    private var pending: Reservation? = null
    private inner class Reservation(var backdrop: PassthroughBackdrop?) : AutoCloseable {
        override fun close() {
            if (pending === this) pending = null
            val previous = backdrop
            backdrop = null
            previous?.close()
        }
    }

    suspend fun reserve(): AutoCloseable = withContext(Dispatchers.Main.immediate) {
        val created = PassthroughBackdrop.create()
        try {
            pending?.close()
            Reservation(created).also { pending = it }
        } catch (failure: Exception) { created.close(); throw failure }
    }

    fun takeBackdrop(): PassthroughBackdrop? {
        val reservation = pending ?: return null
        pending = null
        return reservation.backdrop.also { reservation.backdrop = null }
    }
}
