package com.zkwz.spatialstudio.resourcecache

import android.content.Context
import android.os.Environment
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.ArtifactCacheAccess
import com.zkwz.spatialstudio.download.ArtifactCacheBusy
import com.zkwz.spatialstudio.download.SharedArtifactDirectory
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class CachedFile(val file: File, val size: Long, val modified: Long, val key: Any?)
class ResourceRelease internal constructor(internal val files: Set<CachedFile>) {
    val bytes = files.sumOf { it.size }
}

data class ResourceCacheState(
    val working: Boolean = false,
    val bytes: Long = 0,
    val clearable: Boolean = false,
    val confirmation: ResourceRelease? = null,
    val message: String? = null,
)

/** Only transport files are disposable. Installed environments and user files are outside these roots. */
class ResourceCacheController(context: Context, private val scope: CoroutineScope) {
    @Suppress("DEPRECATION")
    val legacy = SharedArtifactDirectory(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "SpatialStudio/Resources-v1"),
        Environment::isExternalStorageManager,
    )
    private val roots by lazy {
        // Android aliases /data/user/0 to /data/data. Resolve the trusted parent, not cache entries.
        val files = context.filesDir.canonicalFile
        listOf("environment-downloads/cache", "wine-downloads/cache", "spatial-environments",
            "resource-cache-transfer").map { File(files, it) }
    }
    private val privateName = Regex("([a-f0-9]{64})\\.(artifact|bundle|volume|partial|etag|assembling|importing)")
    private val mutable = MutableStateFlow(ResourceCacheState())
    val state = mutable.asStateFlow()
    private val access = ArtifactCacheAccess()
    var installedResourcesBusy: () -> Boolean = { false }
    var retainedSceneDigests: () -> Set<String> = { emptySet() }

    fun beginUse() = access.beginUse(waitForMaintenance = true)
    fun endUse() = access.endUse()
    fun <T> using(block: () -> T): T { beginUse(); try { return block() } finally { endUse() } }

    private fun scan(preview: Boolean = false, release: ResourceRelease? = null): ResourceCacheState {
        val retained = retainedSceneDigests()
        val selected = if (preview) mutableSetOf<CachedFile>() else null
        var bytes = 0L
        var clearable = false
        for (root in roots) {
            if (!root.exists() || root.canonicalFile != root) continue
            for (file in root.listFiles() ?: throw IOException("resource cache listing failed")) {
                val match = privateName.matchEntire(file.name) ?: continue
                val attr = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (!attr.isRegularFile) continue
                if (match.groupValues[2] != "bundle" || match.groupValues[1] !in retained) {
                    if (preview || release != null) {
                        val item = CachedFile(file, attr.size(), attr.lastModifiedTime().toMillis(), attr.fileKey())
                        if (release != null && item in release.files) {
                            Files.delete(file.toPath())
                            continue
                        }
                        selected?.add(item)
                    }
                    clearable = true
                }
                bytes += attr.size()
            }
        }
        return ResourceCacheState(bytes = bytes, clearable = clearable,
            confirmation = selected?.takeIf { it.isNotEmpty() }?.let(::ResourceRelease))
    }

    fun refresh() = runOperation { scan() }
    fun requestRelease() = runOperation { scan(preview = true) }
    fun cancelRelease(request: ResourceRelease) = mutable.update {
        if (it.confirmation === request) it.copy(confirmation = null) else it
    }
    fun confirmRelease(request: ResourceRelease) = runOperation(request) {
        access.maintain(installedResourcesBusy) { scan(release = request) }
    }

    private fun runOperation(request: ResourceRelease? = null, block: () -> ResourceCacheState) {
        val old = mutable.value
        if (old.working || old.confirmation !== request ||
            !mutable.compareAndSet(old, old.copy(working = true, confirmation = null, message = null))) return
        scope.launch(Dispatchers.IO) {
            mutable.value = try { block() } catch (failure: IOException) {
                val reason = when {
                    failure is ArtifactCacheBusy -> "busy"
                    request != null -> "release_failed"
                    else -> "operation_failed"
                }
                StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, Events.RESOURCE_CACHE, result = reason,
                    fields = mapOf("reason" to failure.javaClass.simpleName))
                old.copy(confirmation = null, message = reason)
            }
        }
    }
}
