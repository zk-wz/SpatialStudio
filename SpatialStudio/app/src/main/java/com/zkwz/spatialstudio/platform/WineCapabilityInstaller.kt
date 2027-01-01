package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import com.zkwz.spatialstudio.rootfs.EnvironmentCapability
import com.zkwz.spatialstudio.rootfs.EnvironmentLedger
import com.zkwz.spatialstudio.rootfs.EnvironmentVersion
import com.zkwz.spatialstudio.rootfs.InitializationProgress
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Optional lane: never requested by rootfs initialization or ordinary environment updates. */
class WineCapabilityInstaller(
    private val filesDir: File,
    private val rootfs: RootfsManager,
    remote: RemoteEnvironment,
    private val provisioner: GuestProvisioner,
    private val launcher: GuestAppLauncher,
    private val refreshCatalog: suspend () -> Unit,
    private val english: () -> Boolean,
    private val writes: Mutex,
) {
    // Only a newly admitted capability request selects a manifest. Keep it through confirmation and retry.
    @Volatile internal var remote = remote
        private set

    internal fun selectManifest(source: RemoteEnvironment) {
        remote = source
    }

    private fun ledger(root: File) = EnvironmentLedger(File(filesDir, "wine-version.json"), root, EnvironmentCapability.WINE)

    fun currentVersion(): String? {
        val root = rootfs.liveRootfsDir() ?: return null
        val host = File(filesDir, "wine-version.json")
        if (!host.exists()) {
            val file = File(root, "etc/spatialdesktop/.environment-version")
            check(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() <= 512)
            check(file.readLines().none { it.startsWith("wine=") }) { "Wine continuity record is missing" }
            return null
        }
        val version = ledger(root).requireVersion()
        if (version == remote.selection.getString("baselineVersion")) return null
        check(File(root, "opt/spatial-wine/versions/$version/verified.json").isFile &&
            File(root, "usr/local/bin/spatial-wine").isFile) { "Wine runtime incomplete" }
        return version
    }

    fun ready(requirement: CapabilityRequirement): Boolean = currentVersion()?.let {
        EnvironmentVersion.parse(it) >= EnvironmentVersion.parse(requirement.minVersion)
    } == true

    suspend fun install(requirement: CapabilityRequirement, publish: (InitializationSnapshot) -> Unit) {
        writes.withLock { installWithLock(requirement, publish) }
    }

    private suspend fun installWithLock(requirement: CapabilityRequirement, publish: (InitializationSnapshot) -> Unit) {
        require(requirement.capability == "wine")
        if (ready(requirement)) return
        val remote = this.remote
        val use = checkNotNull(rootfs.tryAcquireUse()) { "Environment maintenance is busy" }
        use.use {
            val root = checkNotNull(rootfs.liveRootfsDir())
            val ledger = ledger(root)
            val host = File(filesDir, "wine-version.json")
            if (!host.exists()) ledger.initialize(remote.selection.getString("baselineVersion"))
            var current = ledger.requireVersion()
            val rows = checkNotNull(remote.upgradePath(current, requirement.minVersion))
            val target = rows.lastOrNull()?.getJSONObject("metadata")?.getString("version") ?: current
            val plan = org.json.JSONObject().put("schemaVersion", 1).put("patches", org.json.JSONArray(rows.map {
                org.json.JSONObject().put("id", it.getJSONObject("metadata").getString("id")).put("steps", it.getJSONObject("progress").getJSONArray("steps"))
            }))
            val progress = InitializationProgress(if (rows.isEmpty()) emptyList() else InitializationProgress.parsePlan(plan.toString(), english()), publish = publish)
            progress.environment()
            try {
                remote.prefetch(rows.map { it.getJSONObject("metadata").getString("id") }.toSet())
                for ((index, row) in rows.withIndex()) {
                    val meta = row.getJSONObject("metadata")
                    val id = meta.getString("id")
                    val version = meta.getString("version")
                    val sources = meta.getJSONArray("supportedSourceVersions")
                    check((0 until sources.length()).any { sources.getString(it) == current })
                    val reporter = remote.foregroundSteps(progress.reporter(id))
                    val directory = remote.prepare(id, reporter)
                    var begun = false
                    val steps = row.getJSONObject("progress").getJSONArray("steps")
                    for (i in 0 until steps.length()) {
                        val step = steps.getJSONObject(i).getString("id")
                        if (step == "catalog") continue
                        reporter.begin(step)
                        check(provisioner.applyCapabilityPatch(directory, current, version, step, id) {
                            if (!begun) {
                                remote.requireInstallSpace(id)
                                ledger.begin(current, version)
                                begun = true
                            }
                        })
                        reporter.done(step)
                    }
                    check(begun)
                    fun commit() = ledger.commit(current, version) { remote.activate(id) }
                    if (current == remote.selection.getString("baselineVersion")) commit()
                    else launcher.switchWineRuntime(::commit)
                    current = version
                    if (index != rows.lastIndex) reporter.skip("catalog")
                }
                ledger.requireTarget(null, target)
                removePreviousRuntimes(root, target)
                val catalogReporter = rows.lastOrNull()?.getJSONObject("metadata")?.getString("id")?.let { remote.foregroundSteps(progress.reporter(it)) }
                catalogReporter?.begin("catalog")
                refreshCatalog()
                catalogReporter?.done("catalog")
                check(ready(requirement))
            } catch (failure: Exception) { progress.reporter("").fail(); throw failure
            } finally { remote.stop(); progress.close() }
        }
    }

    @OptIn(ExperimentalPathApi::class)
    private fun removePreviousRuntimes(root: File, active: String) {
        val versions = root.toPath().resolve("opt/spatial-wine/versions")
        val versionName = Regex("[0-9]{6}(?:-[1-9][0-9]*)?")
        Files.newDirectoryStream(versions).use { entries ->
            for (entry in entries) {
                val name = entry.fileName.toString()
                if (name != active && versionName.matches(name) && Files.isDirectory(entry, NOFOLLOW_LINKS)) {
                    entry.deleteRecursively()
                }
            }
        }
    }
}
