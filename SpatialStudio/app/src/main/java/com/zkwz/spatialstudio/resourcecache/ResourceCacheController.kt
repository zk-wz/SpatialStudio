package com.zkwz.spatialstudio.resourcecache

import android.content.Context
import android.os.Environment
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.*
import com.zkwz.spatialstudio.platform.SharedEnvironmentArtifacts
import com.zkwz.spatialstudio.settings.SettingsRepository
import com.zkwz.spatialstudio.storage.FileAccessController
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

enum class ResourceCategory { ROOTFS, PATCH, SCENE, OTHER }
enum class ResourceReleaseScope { LOCAL, SHARED, ALL }
data class ResourceCacheEntry(val digest: String, val name: String, val category: ResourceCategory,
    val privateBytes: Long, val sharedBytes: Long, val retainedBytes: Long = 0) {
    val releasableBytes get() = privateBytes + sharedBytes
}
data class ResourceRelease(val request: Long, val count: Int, val bytes: Long, val scope: ResourceReleaseScope)
data class ResourceCacheState(val ready: Boolean = false, val working: Boolean = false, val fileAccessGranted: Boolean = false,
    val sharingEnabled: Boolean = true, val sharedAvailable: Boolean = false, val entries: List<ResourceCacheEntry> = emptyList(),
    val confirmation: ResourceRelease? = null, val message: String? = null, val transferred: Long = 0,
    val transferTotal: Long = 0, val folderLabel: String? = null, val preloadAvailable: Boolean = false, val sharing: Boolean = false)

/** Shared public materials use the existing all-files grant. Installed Linux data is never managed here. */
class ResourceCacheController(private val context: Context, private val scope: CoroutineScope) : WritableArtifactCache {
    private val store by lazy {
        @Suppress("DEPRECATION")
        val documents = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).canonicalFile
        val writer = java.security.MessageDigest.getInstance("SHA-256").digest(context.packageName.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)
        SharedArtifactDirectory(File(documents, "SpatialStudio/Resources-v1"), writer, Environment::isExternalStorageManager)
    }
    private val legacy by lazy { LegacyDocumentArtifactCache(context) }
    private var settings: SettingsRepository? = null
    private var fileAccess: FileAccessController? = null
    private val mutable = MutableStateFlow(ResourceCacheState())
    val state = mutable.asStateFlow()
    private val access = ArtifactCacheAccess()
    private val serial = AtomicLong()
    @Volatile private var operation: Job? = null
    @Volatile private var automaticJob: Job? = null
    private val autoRequested = AtomicBoolean()
    private val autoScheduled = AtomicBoolean()
    private val startupCheckRequired = AtomicBoolean(true)
    private val repairRequired = HashSet<String>()
    private val descriptions = LinkedHashMap<String, Description>()
    private data class Description(val artifact: Artifact, val category: ResourceCategory)
    private data class PrivateFile(val file: File, val size: Long, val modified: Long, val digest: String, val bundle: Boolean)
    private data class Observed(val local: List<PrivateFile>, val shared: List<SharedArtifactFile>)
    private var pending: Pair<Long, Observed>? = null
    var installedResourcesBusy: () -> Boolean = { false }
    var retainedSceneDigests: () -> Set<String> = { emptySet() }
    private val roots get() = listOf(File(context.filesDir, "environment-downloads/cache"), File(context.filesDir, "wine-downloads/cache"),
        File(context.filesDir, "spatial-environments"), File(context.filesDir, "resource-cache-transfer"))
    private val privateName = Regex("([a-f0-9]{64})\\.(artifact|bundle|volume|partial|etag|assembling|importing)")

    fun bind(fileAccess: FileAccessController, settings: SettingsRepository) {
        check(this.settings == null)
        this.settings = settings
        this.fileAccess = fileAccess
        scope.launch(Dispatchers.IO) {
            combine(fileAccess.snapshot.map { it.granted }.distinctUntilChanged(),
                settings.snapshot.filter { it.ready }.map { it.values.resourceCacheEnabled }.distinctUntilChanged()) { granted, enabled -> granted to enabled }
                .collect { (granted, enabled) ->
                    startupCheckRequired.set(true)
                    mutable.update { it.copy(fileAccessGranted = granted, sharingEnabled = enabled) }
                    if (!granted || !enabled) {
                        cancelSharing()
                        pending = null
                        mutable.update { it.copy(confirmation = null) }
                    }
                    refresh()
                    requestAutomaticMaintenance()
                }
        }
    }

    private fun enabled(): Boolean = settings?.snapshot?.value?.let { it.ready && it.writable && it.values.resourceCacheEnabled } == true
    private fun sharingAllowed() = enabled() && Environment.isExternalStorageManager()
    private class SharingStopped : IOException("automatic resource sharing stopped")
    private fun sharingActive(active: () -> Unit) {
        active()
        if (!sharingAllowed()) throw SharingStopped()
    }

    override fun beginUse() = access.beginUse(waitForMaintenance = true)
    override fun endUse() { access.endUse(); requestAutomaticMaintenance() }
    fun <T> using(block: () -> T): T { beginUse(); try { return block() } finally { endUse() } }

    override fun open(artifact: Artifact, active: () -> Unit): InputStream? {
        if (!Environment.isExternalStorageManager()) return null
        return try { store.open(artifact, active)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) { report("read_unavailable", failure); null }
    }
    override fun publish(artifact: Artifact, file: File, active: () -> Unit, progress: (TransferProgress) -> Unit) {
        if (!sharingAllowed()) return
        try { store.publish(artifact, file, { sharingActive(active) }) { }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: SharingStopped) { /* Keep the local result when sharing is switched off. */
        } catch (failure: Exception) { report("write_failed", failure); mutable.update { it.copy(message = "write_failed") } }
    }

    fun requestFileAccess() { fileAccess?.requestAccess() }
    fun refresh() = runOperation { refreshNow() }

    private fun start(): Boolean {
        while (true) {
            val old = mutable.value
            if (old.working || old.confirmation != null) return false
            if (mutable.compareAndSet(old, old.copy(working = true, message = null, transferred = 0, transferTotal = 0))) return true
        }
    }
    private fun runOperation(block: suspend () -> Unit) {
        if (!start()) return
        operation = scope.launch(Dispatchers.IO) {
            var cancelled = false
            try { block()
            } catch (failure: CancellationException) { cancelled = true; mutable.update { it.copy(message = "cancelled") }; throw failure
            } catch (failure: Exception) { fail(failure, "operation_failed")
            } finally { mutable.update { it.copy(working = false) }; if (!cancelled) requestAutomaticMaintenance() }
        }
    }
    private fun fail(failure: Exception, message: String) {
        mutable.update { it.copy(message = if (failure is ArtifactCacheBusy) "busy" else message) }
        report(message, failure)
    }
    private fun <T> exclusive(block: () -> T): T = access.maintain(installedResourcesBusy, block)

    private fun loadDescriptions() {
        if (descriptions.isNotEmpty()) return
        val loaded = LinkedHashMap<String, Description>()
        val environment = context.assets.open("environment-patches/downloads.json").bufferedReader().use { JSONObject(it.readText()) }
        fun add(row: JSONObject, category: ResourceCategory) {
            val artifact = Artifact.parse(row)
            loaded[artifact.sha256] = Description(artifact, category)
        }
        add(environment.getJSONObject("rootfs").getJSONObject("artifact"), ResourceCategory.ROOTFS)
        val patches = environment.getJSONArray("patches")
        for (index in 0 until patches.length()) add(patches.getJSONObject(index).getJSONObject("artifact"), ResourceCategory.PATCH)
        val wine = context.assets.open("wine-patches/downloads.json").bufferedReader().use { JSONObject(it.readText()) }.getJSONArray("patches")
        for (index in 0 until wine.length()) add(wine.getJSONObject(index).getJSONObject("artifact"), ResourceCategory.PATCH)
        val scenes = context.assets.open("spatial-environments.json").bufferedReader().use { JSONObject(it.readText()) }.getJSONArray("scenes")
        for (index in 0 until scenes.length()) add(scenes.getJSONObject(index).getJSONObject("artifact"), ResourceCategory.SCENE)
        descriptions.putAll(loaded)
    }
    private fun localFiles(): List<PrivateFile> = roots.flatMap { directory ->
        if (Files.isSymbolicLink(directory.toPath()) || !directory.exists()) return@flatMap emptyList()
        (directory.listFiles() ?: throw IOException("resource cache listing failed")).mapNotNull { file ->
            val match = privateName.matchEntire(file.name) ?: return@mapNotNull null
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile || file.canonicalFile.parentFile != directory.canonicalFile) return@mapNotNull null
            PrivateFile(file, file.length(), file.lastModified(), match.groupValues[1], match.groupValues[2] == "bundle")
        }
    }
    private fun sharedFiles(): List<SharedArtifactFile> = if (!Environment.isExternalStorageManager()) emptyList() else try { store.files()
    } catch (failure: Exception) { report("directory_unavailable", failure); emptyList() }
    private fun observe() = Observed(localFiles(), sharedFiles())

    private fun refreshNow(message: String? = null) {
        loadDescriptions()
        val granted = Environment.isExternalStorageManager()
        var available = false
        val shared = if (granted) try {
            store.directory(create = enabled())
            store.files().also { available = true }
        } catch (failure: Exception) { report("directory_unavailable", failure); emptyList() } else emptyList()
        val local = localFiles()
        val retained = retainedSceneDigests()
        val entries = (local.map { it.digest } + shared.map { it.digest }).distinct().map { digest ->
            val description = descriptions[digest]
            val files = local.filter { it.digest == digest }
            ResourceCacheEntry(digest, description?.artifact?.fileName ?: digest.take(12), description?.category ?: ResourceCategory.OTHER,
                files.filterNot { it.bundle && digest in retained }.sumOf { it.size }, shared.filter { it.digest == digest }.sumOf { it.bytes },
                files.filter { it.bundle && digest in retained }.sumOf { it.size })
        }.sortedWith(compareBy({ it.category.ordinal }, { it.name }))
        mutable.update { it.copy(ready = true, entries = entries, fileAccessGranted = granted, sharingEnabled = enabled(), sharedAvailable = available,
            folderLabel = if (granted) store.root.path else null, preloadAvailable = SharedEnvironmentArtifacts.available(context),
            message = message ?: if (granted && enabled() && !available) "folder_unavailable" else it.message) }
    }

    fun requestRelease(digest: String? = null, releaseScope: ResourceReleaseScope = ResourceReleaseScope.ALL) = runOperation {
        loadDescriptions()
        val observed = observe()
        val retained = retainedSceneDigests()
        val selected = observed.copy(
            local = observed.local.filter { releaseScope != ResourceReleaseScope.SHARED && (digest == null || it.digest == digest) && !(it.bundle && it.digest in retained) },
            shared = observed.shared.filter { releaseScope != ResourceReleaseScope.LOCAL && (digest == null || it.digest == digest) })
        val request = serial.incrementAndGet()
        pending = request to selected
        mutable.update { it.copy(confirmation = ResourceRelease(request, selected.local.size + selected.shared.size,
            selected.local.sumOf { file -> file.size } + selected.shared.sumOf { file -> file.bytes }, releaseScope)) }
    }
    fun cancelRelease(request: Long) {
        val old = mutable.value
        if (old.working || old.confirmation?.request != request) return
        if (mutable.compareAndSet(old, old.copy(confirmation = null))) { pending = null; requestAutomaticMaintenance() }
    }
    fun confirmRelease(request: Long) {
        val old = mutable.value
        if (old.working || old.confirmation?.request != request) return
        val observed = pending?.takeIf { it.first == request }?.second ?: return
        if (!mutable.compareAndSet(old, old.copy(working = true, confirmation = null, message = null))) return
        pending = null
        operation = scope.launch(Dispatchers.IO) {
            try {
                exclusive {
                    val retained = retainedSceneDigests()
                    val current = localFiles().associateBy { it.file }
                    for (file in observed.local) {
                        if (current[file.file] != file || file.bundle && file.digest in retained) continue
                        if (!file.file.delete()) throw IOException("resource cache delete failed")
                    }
                    if (observed.shared.isNotEmpty()) store.delete(observed.shared)
                }
                refreshNow("released")
            } catch (failure: Exception) { runCatching { refreshNow() }; fail(failure, "release_failed")
            } finally { mutable.update { it.copy(working = false) } }
        }
    }

    /** No network. Only a verified shared copy permits removal of an idle private file. */
    private fun migrate(includePreload: Boolean, active: () -> Unit) {
        loadDescriptions()
        if (startupCheckRequired.get()) exclusive {
            sharingActive(active)
            repairRequired += store.recover { sharingActive(active) }
            for (file in localFiles().filter { it.file.extension in setOf("importing", "assembling") }) {
                sharingActive(active)
                if (!file.file.delete()) throw IOException("interrupted resource cache cleanup failed")
            }
            startupCheckRequired.set(false)
        }
        for ((_, description) in descriptions) {
            sharingActive(active)
            exclusive {
                val artifact = description.artifact
                val local = localFiles()
                val candidates = local.filter { it.digest == artifact.sha256 && it.file.extension in setOf("artifact", "bundle") }
                val rebuild = artifact.sha256 in repairRequired
                if (candidates.isEmpty() && !includePreload && !rebuild) return@exclusive
                val existing = candidates.firstOrNull { it.size == artifact.size }?.file
                var imported: File? = null
                try {
                    var shared = store.open(artifact) { sharingActive(active) }?.use { true } == true
                    if (!shared) {
                        val source = existing ?: if (!includePreload && !rebuild) null else try {
                            ArtifactDownloader(roots.last(), allowNetwork = false) {
                                (if (legacy.configured()) runCatching { legacy.open(it, active) }.getOrNull() else null)
                                    ?: SharedEnvironmentArtifacts.open(context, it)
                            }.obtain(artifact, cancelled = { runCatching { active(); true }.getOrDefault(false).not() }).also { imported = it }
                        } catch (_: ArtifactLocalUnavailable) { null }
                        if (source != null) {
                            store.move(artifact, source, { sharingActive(active) },
                                mayRelease = { sharingAllowed() && !installedResourcesBusy() && artifact.sha256 !in retainedSceneDigests() }) { progress ->
                                mutable.update { it.copy(transferred = progress.bytes, transferTotal = progress.total) }
                            }
                            shared = true
                        }
                    }
                    if (shared) {
                        repairRequired.remove(artifact.sha256)
                        sharingActive(active)
                        if (!installedResourcesBusy()) {
                            val current = localFiles().associateBy { it.file }
                            val partHashes = artifact.parts.map { it.sha256 }.toSet() + artifact.sha256
                            for (file in local) {
                                sharingActive(active)
                                val member = file in candidates || file.digest in partHashes && file.file.extension in setOf("volume", "partial", "etag", "assembling", "importing")
                                if (!member || current[file.file] != file || file.bundle && file.digest in retainedSceneDigests() || installedResourcesBusy()) continue
                                if (!file.file.delete()) throw IOException("private resource cache delete failed")
                            }
                        }
                    }
                } finally { imported?.delete() }
            }
        }
    }

    fun shareExisting() = runOperation {
        mutable.update { it.copy(sharing = true) }
        val coroutine = currentCoroutineContext()
        try { migrate(includePreload = true) { coroutine.ensureActive() }; refreshNow("moved")
        } finally { mutable.update { it.copy(sharing = false) } }
    }

    fun requestAutomaticMaintenance() {
        autoRequested.set(true)
        if (!autoScheduled.compareAndSet(false, true)) return
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                while (autoRequested.getAndSet(false)) {
                    if (!sharingAllowed() || installedResourcesBusy() || !start()) break
                    mutable.update { it.copy(sharing = true) }
                    try {
                        val coroutine = currentCoroutineContext()
                        migrate(includePreload = false) { coroutine.ensureActive() }
                        refreshNow()
                    } catch (_: ArtifactCacheBusy) { /* Retry on the owning operation's idle notification. */
                    } catch (_: SharingStopped) { /* Keep all remaining private files. */
                    } catch (cancelled: CancellationException) { throw cancelled
                    } catch (failure: Exception) { fail(failure, "write_failed")
                    } finally { mutable.update { it.copy(working = false, sharing = false) } }
                }
            } finally {
                autoScheduled.set(false)
                if (autoRequested.get()) requestAutomaticMaintenance()
            }
        }
        automaticJob = job
        job.start()
    }
    fun cancelSharing() {
        autoRequested.set(false)
        automaticJob?.cancel()
        if (mutable.value.sharing) operation?.cancel()
    }
    private fun report(result: String, failure: Exception) {
        StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.RESOURCE_CACHE, result = result,
            fields = mapOf("reason" to failure.javaClass.simpleName))
    }
}
