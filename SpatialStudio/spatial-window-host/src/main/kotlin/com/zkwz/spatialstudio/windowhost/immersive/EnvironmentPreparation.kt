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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Owns the disabled instance and its bundle cache until attached, retired, or cancelled. */
internal class PreparedEnvironment(val candidate: WorkspaceEnvironmentCandidate, val bundle: AssetBundle,
    val root: Entity, val initiallyEnabled: Boolean, val renderables: List<Entity>, val models: Int, val lights: Int) : AutoCloseable {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        try { if (root.valid) root.destroy() }
        finally { try { bundle.releaseModel(candidate.choice.modelName) } finally { bundle.close() } }
    }
}

/** Preloading is resource work; entity creation and inspection remain on the SDK's Main dispatcher. */
internal suspend fun prepareEnvironment(candidate: WorkspaceEnvironmentCandidate): PreparedEnvironment {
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
        val initiallyEnabled = loaded.enabled
        loaded.enabled = false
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
        return PreparedEnvironment(candidate, loadedBundle, loaded, initiallyEnabled, renderables, models, lights).also {
            root = null; bundle = null
        }
    } finally {
        try { root?.takeIf { it.valid }?.destroy() }
        finally { bundle?.let { try { it.releaseModel(candidate.choice.modelName) } finally { it.close() } } }
    }
}

/** One short-lived entry reservation. The caller closes it after the Stage's ready acknowledgement. */
internal class EnvironmentPreparation {
    private val mutex = Mutex()
    private var pending: Reservation? = null
    private inner class Reservation(var model: PreparedEnvironment?, private var sourceLease: AutoCloseable?) : AutoCloseable {
        fun take(): PreparedEnvironment? {
            val result = model
            model = null
            if (pending === this) pending = null
            sourceLease?.close(); sourceLease = null
            return result
        }
        override fun close() {
            if (pending === this) pending = null
            try { model?.close(); model = null }
            finally { sourceLease?.close(); sourceLease = null }
        }
    }

    suspend fun reserve(source: WorkspaceEnvironmentSource): AutoCloseable = withContext(Dispatchers.Main.immediate) {
        mutex.withLock {
            var pin: AutoCloseable? = source.retainForStageRecreation()
            var prepared: PreparedEnvironment? = null
            var candidate: WorkspaceEnvironmentCandidate? = null
            try {
                candidate = checkNotNull(source.prepareStageEntry())
                prepared = prepareEnvironment(candidate)
                currentCoroutineContext().ensureActive()
                check(source.state.value.candidate?.ticket == candidate.ticket)
                pending?.close()
                com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                    com.zkwz.spatialstudio.diagnostics.LogLevel.INFO, com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                    com.zkwz.spatialstudio.diagnostics.Events.SPATIAL_ENVIRONMENT, result = "entry_prepared",
                    fields = mapOf("scene_id" to candidate.choice.id, "models" to prepared.models.toString(),
                        "lights" to prepared.lights.toString(), "load_policy" to "prepared-before-stage-entry"))
                Reservation(prepared, pin).also { pending = it; prepared = null; pin = null }
            } catch (failure: Exception) {
                if (failure !is kotlinx.coroutines.CancellationException) candidate?.let { source.failed(it.ticket) }
                throw failure
            } finally {
                try { prepared?.close() } finally { pin?.close() }
            }
        }
    }

    fun take(candidate: WorkspaceEnvironmentCandidate): PreparedEnvironment? {
        val current = pending ?: return null
        val expected = current.model?.candidate ?: return null
        return if (expected.ticket == candidate.ticket && expected.choice.sha256 == candidate.choice.sha256) current.take() else null
    }
}
