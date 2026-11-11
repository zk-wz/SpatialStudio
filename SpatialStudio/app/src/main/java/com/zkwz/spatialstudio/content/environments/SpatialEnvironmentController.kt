package com.zkwz.spatialstudio.content.environments

import android.content.Context
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.download.ArtifactDownloader
import com.zkwz.spatialstudio.download.ArtifactLocalUnavailable
import com.zkwz.spatialstudio.platform.SharedEnvironmentArtifacts
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentCandidate
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentChoice
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentState
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** App-lifetime scene preparation; a failed replacement never commits a different saved scene. */
class SpatialEnvironmentController(private val context: Context, private val scope: CoroutineScope,
    private val resourceCache: com.zkwz.spatialstudio.resourcecache.ResourceCacheController) : WorkspaceEnvironmentSource {
    private val mutable = MutableStateFlow(WorkspaceEnvironmentState())
    override val state = mutable.asStateFlow()
    private val initialized = CompletableDeferred<Unit>()
    private val artifacts = mutableMapOf<String, Artifact>()
    private val cache = File(context.filesDir, "spatial-environments")
    private val downloader = ArtifactDownloader(cache, allowNetwork = SharedEnvironmentArtifacts.allowNetwork,
        sharedCache = resourceCache, diagnostics = {
            com.zkwz.spatialstudio.platform.logArtifactTransfer(it, Component.APP_SHELL, "spatial_environment") }) {
        SharedEnvironmentArtifacts.open(context, it)
    }
    private val generation = AtomicLong()
    private val latestApplied = AtomicLong()
    private val saveMutex = Mutex()
    private var transfer: Job? = null
    private var stageAttached = false
    private var stageRetentions = 0
    private val preferences by lazy { context.getSharedPreferences("spatial-environments", Context.MODE_PRIVATE) }

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val catalog = context.assets.open("spatial-environments.json").bufferedReader().use { JSONObject(it.readText()) }
                require(catalog.getInt("schemaVersion") == 1)
                val rows = catalog.getJSONArray("scenes")
                val choices = (0 until rows.length()).map { index ->
                    val row = rows.getJSONObject(index)
                    val id = row.getString("id")
                    require(id.matches(Regex("[A-Za-z][A-Za-z0-9-]{0,63}")) && id !in artifacts)
                    val artifact = Artifact.parse(row.getJSONObject("artifact"))
                    require(row.getJSONObject("artifact").getString("format") == "spatial-bundle")
                    artifacts[id] = artifact
                    WorkspaceEnvironmentChoice(id, row.getString("nameZh"), row.getString("nameEn"), artifact.size,
                        row.getString("modelName"), artifact.sha256, row.getInt("modelCount"), row.getInt("environmentLightCount")).also {
                        require(it.modelName.isNotBlank() && it.modelCount > 0 && it.lightCount == 1)
                    }
                }
                val saved = preferences.getString("selected-scene", null)?.takeIf { it in artifacts }
                withContext(Dispatchers.Main.immediate) { mutable.value = WorkspaceEnvironmentState(choices, ready = true, selectedId = saved) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                withContext(Dispatchers.Main.immediate) { mutable.value = mutable.value.copy(ready = true, error = "catalog") }
                report("catalog_failed", reason = failure.javaClass.simpleName)
            } finally { initialized.complete(Unit) }
        }
    }

    override fun activate() { scope.launch(Dispatchers.Main.immediate) {
        stageAttached = true
        initialized.await()
        if (!stageAttached) return@launch
        mutable.value = mutable.value.copy(activeId = null)
        if (transfer?.isActive == true || mutable.value.pendingId != null) return@launch
        val saved = mutable.value.selectedId ?: return@launch
        if (mutable.value.candidate?.choice?.id != saved || mutable.value.error != null) begin(saved)
    } }

    override fun select(id: String) { scope.launch(Dispatchers.Main.immediate) {
        initialized.await()
        if (mutable.value.stage != "Saving" && (id != mutable.value.activeId || mutable.value.error != null)) begin(id)
    } }

    override fun clearSelection() { scope.launch(Dispatchers.Main.immediate) {
        initialized.await()
        if (mutable.value.stage == "Saving") return@launch
        val ticket = generation.incrementAndGet()
        latestApplied.set(ticket)
        transfer?.cancel()
        // Keep the displayed scene until the preference removal really succeeds.
        mutable.value = mutable.value.copy(pendingId = null, candidate = null, stage = "Saving", error = null)
        scope.launch(Dispatchers.IO) { saveMutex.withLock {
            if (latestApplied.get() != ticket) return@withLock
            val saved = preferences.edit().remove("selected-scene").commit()
            withContext(Dispatchers.Main.immediate) {
                val current = mutable.value
                mutable.value = current.copy(selectedId = if (saved) null else current.selectedId,
                    activeId = if (saved && generation.get() == ticket) null else current.activeId,
                    stage = if (generation.get() == ticket) "Idle" else current.stage,
                    error = if (generation.get() == ticket) { if (saved) null else "save" } else current.error)
            }
            report(if (saved) "passthrough_saved" else "selection_save_failed")
            resourceCache.requestAutomaticMaintenance()
        } }
    } }

    override fun retainForStageRecreation(): AutoCloseable {
        stageRetentions++
        var released = false
        return AutoCloseable {
            if (!released) {
                released = true
                stageRetentions--
                if (stageRetentions == 0 && !stageAttached) deactivate()
            }
        }
    }

    override suspend fun prepareStageEntry(): WorkspaceEnvironmentCandidate? = withContext(Dispatchers.Main.immediate) {
        initialized.await()
        val saved = mutable.value.selectedId ?: return@withContext null
        if (mutable.value.candidate?.choice?.id != saved || mutable.value.error != null) begin(saved)
        transfer?.join()
        currentCoroutineContext().ensureActive()
        check(mutable.value.selectedId == saved)
        checkNotNull(mutable.value.candidate?.takeIf { it.choice.id == saved && it.ticket == generation.get() })
    }

    override fun deactivate() { scope.launch(Dispatchers.Main.immediate) {
        stageAttached = false
        if (stageRetentions > 0) {
            mutable.value = mutable.value.copy(activeId = null)
            return@launch
        }
        generation.incrementAndGet()
        transfer?.cancel()
        mutable.value = mutable.value.copy(activeId = null, pendingId = null, candidate = null, stage = "Idle", error = null)
        resourceCache.requestAutomaticMaintenance()
    } }

    private fun begin(id: String) {
        val choice = mutable.value.choices.firstOrNull { it.id == id } ?: return
        val artifact = artifacts.getValue(id)
        transfer?.cancel()
        val ticket = generation.incrementAndGet()
        mutable.value = mutable.value.copy(pendingId = id, candidate = null, stage = "Verifying", bytes = 0, total = artifact.size, error = null)
        transfer = scope.launch(Dispatchers.IO) {
            var acquired = false
            try {
                resourceCache.beginUse()
                acquired = true
                check(!Files.isSymbolicLink(cache.toPath()))
                check(cache.isDirectory || cache.mkdirs())
                val target = File(cache, artifact.sha256 + ".bundle")
                require(!Files.isSymbolicLink(target.toPath()))
                val job = currentCoroutineContext()
                val matches = target.isFile && target.length() == artifact.size && target.inputStream().use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                    digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == artifact.sha256
                }
                if (!matches) {
                    val downloaded = downloader.obtain(artifact, cancelled = { !job.isActive || generation.get() != ticket }) { progress ->
                        mutable.update { previous ->
                            if (generation.get() == ticket && previous.pendingId == id)
                                previous.copy(stage = progress.stage, bytes = progress.bytes, total = progress.total)
                            else previous
                        }
                    }
                    job.ensureActive()
                    check(generation.get() == ticket)
                    Files.move(downloaded.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    resourceCache.publish(artifact, target, { job.ensureActive() }) { progress ->
                        mutable.update { previous -> if (generation.get() == ticket && previous.pendingId == id)
                            previous.copy(stage = progress.stage, bytes = progress.bytes, total = progress.total) else previous }
                    }
                }
                job.ensureActive()
                withContext(Dispatchers.Main.immediate) {
                    if (generation.get() == ticket) mutable.value = mutable.value.copy(
                        stage = "Loading", bytes = artifact.size, candidate = WorkspaceEnvironmentCandidate(ticket, choice, target))
                }
                report("prepared", id)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    if (generation.get() == ticket) mutable.value = mutable.value.copy(pendingId = null, candidate = null,
                        stage = "Idle", error = if (failure is ArtifactLocalUnavailable) "cache" else "prepare")
                }
                report("prepare_failed", id, failure.javaClass.simpleName)
            } finally { if (acquired) resourceCache.endUse() }
        }
    }

    override fun cancel() { scope.launch(Dispatchers.Main.immediate) {
        if (mutable.value.stage == "Saving") return@launch
        generation.incrementAndGet()
        transfer?.cancel()
        mutable.value = mutable.value.copy(pendingId = null, candidate = null, stage = "Idle", error = null)
        resourceCache.requestAutomaticMaintenance()
    } }

    override fun applied(ticket: Long) {
        val candidate = mutable.value.candidate?.takeIf { it.ticket == ticket && generation.get() == ticket } ?: return
        latestApplied.set(ticket)
        mutable.value = mutable.value.copy(activeId = candidate.choice.id, pendingId = null, stage = "Saving", error = null)
        scope.launch(Dispatchers.IO) { saveMutex.withLock {
            if (latestApplied.get() != ticket) return@withLock
            val saved = preferences.edit().putString("selected-scene", candidate.choice.id).commit()
            withContext(Dispatchers.Main.immediate) {
                // This commit is serialized with clearing: publish the actual durable value even
                // when a later request has already started, without overwriting its visual state.
                mutable.value = mutable.value.copy(
                    selectedId = if (saved) candidate.choice.id else mutable.value.selectedId,
                    stage = if (generation.get() == ticket) "Idle" else mutable.value.stage,
                    error = if (generation.get() == ticket) { if (saved) null else "save" } else mutable.value.error)
            }
            report(if (saved) "selection_saved" else "selection_save_failed", candidate.choice.id)
        } }
    }

    override fun failed(ticket: Long) {
        if (generation.get() == ticket) mutable.value = mutable.value.copy(pendingId = null, candidate = null, stage = "Idle", error = "load")
        resourceCache.requestAutomaticMaintenance()
    }

    override fun stageChangeFailed(ticket: Long?) {
        val current = mutable.value
        if (current.candidate?.ticket == ticket && current.pendingId == null && current.stage == "Idle" &&
            current.error == null && (ticket != null || current.selectedId == null)) {
            mutable.value = current.copy(error = "stage")
            report("stage_change_failed", current.selectedId.orEmpty())
        }
    }

    private fun report(result: String, id: String = "", reason: String = "") {
        StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, Events.SPATIAL_ENVIRONMENT, result = result,
            fields = mapOf("scene_id" to id, "reason" to reason))
    }
}
