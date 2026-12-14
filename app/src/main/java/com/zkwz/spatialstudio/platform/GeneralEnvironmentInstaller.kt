package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.diagnostics.*
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestProvisioner
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/** Shared executor for ordinary initialization and explicitly requested system upgrades. */
class GeneralEnvironmentInstaller(
    private val filesDir: File,
    private val rootfs: RootfsManager,
    private val remote: RemoteEnvironment,
    private val provisioner: GuestProvisioner,
    private val supervisor: RuntimeSupervisor,
    private val launcher: GuestAppLauncher,
    private val mutex: Mutex,
) {
    suspend fun prepare(progress: InitializationReporter, applicationPath: List<JSONObject>? = null) = mutex.withLock {
        val root = checkNotNull(rootfs.liveRootfsDir())
        val ledger = com.zkwz.spatialstudio.rootfs.EnvironmentLedger(File(filesDir, "environment-version.json"), root)
        val knownRows = remote.selection.getJSONArray("knownVersions")
        val known = if (applicationPath == null) (0 until knownRows.length()).map(knownRows::getString).toSet() else null
        val rows = applicationPath ?: remote.patches
        val admission = ledger.inspect(known)
        StructuredLog.event(if (admission.version == null) LogLevel.WARN else LogLevel.INFO,
            Component.ROOTFS_MANAGER, Events.ENVIRONMENT_VERSION_CHECK,
            result = if (admission.version == null) "rejected" else "ok",
            fields = mapOf("reason" to (admission.rejection?.name ?: "ACCEPTED"),
                "environment_version" to (admission.version ?: ""), "step" to "admission"))
        var current = admission.version ?: run {
            remote.stop()
            throw com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected(checkNotNull(admission.rejection))
        }
        val firstInitialization = applicationPath == null && current == remote.selection.getString("baselineVersion")
        val pending = rows.filter { row ->
            com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(row.getJSONObject("metadata").getString("id")) >
                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(current)
        }
        if (pending.isEmpty()) remote.stop()
        else remote.prefetch(pending.map { it.getJSONObject("metadata").getString("id") }.toSet())
        try {
            for ((index, row) in rows.withIndex()) {
                val meta = row.getJSONObject("metadata"); val id = meta.getString("id")
                val reporter = remote.foregroundSteps(progress.forPatch(id))
                val steps = row.getJSONObject("installPlan")
                val progressRows = row.getJSONObject("progress").getJSONArray("steps")
                if (row !in pending) {
                    for (j in 0 until progressRows.length()) {
                        val key = progressRows.getJSONObject(j).getString("id")
                        if (key != "catalog" || index != rows.lastIndex) reporter.skip(key)
                    }
                    continue
                }
                val sources = meta.getJSONArray("supportedSourceVersions")
                check((0 until sources.length()).any { sources.getString(it) == current })
                val directory = remote.prepare(id, reporter)
                var patchBegun = false
                val beginPatch: () -> Unit = {
                    if (!patchBegun) {
                        remote.requireInstallSpace(id)
                        ledger.begin(current, id)
                        remote.patchInProgress = true
                        patchBegun = true
                    }
                }
                when (steps.getString("executor")) {
                    "offline-initialization" -> {
                        val modes = steps.optJSONObject("sourceModes")
                        val mode = modes?.getString(current) ?: "initialize"
                        val protection = if (modes != null)
                            com.zkwz.spatialstudio.supervisor.EnvironmentPatchSource(
                                File(directory, "payload/managed-upgrades"), current, id) else null
                        if (mode == "initialize") {
                            check(current == remote.selection.getString("baselineVersion"))
                            check(rootfs.applyInitialEnvironment(reporter, beginPatch))
                            val manifest = remote.payload.open("initial-apps/manifest.json").use { it.readBytes() }
                            val applications = com.zkwz.spatialstudio.rootfs.InitialApplications(manifest) { name ->
                                remote.payload.open("initial-apps/$name")
                            }
                            check(provisioner.ensureInitialApplications(applications, reporter, protection))
                            reporter.begin("credentials")
                            if (supervisor.state.value == com.zkwz.spatialstudio.supervisor.SessionState.RUNNING) {
                                check(launcher.prepareSessionCredentials() != com.zkwz.spatialstudio.supervisor.CredentialReadiness.UNAVAILABLE)
                            }
                            reporter.done("credentials")
                        } else {
                            check(mode == "protect-installed" && protection != null)
                            for (j in 0 until progressRows.length()) {
                                val key = progressRows.getJSONObject(j).getString("id")
                                if (key !in setOf("upgrade-exclusions", "catalog")) reporter.skip(key)
                            }
                        }
                        if (protection != null) {
                            reporter.begin("upgrade-exclusions")
                            check(provisioner.applyEnvironmentPatch(protection.directory, current, id,
                                "upgrade-exclusions", beginPatch))
                            reporter.done("upgrade-exclusions")
                        }
                    }
                    "local-script-v1" -> {
                        for (j in 0 until progressRows.length()) {
                            val key = progressRows.getJSONObject(j).getString("id")
                            if (key != "catalog") reporter.begin(key)
                            if (key != "catalog") {
                                check(provisioner.applyEnvironmentPatch(directory, current, id, key, beginPatch))
                                reporter.done(key)
                            }
                        }
                    }
                    else -> error("Unsupported environment patch executor")
                }
                check(patchBegun) { "Patch performed no admitted operation" }
                ledger.commit(current, id)
                remote.activate(id)
                current = id
                remote.patchInProgress = false
                if (index != rows.lastIndex) reporter.skip("catalog")
            }
            val installed = ledger.requireTarget(known, applicationPath?.lastOrNull()?.getJSONObject("metadata")?.getString("version") ?: remote.selection.getString("targetVersion"))
            if (firstInitialization) remote.finishInitialDownloads(pending)
            installed
        } catch (failure: Exception) { remote.stop(); throw failure }
        finally { remote.patchInProgress = false }
    }
}
