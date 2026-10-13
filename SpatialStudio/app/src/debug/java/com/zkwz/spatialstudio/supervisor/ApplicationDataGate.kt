package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.rootfs.ApplicationDataCleaner
import com.zkwz.spatialstudio.rootfs.ApplicationDataProcesses
import java.io.File
import java.nio.file.Files
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Exercises the product filesystem implementation exclusively in owned app-cache fixtures. */
internal object ApplicationDataGate {
    fun run(app: SpatialApplication): JSONObject {
        val base = File(app.cacheDir, "application-data-gate-" + UUID.randomUUID()).apply { check(mkdir()) }
        val checks = JSONArray()
        fun record(name: String, passed: Boolean) { checks.put(JSONObject().put("name", name).put("passed", passed)); check(passed) }
        try {
            for (policy in app.graph.catalog.applicationDataPolicies()) {
                val home = File(base, policy.packageName).apply { check(mkdir()) }
                val document = File(home, "Documents/keep").apply { parentFile.mkdirs(); writeText("owned-fixture") }
                for (path in policy.homePaths) {
                    val target = File(home, path)
                    if (path.endsWith(".conf") || path == ".imv_config") {
                        target.parentFile.mkdirs(); target.writeText("owned-fixture")
                    } else {
                        target.mkdirs(); File(target, "fixture").writeText("owned-fixture")
                        Files.createSymbolicLink(File(target, "linked-document").toPath(), document.toPath())
                    }
                }
                ApplicationDataCleaner(home).clear(policy.homePaths)
                record(policy.packageName, policy.homePaths.none { File(home, it).exists() } && document.readText() == "owned-fixture")
            }
            val home = File(base, "link-boundary").apply { mkdir() }
            val retained = File(home, ".config/retained").apply { mkdirs() }
            val outside = File(base, "outside").apply { mkdir() }
            Files.createSymbolicLink(File(home, ".config/redirected").toPath(), outside.toPath())
            record("redirected-root-no-deletion", runCatching {
                ApplicationDataCleaner(home).clear(listOf(".config/retained", ".config/redirected"))
            }.isFailure && retained.exists() && outside.exists())
            record("shared-database-rejected", runCatching { ApplicationDataCleaner(home).clear(listOf(".config/dconf/user")) }.isFailure)
            // Real /proc access under the product Android UID; no process args or private paths are output.
            ApplicationDataProcesses().requireStopped(checkNotNull(app.graph.rootfsManager.liveRootfsDir()), listOf("usr/bin/spatial-owned-data-gate-not-a-program"))
            record("host-process-scan", true)
            return JSONObject().put("result", "passed").put("checks", checks)
        } catch (error: Exception) {
            return JSONObject().put("result", "failed").put("checks", checks)
                .put("reason", error.javaClass.simpleName)
                .put("location", error.stackTrace.firstOrNull()?.let { "${it.className}:${it.lineNumber}" })
        } finally { base.deleteRecursively() }
    }
}
