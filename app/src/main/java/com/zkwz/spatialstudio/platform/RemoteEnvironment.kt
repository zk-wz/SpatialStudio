package com.zkwz.spatialstudio.platform

import android.content.Context
import android.os.Environment
import android.os.ParcelFileDescriptor
import com.zkwz.spatialstudio.JniRootfsExtractor
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.download.ArtifactDownloader
import com.zkwz.spatialstudio.download.ArtifactSpaceInsufficient
import com.zkwz.spatialstudio.download.TransferProgress
import com.zkwz.spatialstudio.rootfs.EnvironmentPayload
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import com.zkwz.spatialstudio.rootfs.RootfsManifest
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.CancellationException
import org.json.JSONObject

/** Owns a single initialization transport queue, independent of the Guest writer. */
class RemoteEnvironment(context: Context, private val resourceCache: com.zkwz.spatialstudio.resourcecache.ResourceCacheController,
    assetPath: String = "environment-patches/downloads.json", storageKey: String = "environment",
    val transferQueue: ExecutorService = Executors.newSingleThreadExecutor { task -> Thread(task, "environment-transfer").apply { isDaemon = true } },
) {
    private val downloads = (context.applicationContext as SpatialApplication).environmentDownloads
    private val base = File(context.filesDir, "$storageKey-downloads")
    private val downloader = ArtifactDownloader(File(base, "cache"), allowNetwork = SharedEnvironmentArtifacts.allowNetwork,
        sharedCache = resourceCache, diagnostics = { logArtifactTransfer(it,
            Component.ROOTFS_MANAGER, storageKey) }) {
        SharedEnvironmentArtifacts.open(context, it)
    }
    val payload = EnvironmentPayload(File(context.filesDir, "$storageKey-payloads"))
    val manifest = context.assets.open(assetPath).bufferedReader().use { JSONObject(it.readText()) }
    val selection: JSONObject = manifest.getJSONObject("selection")
    val patches: List<JSONObject> = manifest.getJSONArray("patches").let { rows -> (0 until rows.length()).map(rows::getJSONObject) }
    private val jobs = LinkedHashMap<String, Future<File>>()
    @Volatile private var waiting: InitializationReporter? = null
    @Volatile private var latest: TransferProgress? = null
    @Volatile private var stopped = false
    @Volatile var patchInProgress = false
    private var rootfs: File? = null

    private fun obtain(artifact: Artifact, publish: (TransferProgress) -> Unit): File =
        EnvironmentTransfer(downloads, publish).use { transfer ->
            downloader.obtain(artifact, cancelled = { stopped }, network = transfer, progress = transfer::progress)
        }

    fun foregroundSteps(reporter: InitializationReporter): InitializationReporter =
        object : InitializationReporter by reporter {
            override fun begin(step: String) {
                downloads.awaitForeground(reporter)
                reporter.begin(step)
            }
        }

    fun downloadRootfs(progress: InitializationReporter) {
        stopped = false
        val source = manifest.getJSONObject("rootfs")
        rootfs = obtain(Artifact.parse(source.getJSONObject("artifact"))) {
            progress.transfer(it, true)
        }
        progress.image(0, source.getJSONObject("installManifest").getLong("totalBytes"))
        progress.transfer(null, false)
    }

    fun prepareExtraction(progress: InitializationReporter): RootfsManifest {
        val installManifest = RootfsManifest.parse(manifest.getJSONObject("rootfs").getJSONObject("installManifest").toString())
        var required = Math.addExact(installManifest.totalBytes, 512L * 1024 * 1024)
        for (patch in patches) {
            val row = patch.getJSONObject("artifact")
            val transport = if (row.getJSONArray("parts").length() == 1) row.getLong("size") else Math.multiplyExact(row.getLong("size"), 2L)
            required = Math.addExact(required, Math.addExact(transport, Math.addExact(row.getLong("totalBytes"), row.getLong("installationBytes"))))
        }
        if (base.usableSpace < required) throw ArtifactSpaceInsufficient()
        downloads.awaitForeground(progress)
        // Only now may the patch queue compete for transport; extraction runs on the caller.
        prefetch(preview = progress)
        return installManifest
    }
    @Synchronized fun prefetch(ids: Set<String> = patches.map { it.getJSONObject("metadata").getString("id") }.toSet(),
        preview: InitializationReporter? = null) {
        stopped = false
        patches.filter { it.getJSONObject("metadata").getString("id") in ids }.forEach { row ->
            val descriptor = row.getJSONObject("artifact")
            val id = descriptor.getString("id")
            // Keep failures until prepare observes them. Only a new install may retry.
            if (id in jobs) return@forEach
            jobs[id] = transferQueue.submit<File> {
                obtain(Artifact.parse(descriptor, verifyDigest = true)) {
                    latest = it
                    val receiver = waiting
                    if (receiver != null) receiver.transfer(it, true) else preview?.transfer(it, false)
                }
            }
        }
    }
    fun prepare(id: String, progress: InitializationReporter): File = resourceCache.using {
        val row = patches.single { it.getJSONObject("metadata").getString("id") == id }
        val descriptor = row.getJSONObject("artifact")
        prefetch(setOf(id))
        waiting = progress
        latest?.let { progress.transfer(it, true) }
        val archive = try { checkNotNull(jobs[id]).get()
        } catch (failure: ExecutionException) { throw (failure.cause ?: failure)
        } finally { waiting = null; progress.transfer(null, false) }
        downloads.awaitForeground(progress)
        val directory = payload.directory(id, descriptor.getString("sha256"))
        val ready = File(directory, ".verified")
        if (!ready.isFile) {
            val staging = File(directory.path + ".partial")
            if (staging.exists()) check(staging.deleteRecursively())
            if (base.usableSpace <= descriptor.getLong("totalBytes") + 64L * 1024 * 1024) throw ArtifactSpaceInsufficient()
            check(staging.mkdirs())
            ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val total = descriptor.getLong("totalBytes")
                progress.transfer(TransferProgress("Unpacking", 0, total, 1, 1), true)
                val result = JniRootfsExtractor().extract(fd.fd, 0, staging.path, total, { value ->
                    progress.transfer(TransferProgress("Unpacking", value.bytesWritten, total, 1, 1), true)
                }, { stopped })
                check(result.ok && result.problems.isEmpty() && !result.canceled && result.entryCount == descriptor.getLong("entryCount") &&
                    result.wroteBytes == descriptor.getLong("totalBytes")) { "Patch extraction failed" }
            }
            progress.transfer(TransferProgress("Verifying", 0, descriptor.getLong("totalBytes"), 1, 1), true)
            val membersFile = File(staging, "members.json")
            check(membersFile.isFile && membersFile.length() <= 1024 * 1024)
            val members = JSONObject(membersFile.readText()).getJSONArray("files")
            check(members.length() in 1..4096)
            val names = HashSet<String>()
            var verifiedBytes = 0L
            for (i in 0 until members.length()) {
                val member = members.getJSONObject(i); val name = member.getString("path")
                require(name.split('/').none { it in setOf("", ".", "..") } && !name.startsWith('/'))
                require(names.add(name))
                val file = File(staging, name)
                check(file.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath()) &&
                    !Files.isSymbolicLink(file.toPath()) && file.isFile && file.length() == member.getLong("size"))
                verifiedBytes += file.length()
                progress.transfer(TransferProgress("Verifying", verifiedBytes, descriptor.getLong("totalBytes"), 1, 1), true)
            }
            check(staging.walkTopDown().filter { it.isFile }.map { it.relativeTo(staging).invariantSeparatorsPath }.toSet() == names + "members.json")
            val installedMetadata = JSONObject(File(staging, "patch.json").readText())
            check(installedMetadata.getString("id") == id && installedMetadata.getString("version") == com.zkwz.spatialstudio.rootfs.patchVersion(id).value)
            File(staging, ".verified").writeText(id)
            if (directory.exists()) check(directory.deleteRecursively())
            Files.move(staging.toPath(), directory.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        for ((name, expected) in listOf("patch.json" to row.getJSONObject("metadata"),
                "install-plan.json" to row.getJSONObject("installPlan"),
                "progress.json" to row.getJSONObject("progress"))) {
            val file = File(directory, name)
            check(file.isFile && file.length() <= 1024 * 1024 &&
                samePatchJson(JSONObject(file.readText()), expected)) { "Patch contract differs from APK: $name" }
        }
        progress.transfer(null, false)
        downloads.awaitForeground(progress)
        directory
    }
    fun requireInstallSpace(id: String) {
        val descriptor = patches.single { it.getJSONObject("metadata").getString("id") == id }.getJSONObject("artifact")
        if (base.usableSpace < descriptor.getLong("installationBytes")) throw ArtifactSpaceInsufficient()
    }
    fun activate(id: String) {
        val row = patches.single { it.getJSONObject("metadata").getString("id") == id }
        payload.activate(id, row.getJSONObject("artifact").getString("sha256"))
    }
    fun rootfsFd(): Int = resourceCache.using { ParcelFileDescriptor.open(checkNotNull(rootfs), ParcelFileDescriptor.MODE_READ_ONLY).detachFd() }
    fun fileFd(name: String): Int = ParcelFileDescriptor.open(payload.file(name), ParcelFileDescriptor.MODE_READ_ONLY).detachFd()

    /** Release only the transport materials consumed by a committed first installation. */
    fun finishInitialDownloads(appliedPatches: List<JSONObject>) {
        rootfs = null
        if (Environment.isExternalStorageManager()) return
        val descriptors = listOf(manifest.getJSONObject("rootfs").getJSONObject("artifact")) +
            appliedPatches.map { it.getJSONObject("artifact") }
        resourceCache.using {
            for (descriptor in descriptors) {
                try {
                    downloader.discard(Artifact.parse(descriptor))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    StructuredLog.event(LogLevel.WARN, Component.ROOTFS_MANAGER, Events.RESOURCE_CACHE,
                        result = "initial_download_cleanup_failed", fields = mapOf("reason" to failure.javaClass.simpleName))
                }
            }
        }
    }

    @Synchronized fun stop() {
        stopped = true
        jobs.values.forEach { if (!it.isDone) it.cancel(true) }
        jobs.clear()
        latest = null
    }
}

/** Object member order is irrelevant; operation and progress array order is part of the contract. */
internal fun samePatchJson(actual: Any?, expected: Any?): Boolean = when {
    actual is JSONObject && expected is JSONObject -> {
        val keys = actual.keys().asSequence().toSet()
        keys == expected.keys().asSequence().toSet() && keys.all { samePatchJson(actual.get(it), expected.get(it)) }
    }
    actual is org.json.JSONArray && expected is org.json.JSONArray ->
        actual.length() == expected.length() && (0 until actual.length()).all { samePatchJson(actual.get(it), expected.get(it)) }
    else -> actual == expected
}
