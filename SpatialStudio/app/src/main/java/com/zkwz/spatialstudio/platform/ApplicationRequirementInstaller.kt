package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.content.tools.CapabilityAvailability
import com.zkwz.spatialstudio.pkgman.CapabilityRequirement
import com.zkwz.spatialstudio.rootfs.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal fun RemoteEnvironment.upgradePath(current: String, minimum: String): List<JSONObject>? {
    val steps = patches.map { row ->
        val meta = row.getJSONObject("metadata")
        val sources = meta.getJSONArray("supportedSourceVersions")
        EnvironmentPatchStep(meta.getString("id"), meta.getString("version"),
            (0 until sources.length()).map(sources::getString).toSet())
    }
    val path = environmentPatchPath(current, minimum, steps) ?: return null
    return path.map { step -> patches.first { it.getJSONObject("metadata").getString("id") == step.id } }
}

/** Reads each installed lane and delegates to its existing patch executor. */
class ApplicationRequirementInstaller(
    private val filesDir: File,
    private val rootfs: RootfsManager,
    private val general: RemoteEnvironment,
    private val wine: RemoteEnvironment,
    private val generalInstaller: GeneralEnvironmentInstaller,
    private val wineInstaller: WineCapabilityInstaller,
    private val refreshCatalog: suspend (String) -> Unit,
    private val english: () -> Boolean,
) {
    fun inspect(requirement: CapabilityRequirement): CapabilityAvailability {
        val remote = when (requirement.capability) {
            "system" -> general
            "wine" -> wine
            else -> return CapabilityAvailability(null)
        }
        val current = if (requirement.capability == "wine") wineInstaller.currentVersion() else {
            val root = checkNotNull(rootfs.liveRootfsDir())
            EnvironmentLedger(File(filesDir, "environment-version.json"), root).requireVersion()
        }
        if (current != null && EnvironmentVersion.parse(current) >= EnvironmentVersion.parse(requirement.minVersion))
            return CapabilityAvailability(current)
        val path = remote.upgradePath(current ?: remote.selection.getString("baselineVersion"), requirement.minVersion)
        return CapabilityAvailability(current, path?.lastOrNull()?.getJSONObject("metadata")?.getString("version"))
    }

    suspend fun install(requirement: CapabilityRequirement, publish: (InitializationSnapshot) -> Unit) {
        if (requirement.capability == "wine") {
            wineInstaller.install(requirement, publish)
            return
        }
        val root = checkNotNull(rootfs.liveRootfsDir())
        val current = EnvironmentLedger(File(filesDir, "environment-version.json"), root).requireVersion()
        val path = checkNotNull(general.upgradePath(current, requirement.minVersion))
        if (path.isEmpty()) return
        val plan = JSONObject().put("schemaVersion", 1).put("patches", JSONArray(path.map { row ->
            JSONObject().put("id", row.getJSONObject("metadata").getString("id"))
                .put("steps", row.getJSONObject("progress").getJSONArray("steps"))
        }))
        val progress = InitializationProgress(InitializationProgress.parsePlan(plan.toString(), english()), publish = publish)
        try {
            val use = checkNotNull(rootfs.tryAcquireUse()) { "Environment maintenance is busy" }
            use.use {
                progress.environment()
                val installed = generalInstaller.prepare(progress.reporter(""), path)
                val last = general.foregroundSteps(progress.reporter(path.last().getJSONObject("metadata").getString("id")))
                last.begin("catalog")
                refreshCatalog(installed)
                last.done("catalog")
            }
        } catch (failure: Exception) {
            progress.reporter("").fail()
            throw failure
        } finally {
            general.stop()
            progress.close()
        }
    }
}
