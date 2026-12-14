package com.zkwz.spatialstudio.content.environments

import android.content.Context
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.download.ArtifactDownloader
import com.zkwz.spatialstudio.download.ArtifactLocalUnavailable
import com.zkwz.spatialstudio.download.ArtifactUnavailable
import com.zkwz.spatialstudio.download.ArtifactTransferFailure
import com.zkwz.spatialstudio.platform.SharedEnvironmentArtifacts
import com.zkwz.spatialstudio.windowhost.PhotoPanorama
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentCandidate
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentChoice
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentState
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoCapabilityStage
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoImage
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoKind
import com.zkwz.spatialstudio.windowhost.WorkspacePendingPhoto
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
import kotlinx.coroutines.flow.first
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
    private val photoRoot = File(context.filesDir, "photo-environments")
    private val photos = mutableMapOf<String, WorkspaceEnvironmentChoice>()
    private val photoModel = PhotoDepthModel(context, scope) { report("photo_model_failed", reason = it.javaClass.simpleName) }
    override val photoCapability = photoModel.state
    private val photoGenerator = PhotoEnvironmentGenerator()
    private val photoLibraries = WorkspacePhotoKind.entries.associateWith { PhotoImageLibrary(context, it) }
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
    private var selectionSave: Job? = null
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
                val local = photoRoot.listFiles().orEmpty().mapNotNull { directory ->
                    readPhotoChoice(directory)
                }
                val saved = preferences.getString("selected-scene", null)?.takeIf { id -> id in artifacts || local.any { it.id == id } }
                withContext(Dispatchers.Main.immediate) {
                    local.forEach { photos[it.id] = it }
                    mutable.update { it.copy(choices = choices + local.filter { !File(it.photoDirectory, "deleted").exists() }, ready = true, selectedId = saved, photoDirectories = local.associate { choice -> choice.id to checkNotNull(choice.photoDirectory) }) }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                withContext(Dispatchers.Main.immediate) { mutable.value = mutable.value.copy(ready = true, error = "catalog") }
                report("catalog_failed", reason = failure.javaClass.simpleName)
            } finally { initialized.complete(Unit) }
        }
        // Library extraction is independent of Stage entry and the built-in environment catalog.
        scope.launch(Dispatchers.IO) {
            for (library in photoLibraries.values) {
                try {
                    val images = library.read()
                    withContext(Dispatchers.Main.immediate) { mutable.update { it.copy(photoImages = it.photoImages + images) } }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    withContext(Dispatchers.Main.immediate) { mutable.update { it.copy(error = "prepare") } }
                    report("photo_library_failed", reason = failure.javaClass.simpleName)
                }
            }
            withContext(Dispatchers.Main.immediate) { mutable.update { it.copy(photoLibraryReady = true) } }
        }
    }

    override suspend fun activate(restoreSaved: Boolean) = withContext(Dispatchers.Main.immediate) {
        stageAttached = true
        if (!restoreSaved) {
            // Clear the prior Stage's transient selection immediately, before catalog readiness.
            // A later catalog initialization must never cancel the guide's first selection.
            generation.incrementAndGet()
            transfer?.cancel()
            mutable.value = mutable.value.copy(activeId = null, pendingId = null, pendingPhoto = null, candidate = null, stage = "Idle", error = null)
            return@withContext
        }
        initialized.await()
        // Re-entering immediately after a scene selection must wait for its already-started
        // durable commit, rather than treating the previous selectedId as the new entry target.
        selectionSave?.join()
        if (!stageAttached) return@withContext
        mutable.value = mutable.value.copy(activeId = null)
        if (mutable.value.pendingId != null) return@withContext
        val saved = mutable.value.selectedId ?: return@withContext
        if (mutable.value.candidate?.choice?.id != saved || mutable.value.error != null) begin(saved)
    }

    override fun select(id: String) { scope.launch(Dispatchers.Main.immediate) {
        initialized.await()
        if (mutable.value.stage != "Saving" && (id != mutable.value.activeId || mutable.value.error != null)) begin(id)
    } }

    override suspend fun restoreSelection(id: String?): Boolean = withContext(Dispatchers.Main.immediate) {
        initialized.await()
        state.first { it.stage != "Saving" }
        val current = mutable.value
        if (current.selectionCommitted(id)) return@withContext true
        val previous = generation.get()
        if (id == null) clearSelection() else begin(id)
        val ticket = generation.get()
        if (ticket == previous) return@withContext false
        val result = state.first { generation.get() != ticket || it.stage == "Idle" && it.pendingId == null }
        generation.get() == ticket && result.selectionCommitted(id)
    }

    override fun clearSelection() { scope.launch(Dispatchers.Main.immediate) {
        initialized.await()
        if (mutable.value.stage == "Saving") return@launch
        val ticket = generation.incrementAndGet()
        latestApplied.set(ticket)
        transfer?.cancel()
        // Keep the displayed scene until the preference removal really succeeds.
        mutable.value = mutable.value.copy(pendingId = null, pendingPhoto = null, candidate = null, stage = "Saving", error = null)
        selectionSave = scope.launch(Dispatchers.IO) { saveMutex.withLock {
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
        mutable.value = mutable.value.copy(activeId = null, pendingId = null, pendingPhoto = null, candidate = null, stage = "Idle", error = null)
        resourceCache.requestAutomaticMaintenance()
    } }

    private fun readPhotoChoice(directory: File): WorkspaceEnvironmentChoice? {
        val manifest = File(directory, "scene.json")
        if (!manifest.isFile) return null
        if (!File(directory, PhotoPanorama.FILE_NAME).isFile && !File(directory, PhotoPanorama.IMPORTED_FILE_NAME).isFile) return null
        val name = JSONObject(manifest.readText()).getString("name")
        return WorkspaceEnvironmentChoice(directory.name, name, name, 0L, "photo", "", 1, 0, directory)
    }

    override fun importPhotoImage(input: File, kind: WorkspacePhotoKind) { scope.launch(Dispatchers.Main.immediate) {
        try {
            val image = withContext(Dispatchers.IO) { photoLibraries.getValue(kind).import(input) }
            mutable.update { it.copy(photoImages = it.photoImages + image) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            mutable.update { it.copy(error = "prepare") }
            report("photo_import_failed", reason = failure.javaClass.simpleName)
        }
    } }

    override fun deletePhotoImage(id: String) { scope.launch(Dispatchers.Main.immediate) {
        val image = mutable.value.photoImages.firstOrNull { it.id == id } ?: return@launch
        try {
            withContext(Dispatchers.IO) { photoLibraries.getValue(image.kind).delete(image) }
            mutable.update { state ->
                state.copy(photoImages = state.photoImages.mapNotNull { row ->
                    when {
                        row.id != id -> row
                        row.builtInIndex != null -> row.copy(originalAvailable = false)
                        else -> null
                    }
                })
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            mutable.update { it.copy(error = "save") }
            report("photo_library_delete_failed", reason = failure.javaClass.simpleName)
        }
    } }

    override fun acquirePhotoCapability() = photoModel.acquire()

    override fun generatePhoto(image: WorkspacePhotoImage, longEdge: Int) { scope.launch(Dispatchers.Main.immediate) {
        initialized.await()
        state.first { it.stage != "Saving" }
        val isPanorama = image.kind == WorkspacePhotoKind.PANORAMA
        if (!isPanorama && photoCapability.value.stage != WorkspacePhotoCapabilityStage.READY) return@launch
        val id = (if (isPanorama) "Panorama-" else "Photo-") + java.util.UUID.randomUUID().toString()
        val ticket = generation.incrementAndGet()
        val existing = mutable.value.choices.mapNotNull { it.photoDirectory }
        transfer?.cancel()
        val conversionStage = if (isPanorama) "Loading" else "Generating"
        mutable.value = mutable.value.copy(pendingId = id, pendingPhoto = WorkspacePendingPhoto(id, image.name, image.preview, image.kind),
            candidate = null, stage = if (image.originalAvailable) conversionStage else "Downloading", bytes = 0, total = 0, error = null)
        transfer = scope.launch(Dispatchers.IO) {
            val directory = File(photoRoot, id)
            var published = false
            try {
                if (image.builtInIndex != null) {
                    val job = currentCoroutineContext()
                    photoLibraries.getValue(image.kind).obtain(image, cancelled = { !job.isActive || generation.get() != ticket }) { progress ->
                        if (progress.stage == "Downloading") mutable.update { state ->
                            if (state.pendingId == id) state.copy(stage = progress.stage, bytes = progress.bytes, total = progress.total)
                            else state
                        }
                    }
                    mutable.update { state ->
                        val images = state.photoImages.map { if (it.id == image.id) it.copy(originalAvailable = true) else it }
                        if (state.pendingId == id) state.copy(photoImages = images, stage = conversionStage, bytes = 0, total = 0)
                        else state.copy(photoImages = images)
                    }
                    job.ensureActive()
                }
                val sha = photoSourceSha256(image.file)
                val key = PhotoConversionKey(sha, longEdge)
                val reused = if (isPanorama) photoGenerator.findImportedPanorama(sha, existing)
                    else photoGenerator.findCached(key, existing)
                if (reused != null) {
                    currentCoroutineContext().ensureActive()
                    val choice = checkNotNull(readPhotoChoice(reused))
                    withContext(Dispatchers.Main.immediate) {
                        if (generation.get() == ticket) {
                            photos[choice.id] = choice
                            mutable.update { current -> current.copy(choices = if (current.choices.any { it.id == choice.id }) current.choices else current.choices + choice,
                                pendingPhoto = null) }
                            transfer = null
                            begin(choice.id)
                        }
                    }
                    report("photo_reused", choice.id)
                    return@launch
                }
                if (isPanorama) photoGenerator.importPanorama(image.file, directory, image.name, sha)
                else photoGenerator.generate(image.file, directory, image.name, key, photoModel.modelFile())
                currentCoroutineContext().ensureActive()
                val choice = checkNotNull(readPhotoChoice(directory))
                withContext(Dispatchers.Main.immediate) {
                    if (generation.get() == ticket) {
                        photos[id] = choice
                        mutable.value = mutable.value.copy(choices = mutable.value.choices + choice, photoDirectories = mutable.value.photoDirectories + (id to directory), stage = "Loading",
                            pendingPhoto = null, candidate = WorkspaceEnvironmentCandidate(ticket, choice, directory))
                        published = true
                    }
                }
                report("photo_generated", id)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    if (generation.get() == ticket) mutable.value = mutable.value.copy(pendingId = null, pendingPhoto = null, candidate = null,
                        stage = "Idle", error = if (failure is ArtifactUnavailable) "network" else "prepare")
                }
                report("photo_generation_failed", id, failure.javaClass.simpleName)
            } finally { if (!published) directory.deleteRecursively() }
        }
    } }

    override fun deletePhoto(id: String) { scope.launch(Dispatchers.Main.immediate) {
        val choice = photos[id] ?: return@launch
        state.first { it.stage != "Saving" }
        // Archive identities remain restorable after a catalog item is removed.
        try {
            withContext(Dispatchers.IO) { File(choice.photoDirectory, "deleted").writeText("") }
            mutable.value = mutable.value.copy(choices = mutable.value.choices.filterNot { it.id == id })
            if (mutable.value.activeId == id || mutable.value.pendingId == id) clearSelection()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            mutable.value = mutable.value.copy(error = "save")
            report("photo_delete_failed", id, failure.javaClass.simpleName)
        }
    } }

    private fun begin(id: String) {
        val choice = mutable.value.choices.firstOrNull { it.id == id } ?: photos[id] ?: return
        val local = choice.photoDirectory
        if (local != null) {
            transfer?.cancel()
            val ticket = generation.incrementAndGet()
            transfer = null
            mutable.value = mutable.value.copy(pendingId = id, pendingPhoto = null,
                candidate = WorkspaceEnvironmentCandidate(ticket, choice, local),
                stage = "Loading", bytes = 0, total = 0, error = null)
            return
        }
        val artifact = artifacts.getValue(id)
        transfer?.cancel()
        val ticket = generation.incrementAndGet()
        mutable.value = mutable.value.copy(pendingId = id, pendingPhoto = null, candidate = null, stage = "Verifying", bytes = 0, total = artifact.size, error = null)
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
                val matches = target.isFile && target.length() == artifact.size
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
                    if (generation.get() == ticket) mutable.value = mutable.value.copy(pendingId = null, pendingPhoto = null, candidate = null,
                        stage = "Idle", error = when {
                            failure is ArtifactLocalUnavailable -> "cache"
                            failure is ArtifactUnavailable && (failure.cause as? ArtifactTransferFailure)?.diagnostic?.phase in
                                setOf("connect","headers","redirect","response_validation","read") -> "network"
                            else -> "prepare"
                        })
                }
                report("prepare_failed", id, failure.javaClass.simpleName)
            } finally { if (acquired) resourceCache.endUse() }
        }
    }

    override fun cancel() { scope.launch(Dispatchers.Main.immediate) {
        if (mutable.value.stage == "Saving") return@launch
        generation.incrementAndGet()
        transfer?.cancel()
        mutable.value = mutable.value.copy(pendingId = null, pendingPhoto = null, candidate = null, stage = "Idle", error = null)
        resourceCache.requestAutomaticMaintenance()
    } }

    override fun applied(ticket: Long) {
        val candidate = mutable.value.candidate?.takeIf { it.ticket == ticket && generation.get() == ticket } ?: return
        latestApplied.set(ticket)
        mutable.value = mutable.value.copy(activeId = candidate.choice.id, pendingId = null, pendingPhoto = null, stage = "Saving", error = null)
        selectionSave = scope.launch(Dispatchers.IO) { saveMutex.withLock {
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
        if (generation.get() == ticket) mutable.value = mutable.value.copy(pendingId = null, pendingPhoto = null, candidate = null, stage = "Idle", error = "load")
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
