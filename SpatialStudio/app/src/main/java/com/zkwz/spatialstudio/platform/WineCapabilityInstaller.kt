package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import com.zkwz.spatialstudio.rootfs.EnvironmentCapability
import com.zkwz.spatialstudio.rootfs.EnvironmentLedger
import com.zkwz.spatialstudio.rootfs.EnvironmentVersion
import com.zkwz.spatialstudio.rootfs.InitializationProgress
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import java.io.File
import java.nio.file.Files

/** Optional lane: never requested by rootfs initialization or ordinary environment updates. */
class WineCapabilityInstaller(
    private val filesDir: File,
    private val rootfs: RootfsManager,
    private val remote: RemoteEnvironment,
    private val provisioner: GuestProvisioner,
    private val refreshCatalog: suspend () -> Unit,
    private val english: () -> Boolean,
) {
    private val known: Set<String> get() = remote.selection.getJSONArray("knownVersions").let { rows -> (0 until rows.length()).map(rows::getString).toSet() }
    private fun ledger(root: File) = EnvironmentLedger(File(filesDir, "wine-version.json"), root, EnvironmentCapability.WINE)

    fun ready(requirement: CapabilityRequirement): Boolean {
        require(requirement.capability == "wine")
        val root = rootfs.liveRootfsDir() ?: return false
        val host = File(filesDir, "wine-version.json")
        if (!host.exists()) {
            val file = File(root, "etc/spatialdesktop/.environment-version")
            check(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() <= 512)
            check(file.readLines().none { it.startsWith("wine=") }) { "Wine continuity record is missing" }
            return false
        }
        val version = ledger(root).requireVersion(known)
        val required = maxOf(EnvironmentVersion.parse(requirement.minVersion), EnvironmentVersion.parse(remote.selection.getString("targetVersion")))
        if (EnvironmentVersion.parse(version) < required) return false
        return File(root, "opt/spatial-wine/versions/$version/verified.json").isFile &&
            File(root, "usr/local/bin/spatial-wine").isFile
    }

    suspend fun install(requirement: CapabilityRequirement, publish: (InitializationSnapshot) -> Unit) {
        require(requirement.capability == "wine")
        val target = remote.selection.getString("targetVersion")
        check(EnvironmentVersion.parse(target) >= EnvironmentVersion.parse(requirement.minVersion))
        val use = checkNotNull(rootfs.tryAcquireUse()) { "Environment maintenance is busy" }
        use.use {
            val root = checkNotNull(rootfs.liveRootfsDir())
            val ledger = ledger(root)
            val host = File(filesDir, "wine-version.json")
            if (!host.exists()) ledger.initialize(remote.selection.getString("baselineVersion"))
            var current = ledger.requireVersion(known)
            val rows = remote.patches.filter { EnvironmentVersion.parse(it.getJSONObject("metadata").getString("version")) > EnvironmentVersion.parse(current) }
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
                    val reporter = progress.reporter(id)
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
                    ledger.commit(current, version)
                    remote.activate(id)
                    current = version
                    if (index != rows.lastIndex) reporter.skip("catalog")
                }
                ledger.requireTarget(known, target)
                val catalogReporter = rows.lastOrNull()?.getJSONObject("metadata")?.getString("id")?.let(progress::reporter)
                catalogReporter?.begin("catalog")
                refreshCatalog()
                catalogReporter?.done("catalog")
                check(ready(requirement))
            } catch (failure: Exception) { progress.reporter("").fail(); throw failure
            } finally { remote.stop(); progress.close() }
        }
    }
}
