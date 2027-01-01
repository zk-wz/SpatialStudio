package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.GuestApplicationDefaults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption

sealed interface ProvisionState {
    data object Idle : ProvisionState
    data object Running : ProvisionState
    data object Ready : ProvisionState
    data class Failed(val detail: String, val retryable: Boolean) : ProvisionState
}

data class EnvironmentPatchSource(val directory: File, val sourceVersion: String, val targetVersion: String)

/**
 * Offline guest-base check and host-side staging. Package installation uses
 * only the APK's staged file repository and database, without refresh or system upgrade.
 */
class GuestProvisioner(
    private val supervisor: RuntimeSupervisor,
    private val rootfsDir: () -> File,
    private val readGuestBin: (name: String) -> ByteArray?,
    private val openMesaAsset: () -> InputStream?,
    private val prepareApplicationDefaults: (File) -> Unit = {},
    private val environmentUpdatesAllowed: () -> Boolean = { true },
    private val mesaProvision: () -> MesaProvision = { MESA_CURRENT },
) {

    private suspend fun withRootfsUse(writesPackages: Boolean = false, action: suspend () -> Boolean): Boolean {
        val lease = supervisor.tryAcquireProvisionUse(writesPackages) ?: return false
        return lease.use { action() }
    }

    suspend fun applyEnvironmentPatch(source: File, from: String, target: String, step: String,
        beforeWrite: () -> Unit = {}): Boolean = applyCapabilityPatch(source, from, target, step, target, beforeWrite)

    suspend fun applyCapabilityPatch(source: File, from: String, target: String, step: String,
        patchId: String, beforeWrite: () -> Unit = {}): Boolean {
        val lease = supervisor.tryAcquireProvisionUse(writesPackages = true)
        if (lease == null) {
            StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ENVIRONMENT_PATCH_STEP,
                result = "error", fields = mapOf("patch_id" to patchId, "step_id" to step,
                    "phase" to "admission", "reason" to "maintenance_busy"))
            return false
        }
        return lease.use { applyEnvironmentPatchWithLease(source, from, target, step, beforeWrite, patchId) }
    }

    private suspend fun applyEnvironmentPatchWithLease(source: File, from: String, target: String, step: String,
        beforeWrite: () -> Unit = {}, patchId: String = target): Boolean {
        var phase = "admission"
        fun report(result: String, reason: String = "") = StructuredLog.event(
            if (result == "error") LogLevel.ERROR else LogLevel.INFO, Component.RUNTIME_SUPERVISOR,
            Events.ENVIRONMENT_PATCH_STEP, result = result,
            fields = mapOf("patch_id" to patchId, "step_id" to step, "phase" to phase, "reason" to reason))
        return run {
            try {
                report("ok")
                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(from)
                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(target)
                require(com.zkwz.spatialstudio.rootfs.patchVersion(patchId).value == target)
                require(step.matches(Regex("[a-z][a-z0-9-]{0,47}")))
                phase = "session"
                report("begin")
                if (!supervisor.ensureProvisionSession()) { report("error", "session_unavailable"); return@run false }
                report("ok")
                phase = "begin-transaction"
                report("begin")
                beforeWrite()
                report("ok")
                phase = "stage"
                report("begin")
                val runtime = File(rootfsBase.parentFile.parentFile, "runtime")
                val destination = File(runtime, "environment-patches/$patchId")
                if (!destination.exists()) check(source.copyRecursively(destination, overwrite = false))
                report("ok")
                for (script in listOf("apply.sh", "verify.sh")) {
                    phase = script.removeSuffix(".sh")
                    report("begin")
                    check(File(destination, script).isFile)
                    val result = supervisor.launchProvisionCommand(listOf("/usr/bin/bash",
                        "/run/spatialdesktop/environment-patches/$patchId/$script", from, target, step), 300_000)
                    if (!exitedOk(result)) {
                        val exit = (result as? LaunchOutcome.Completed)?.exit
                        val reason = when {
                            exit?.signal != null -> "command_signal_${exit.signal}"
                            exit?.exitCode != null -> "command_exit_${exit.exitCode}"
                            else -> "command_not_completed_successfully"
                        }
                        report("error", reason)
                        return@run false
                    }
                    report("ok")
                }
                if (patchId.startsWith("wine-") && step == "wine-launcher") {
                    refreshManagedWineLauncher()
                    supervisor.networkMonitor.prepare()
                }
                true
            } catch (cancelled: CancellationException) { report("error", "cancelled"); throw cancelled
            } catch (failure: Exception) { report("error", failure.javaClass.simpleName); throw failure }
        }
    }

    private val provisionMutex = Mutex()

    @Volatile
    var state: ProvisionState = ProvisionState.Idle
        private set

    private val rootfsBase: File
        get() = rootfsDir()

    private val marker: File
        get() = File(rootfsBase, "usr/local/share/spatialdesktop/provision-v1")

    suspend fun isReady(): Boolean {
        if (File(rootfsBase, "usr/bin/foot").isFile) return true
        return marker.isFile
    }

    /**
     * Offline: `/usr/bin/foot` from the guest-base overlay is enough to open
     * a terminal. No network, session or package transaction.
     */
    suspend fun ensureProvisioned(): Boolean = withRootfsUse { provisionMutex.withLock { ensureProvisionedWithLease() } }

    private suspend fun ensureProvisionedWithLease(): Boolean {
        state = ProvisionState.Running
        return try {
            val foot = File(rootfsBase, "usr/bin/foot")
            if (!foot.isFile) {
                failProvision(
                    "offline guest-base missing /usr/bin/foot; reinstall rootfs",
                    LaunchOutcome.NotRunning,
                )
                return false
            }
            stageHostFiles()
            marker.parentFile?.mkdirs()
            marker.writeText("guest-base-v1\nfoot\nyay\n")
            state = ProvisionState.Ready
            StructuredLog.event(
                LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "ok", fields = mapOf("target" to "provision", "mode" to "offline-guest-base"),
            )
            true
        } catch (e: Exception) {
            state = ProvisionState.Failed(e.message ?: "provision exception", retryable = true)
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                fields = mapOf("target" to "provision", "detail" to (e.message ?: "")),
            )
            false
        }
    }

    /**
     * Offline path on the Phase 3 critical line: stages the test client +
     * foot config without any network or session dependency. The guest client
     * is static-musl and needs no installed packages. Returns true when the
     * client binary is staged and executable.
     */
    suspend fun ensureTestClientStaged(): Boolean = withRootfsUse { ensureTestClientStagedWithLease() }

    private suspend fun ensureTestClientStagedWithLease(): Boolean {
        try {
            stageHostFiles()
            return File(rootfsBase, "usr/local/bin/guest-shm-client").isFile
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                fields = mapOf("target" to "stage-client", "detail" to (e.message ?: "")),
            )
            return false
        }
    }

    /**
     * Offline staging of the GPU probe clients (guest-vk-probe,
     * guest-egl-probe): host-side writes only, no session or network needed.
     */
    suspend fun ensureGpuProbesStaged(): Boolean = withRootfsUse { ensureGpuProbesStagedWithLease() }

    private suspend fun ensureGpuProbesStagedWithLease(): Boolean {
        return try {
            for (name in listOf("guest-vk-probe", "guest-egl-probe")) {
                val bytes = readGuestBin(name)
                if (bytes == null) {
                    StructuredLog.event(
                        LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                        result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                        fields = mapOf("target" to "stage-gpu-probe", "detail" to "asset missing: $name"),
                    )
                    return false
                }
                val dst = File(rootfsBase, "usr/local/bin/$name")
                dst.parentFile?.mkdirs()
                stageGuestExecutable(dst,bytes)
            }
            true
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                fields = mapOf("target" to "stage-gpu-probe", "detail" to (e.message ?: "")),
            )
            false
        }
    }

    private val gpuMarker: File
        get() = File(rootfsBase, "usr/local/share/spatialdesktop/gpu-provision-v1")

    fun isGpuReady(): Boolean = gpuMarker.isFile && mesaProvision().matches(gpuMarker.readText())

    /**
     * Phase 4 GPU provision: vulkan loader/glvnd runtime packages + the
     * private Mesa prefix at /opt/spatial-gpu (glvnd vendor JSON +
     * Vulkan ICD JSON dispatch; no LD_LIBRARY_PATH, no system mesa replace).
     * Idempotent via the gpu-provision-v1 marker (content includes the Mesa
     * artifact revision: a new driver build re-provisions automatically).
     * Requires a running session
     * (pacman + tar run in-guest); the Mesa asset itself is staged host-side.
     */
    suspend fun ensureGpuProvisioned(): Boolean = withRootfsUse(writesPackages = true) { ensureGpuProvisionedLocked() }

    private suspend fun ensureGpuProvisionedLocked(runtimeTargets: List<String> = GPU_RUNTIME_PACKAGES,
        progress: InitializationReporter = InitializationReporter.None): Boolean {
        val mesa = mesaProvision()
        if (gpuMarker.isFile && mesa.matches(gpuMarker.readText())) {
            progress.skip("gpu-runtime")
            progress.skip("gpu-files")
            return true
        }
        if (!environmentUpdatesAllowed()) return false
        progress.begin("gpu-runtime")
        try {
            val sessionUp = supervisor.ensureProvisionSession()
            if (!sessionUp) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                    fields = mapOf("target" to "gpu-provision", "detail" to "session start failed"),
                )
                return false
            }
            if (runtimeTargets.isNotEmpty() && !exitedOk(runManagedPackageCommand(
                    argv = listOf("/usr/bin/pacman", "-S", "--needed", "--noconfirm", "--noprogressbar") + runtimeTargets,
                    timeoutMs = 900_000,
                ))) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                    fields = mapOf("target" to "gpu-provision", "detail" to "pacman gpu packages failed"),
                )
                return false
            }
            progress.done("gpu-runtime")
            progress.begin("gpu-files")
            // 2. stage the Mesa asset host-side, extract in-guest.
            stageMesaArchive(File(rootfsBase, "opt/.gpu-mesa.tar.zst"))
            val failedStep = installMesaArchive(supervisor::launchProvisionCommand) {
                gpuMarker.writeText("v1\nmesa-${mesa.version}\nvulkan-icd-loader\nvulkan-tools\nlibdrm\nlibglvnd\nlibxml2\nzstd\nsystemd-libs\n${mesa.revision}\n")
            }
            if (failedStep != null) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                    fields = mapOf("target" to "gpu-provision", "detail" to "mesa archive step failed", "step" to failedStep.name),
                )
                return false
            }
            progress.done("gpu-files")
            StructuredLog.event(
                LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "ok", fields = mapOf("target" to "gpu-provision"),
            )
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                fields = mapOf("target" to "gpu-provision", "detail" to (e.message ?: "")),
            )
            return false
        }
    }

    private fun stageMesaArchive(staging: File) {
        val archive = openMesaAsset() ?: throw IOException("mesa asset missing")
        var partial: File? = null
        try {
            archive.use { input ->
                staging.parentFile?.mkdirs()
                val file = File.createTempFile(".gpu-mesa-", ".partial", staging.parentFile)
                partial = file
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = try { input.read(buffer) } catch (e: IOException) {
                            throw IOException("mesa asset missing", e)
                        }
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            Files.move(checkNotNull(partial).toPath(), staging.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { partial?.delete() }
    }

    /** Execute the fixed offline package command without signing agents. */
    private suspend fun runManagedPackageCommand(argv: List<String>, timeoutMs: Long): LaunchOutcome {
        if (argv.firstOrNull() == "/usr/bin/pacman") {
            // Fresh environments reach package installation before the final GUI/tool stage.
            // The repository preparer must already exist before its first invocation.
            val service = checkNotNull(readGuestBin("package-service")) { "Package service asset missing" }
            stageGuestExecutable(File(rootfsBase, "usr/local/bin/package-service"), service)
            val config = File(rootfsBase, "etc/spatialdesktop/appcenter-pacman.conf")
            val source = File(rootfsBase, "etc/spatialdesktop/appcenter-source").readText().trim()
            require(source.matches(Regex("file:///usr/local/share/spatialdesktop/appcenter/repos/[A-Za-z0-9][A-Za-z0-9._-]{0,79}/repo")))
            require(config.readText() == offlineRepositoryConfig(source)) { "Offline package configuration changed" }
            require(File(rootfsBase, "var/lib/pacman/sync/spatial.db").isFile) { "Offline package database missing" }
            for (path in listOf("/var/lib/pacman/sync/spatial.db", source.removePrefix("file://") + "/spatial.db")) {
                val prepared = supervisor.launchProvisionCommand(
                    listOf("/usr/local/bin/package-service", "--prepare-repository", path), timeoutMs,
                )
                if (!exitedOk(prepared)) return prepared
            }
        }
        val fixed = if (argv.firstOrNull() == "/usr/bin/pacman")
            listOf(argv.first(), "--config", "/etc/spatialdesktop/appcenter-pacman.conf") + argv.drop(1)
        else argv
        return supervisor.launchProvisionCommand(fixed, timeoutMs)
    }

    /** Initial preparation is a real offline ALPM transaction, once per rootfs selection. */
    suspend fun ensureInitialApplications(apps: com.zkwz.spatialstudio.rootfs.InitialApplications,
        progress: InitializationReporter = InitializationReporter.None,
        protection: EnvironmentPatchSource? = null): Boolean =
        withRootfsUse(writesPackages = true) {
            if (apps.isComplete(rootfsBase)) {
                for (step in listOf("session", "inspect", "repository", "keyring-init", "keyring-populate", "trust",
                    "gpu-inspect", "gpu-runtime", "gpu-files")) progress.skip(step)
                if (protection == null) progress.skip("applications") else {
                    progress.skip("protection-bootstrap")
                    for (target in apps.targets) {
                        progress.skip("install-${target.substringBefore(">=")}")
                        progress.skip("protect-${target.substringBefore(">=")}")
                    }
                }
                progress.begin("tools")
                val ready = ensureProvisionedWithLease()
                if (ready) progress.done("tools")
                return@withRootfsUse ready
            }
            progress.begin("session")
            // Do not change databases behind a live sidecar's in-memory ALPM handle.
            if (supervisor.guests.value.any { it.argv == packageServiceCommand() }) return@withRootfsUse false
            if (!supervisor.ensureProvisionSession()) return@withRootfsUse false
            progress.done("session")
            progress.begin("inspect")
            val missing = mutableListOf<String>()
            val targets = apps.targetsToPrepare(rootfsBase)
            for (target in targets) {
                val query = supervisor.launchProvisionCommand(listOf("/usr/bin/pacman", "-T", target), 30_000)
                val exit = (query as? LaunchOutcome.Completed)?.exit?.exitCode ?: return@withRootfsUse false
                when (exit) {
                    0 -> Unit // Preserve installed versions newer than the offline snapshot.
                    127 -> missing += target
                    else -> return@withRootfsUse false
                }
            }
            progress.done("inspect")
            if (missing.isNotEmpty() || !isGpuReady() || protection != null) {
                progress.begin("repository")
                apps.stage(rootfsBase, progress::bytes)
                progress.done("repository")
                progress.skip("keyring-init")
                progress.skip("keyring-populate")
                progress.begin("trust")
                if (!ensureProjectRepositoryLocked(apps.guestRepository)) return@withRootfsUse false
                progress.done("trust")
            } else {
                for (step in listOf("repository", "keyring-init", "keyring-populate", "trust")) progress.skip(step)
            }
            if (protection != null) {
                suspend fun protect(step: String): Boolean {
                    progress.begin(step)
                    if (!applyEnvironmentPatchWithLease(protection.directory, protection.sourceVersion,
                            protection.targetVersion, step)) return false
                    progress.done(step)
                    return true
                }
                if (!protect("protection-bootstrap")) return@withRootfsUse false
                for (target in apps.targets) {
                    val name = target.substringBefore(">=")
                    val installStep = "install-$name"
                    if (target in targets) {
                        progress.begin(installStep)
                        if (target in missing && !exitedOk(runManagedPackageCommand(listOf("/usr/bin/pacman", "-S",
                                "--needed", "--noconfirm", "--noprogressbar", target), 900_000))) return@withRootfsUse false
                        if (!exitedOk(supervisor.launchProvisionCommand(listOf("/usr/bin/pacman", "-T", target), 30_000)))
                            return@withRootfsUse false
                        apps.verifyTarget(rootfsBase, target)
                        progress.done(installStep)
                        if (!protect("protect-$name")) return@withRootfsUse false
                    } else {
                        progress.skip(installStep)
                        progress.skip("protect-$name")
                    }
                }
            } else if (missing.isNotEmpty()) {
                progress.begin("applications")
                val installed = runManagedPackageCommand(listOf("/usr/bin/pacman", "-S", "--needed",
                    "--noconfirm", "--noprogressbar") + missing, 900_000)
                if (!exitedOk(installed)) return@withRootfsUse false
                for (target in targets) {
                    if (!exitedOk(supervisor.launchProvisionCommand(listOf("/usr/bin/pacman", "-T", target), 30_000)))
                        return@withRootfsUse false
                }
                progress.done("applications")
            } else progress.skip("applications")
            progress.begin("gpu-inspect")
            val runtimeTargets = missingInitialRuntimePackages(GPU_RUNTIME_PACKAGES) { name ->
                supervisor.launchProvisionCommand(listOf("/usr/bin/pacman", "-T", name), 30_000)
            } ?: return@withRootfsUse false
            progress.done("gpu-inspect")
            if (!ensureGpuProvisionedLocked(runtimeTargets, progress)) return@withRootfsUse false
            // Complete the same shared launch preparation used by normal application opens.
            // Package/desktop presence alone does not create the managed GUI launchers.
            progress.begin("tools")
            if (!ensureProvisionedWithLease()) return@withRootfsUse false
            apps.complete(rootfsBase)
            progress.done("tools")
            true
        }

    /** Only APK-pinned public trust is imported. Download/staging is outside this write lease. */
    suspend fun ensureProjectRepository(guestPath: String): Boolean =
        withRootfsUse(writesPackages = true) { ensureProjectRepositoryLocked(guestPath) }

    internal suspend fun preparePackageServiceRepository(
        guestPath: String,
        beforeSourceChange: suspend () -> Boolean,
        startService: suspend () -> Boolean,
    ): Boolean = withRootfsUse(writesPackages = true) {
        ensureProjectRepositoryLocked(guestPath, beforeSourceChange) && startService()
    }

    private suspend fun ensureProjectRepositoryLocked(guestPath: String, beforeSourceChange: suspend () -> Boolean = { true }): Boolean {
        require(guestPath.matches(Regex("/usr/local/share/spatialdesktop/appcenter/repos/[A-Za-z0-9][A-Za-z0-9._-]{0,79}/repo")))
        val dir = File(rootfsBase, "etc/spatialdesktop"); dir.mkdirs()
        val source = File(dir, "appcenter-source")
        val previousSource = if (source.isFile) source.readText().trim() else null
        val url = "file://$guestPath\n"
        // The package-transaction owner can stop the idle sidecar before a switch.
        // Other callers cannot change the source while its old in-memory handle is live.
        if (source.isFile && source.readText() != url && !beforeSourceChange()) return false
        if (source.isFile && source.readText() != url &&
            supervisor.guests.value.any { it.argv == packageServiceCommand() }) return false
        ProjectDownloadCaches.retire(rootfsBase, guestPath.substringAfter("/repos/").substringBefore('/'))
        prepareUpgradeExclusions()
        val config = offlineRepositoryConfig(url.trim())
        File(dir, "appcenter-pacman.conf").writeText(config)
        val terminalConfig = File(rootfsBase, "etc/pacman.conf")
        if (!terminalConfig.exists()) terminalConfig.writeText(config)
        else if (previousSource != null && previousSource != url.trim()) {
            // Keep user IgnorePkg/IgnoreGroup/Include directives when our file source changes.
            var spatial = false
            val previous = terminalConfig.readText()
            val updated = previous.lineSequence().joinToString("\n") { line ->
                val text = line.substringBefore('#').trim()
                if (text.startsWith('[')) spatial = text == "[spatial]"
                if (spatial && text == "Server = $previousSource") line.replace(previousSource, url.trim()) else line
            }
            if (updated != previous) terminalConfig.writeText(updated)
        }
        if (terminalConfig.isFile) {
            val previous = terminalConfig.readText()
            val updated = previous.lineSequence().joinToString("\n") { line ->
                if (line.substringBefore('#').trim().matches(Regex("(?:LocalFile|RemoteFile)?SigLevel\\s*=.*")))
                    line.substringBefore('=') + "= Never" else line
            }
            if (updated != previous) terminalConfig.writeText(updated)
        }
        val tmp = File(dir,"appcenter-source.tmp");tmp.writeText(url)
        check(tmp.renameTo(source))
        return true
    }


    private fun offlineRepositoryConfig(source: String): String =
        "[options]\nInclude = /etc/pacman.d/spatialstudio-ignore.conf\nArchitecture = aarch64\nSigLevel = Never\nLocalFileSigLevel = Never\nRemoteFileSigLevel = Never\n[spatial]\nServer = $source\n"

    private fun prepareUpgradeExclusions() {
        val directory = File(rootfsBase, "etc/pacman.d")
        directory.mkdirs()
        val file = File(directory, "spatialstudio-ignore.conf")
        check(!java.nio.file.Files.isSymbolicLink(directory.toPath()) &&
            !java.nio.file.Files.isSymbolicLink(file.toPath())) { "Invalid package exclusion path" }
        if (file.createNewFile()) file.writeText("# SpatialStudio application-centre upgrade exclusions\n")
        check(file.isFile) { "Package exclusions unavailable" }
    }

    /** Apply the distribution policy on every session, including existing environments. */
    private fun configurePacman() {
        val file = File(rootfsBase, "etc/pacman.conf")
        if (!file.isFile) return
        check(!java.nio.file.Files.isSymbolicLink(file.toPath()))
        val original = file.readText()
        val directives = listOf("SigLevel", "LocalFileSigLevel", "RemoteFileSigLevel")
        val lines = original.lines().map { line ->
            val key = line.substringBefore('#').substringBefore('=').trim()
            if ('=' in line && key in directives) "$key = Never" else line
        }.toMutableList()
        val options = lines.indexOfFirst { it.substringBefore('#').trim() == "[options]" }
        if (options < 0) {
            lines.addAll(0, listOf("[options]") + directives.map { "$it = Never" })
            syncGlycinPair(rootfsBase, lines.subList(1, 1 + directives.size))
            maskGuestBootImageHook(rootfsBase)
        } else {
            val end = (options + 1 until lines.size).firstOrNull { lines[it].substringBefore('#').trim().startsWith('[') } ?: lines.size
            val section = lines.subList(options + 1, end)
            syncGlycinPair(rootfsBase, section)
            val declared = section.map { it.substringBefore('#').substringBefore('=').trim() }.toSet()
            if ("HookDir" !in declared) maskGuestBootImageHook(rootfsBase)
            // The download child still drops privileges and enters Landlock.
            // A second syscall filter masks the host's thread-registration trap.
            if ("DownloadUser" in declared && "DisableSandbox" !in declared && "DisableSandboxSyscalls" !in declared) {
                lines.add(options + 1, "DisableSandboxSyscalls")
            }
            lines.addAll(options + 1, directives.filter { it !in declared }.map { "$it = Never" })
        }
        val updated = lines.joinToString("\n")
        if (updated != original) {
            val temporary = File(file.path + ".spatialstudio-new")
            check(!java.nio.file.Files.isSymbolicLink(temporary.toPath()))
            temporary.writeText(updated)
            java.nio.file.Files.move(temporary.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }
    }

    /** Host-side writes only. App configs are owned by RootfsManager. */
    private fun stageHostFiles() {
        configurePacman()
        prepareApplicationDefaults(rootfsBase)
        val binDir = File(rootfsBase, "usr/local/bin")
        binDir.mkdirs()
        for (name in listOf("guest-shm-client", "guest-window-probe", "package-service")) {
            readGuestBin(name)?.let { bytes ->
                val bin = File(binDir, name)
                stageGuestExecutable(bin,bytes)
            }
        }
        refreshManagedWineLauncher()
        stageGuiCompat()
    }

    /** Ordinary provisioning and a newly verified patch install the same public entry. */
    private fun refreshManagedWineLauncher() {
        val root = rootfsBase.canonicalFile
        val wine = File(root, "usr/local/bin/spatial-wine")
        if (wine.isFile && wine.canonicalFile == wine && wineLauncherHeader(wine).startsWith(WINE_MANAGED_HEADER)) {
            readGuestBin("spatial-wine")?.let { stageGuestExecutable(wine, it) }
        }
    }

    /** Old Wine artifacts remain immutable; only their explicitly managed entry is refreshed by the APK. */
    fun managedWineLauncherAvailable(): Boolean {
        val wine = File(rootfsBase, "usr/local/bin/spatial-wine")
        return wine.isFile && !java.nio.file.Files.isSymbolicLink(wine.toPath()) &&
            wineLauncherHeader(wine).startsWith(WINE_MANAGED_HEADER + WINE_PREPARATION_HEADER)
    }

    private fun wineLauncherHeader(file: File): String = runCatching {
        file.inputStream().use { input -> input.readNBytes(160).toString(Charsets.UTF_8) }
    }.getOrDefault("")

    /** Keep the package's real sandbox helper. Legacy direct-exec shims are retired, never recreated. */
    private fun stageGuiCompat() {
        val compat = File(rootfsBase, "usr/local/lib/spatialstudio-gui-compat")
        val retired = retirePackageShim(rootfsBase, "usr/bin/bwrap", "bubblewrap", LEGACY_GLYCIN_BWRAP_SHIM, File(compat, "bwrap.real"))
        removeExactShim(File(compat, "bwrap"), LEGACY_GLYCIN_BWRAP_SHIM)
        removeExactShim(File(rootfsBase, "usr/local/bin/bwrap"), LEGACY_GLYCIN_BWRAP_SHIM)
        if (retired == ShimRetirement.PackageRepairRequired) {
            StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", fields = mapOf("target" to "gui-compat-retirement", "package" to "bubblewrap", "reason" to "installed-package-backup-mismatch"))
        }
        for (wrapper in GuestApplicationDefaults.guiWrappers) {
            val body = wrapper.officeModule?.let { officeWrapper(wrapper.program, it) } ?: guiWrapper(wrapper.program)
            stageAppWrapper(wrapper.name, wrapper.program, body)
        }
        val hook = retirePackageShim(rootfsBase, "usr/bin/mkinitcpio", "mkinitcpio", LEGACY_MKINITCPIO_STUB, File(compat, "mkinitcpio.real"), requireElf = false)
        if (hook == ShimRetirement.PackageRepairRequired) {
            StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", fields = mapOf("target" to "hook-retirement", "package" to "mkinitcpio", "reason" to "installed-package-backup-mismatch"))
        }
        ensureMachineId()
    }

    /** Only wrap packages that actually shipped a real binary. */
    private fun stageAppWrapper(name: String, guestBinary: String, body: String) {
        val real = guestProgramFile(rootfsBase, guestBinary)
        val wrapper = File(rootfsBase, "usr/local/bin/$name")
        if (real == null) {
            if (wrapper.isFile && wrapper.length() < 4096L) wrapper.delete()
            return
        }
        writeExec(wrapper, body)
    }

    private fun ensureMachineId() {
        val machineId = File(rootfsBase, "etc/machine-id")
        val current = runCatching { machineId.readText().trim() }.getOrDefault("")
        if (current.matches(Regex("[0-9a-f]{32}"))) return
        machineId.parentFile?.mkdirs()
        replaceText(
            machineId,
            java.util.UUID.randomUUID().toString().replace("-", "") + "\n",
        )
        machineId.setReadable(true, false)
        machineId.setWritable(false, false)
    }

    private fun writeExec(file: File, body: String) {
        file.parentFile?.mkdirs()
        replaceText(file, body)
        file.setExecutable(true, false)
        file.setReadable(true, false)
    }

    private fun replaceText(file: File, body: String) {
        if (file.exists()) {
            file.setWritable(true, false)
            file.delete()
        }
        file.writeText(body)
    }

    // Keep upstream oosplash startup and restart semantics; expose host access failures.
    private fun officeWrapper(binary: String, module: String): String = """
        |#!/usr/bin/env bash
        |set -u
        |export GDK_BACKEND="${'$'}{GDK_BACKEND:-wayland}"
        |export SAL_USE_VCLPLUGIN="${'$'}{SAL_USE_VCLPLUGIN:-gtk3}"
        |exec ${shellArgument(binary)} ${shellArgument("--$module")} "${'$'}@"
        |""".trimMargin()

    private fun guiWrapper(binary: String): String = """
        |#!/usr/bin/env bash
        |set -euo pipefail
        |export GDK_BACKEND="${'$'}{GDK_BACKEND:-wayland}"
        |exec ${shellArgument(binary)} "${'$'}@"
        |""".trimMargin()

    private fun shellArgument(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun exitedOk(outcome: LaunchOutcome): Boolean {
        val completed = outcome as? LaunchOutcome.Completed ?: return false
        return completed.exit.exitCode == 0 && completed.exit.signal == null
    }

    private fun failProvision(detail: String, outcome: LaunchOutcome) {
        state = ProvisionState.Failed(detail, retryable = true)
        // the pacman console output lives in the session log, not the JSONL:
        // include its tail so failures are diagnosable from the export alone
        val sessionTail = rootfsBase.parentFile?.parentFile
            ?.resolve("runtime/session-output/session-output.log")
            ?.takeIf { it.isFile }
            ?.runCatching { readSessionTail() }
            ?.getOrDefault("")
        StructuredLog.event(
            LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
            result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
            fields = mapOf(
                "target" to "provision",
                "detail" to "$detail: $outcome",
                "sessionTail" to (sessionTail ?: ""),
            ),
        )
    }

    // Keep the same last 1500 UTF-16 code units, including when a multibyte
    // UTF-8 character crosses an input chunk; never retain the whole log.
    private fun File.readSessionTail(): String = bufferedReader().use { reader ->
        val tail = CharArray(1500)
        var end = 0
        var wrapped = false
        while (true) {
            val n = reader.read(tail, end, tail.size - end)
            if (n < 0) break
            end += n
            if (end == tail.size) { end = 0; wrapped = true }
        }
        if (wrapped) String(tail, end, tail.size - end) + String(tail, 0, end) else String(tail, 0, end)
    }

    companion object {
        private const val WINE_MANAGED_HEADER = "#!/usr/bin/python3\n# SpatialStudio-managed Wine launcher v1\n"
        private const val WINE_PREPARATION_HEADER = "# SpatialStudio Wine preparation protocol v2\n"
        private val GPU_RUNTIME_PACKAGES = listOf(
            "vulkan-icd-loader", "vulkan-tools", "libdrm", "libglvnd",
            "libxml2", "zstd", "systemd-libs",
        )
        val MESA_BASELINE = MesaProvision("26.2.2", "gpu-rev-18-mesa-26.2.2-offline-install")
        private val MESA_INITIAL = MesaProvision("26.3.0", "gpu-rev-19-mesa-26.3.0-incremental")
        private val MESA_261215 = MesaProvision("26.3.2", "gpu-rev-20-mesa-26.3.2-incremental")
        val MESA_CURRENT = MesaProvision("26.3.3", "gpu-rev-21-mesa-26.3.3-incremental")

        // The initial archive remains active until the update transaction commits.
        fun mesaForPayload(version: String, revision: String): MesaProvision {
            val mesa = when (version) {
                MESA_INITIAL.version -> MESA_INITIAL
                MESA_261215.version -> MESA_261215
                MESA_CURRENT.version -> MESA_CURRENT
                else -> error("Unsupported Mesa payload: $version")
            }
            check(mesa.revision == revision) { "Mesa revision does not match payload" }
            return mesa
        }

        private val LEGACY_GLYCIN_BWRAP_SHIM = """
            |#!/usr/bin/env bash
            |# SRT cannot unshare. Skip bubblewrap flags and exec the loader.
            |set -euo pipefail
            |args=("${'$'}@")
            |n=${'$'}{#args[@]}
            |i=0
            |cmd_idx=-1
            |declare -a setenvs=()
            |while (( i < n )); do
            |    a="${'$'}{args[i]}"
            |    case "${'$'}a" in
            |        --)
            |            cmd_idx=${'$'}((i + 1))
            |            break
            |            ;;
            |        --setenv)
            |            setenvs+=("${'$'}{args[i+1]}=${'$'}{args[i+2]}")
            |            i=${'$'}((i + 3))
            |            continue
            |            ;;
            |    esac
            |    if [[ "${'$'}a" == /* && -f "${'$'}a" && -x "${'$'}a" ]]; then
            |        case "${'$'}a" in
            |            /usr/lib/glycin-loaders/*|/usr/bin/true)
            |                cmd_idx=${'$'}i
            |                break
            |                ;;
            |        esac
            |    fi
            |    i=${'$'}((i + 1))
            |done
            |if (( cmd_idx < 0 || cmd_idx >= n )); then
            |    echo "SpatialStudio bwrap shim: no glycin loader in argv" >&2
            |    exit 126
            |fi
            |for kv in "${'$'}{setenvs[@]}"; do
            |    export "${'$'}kv"
            |done
            |exec "${'$'}{args[@]:cmd_idx}"
            |""".trimMargin()

        private val LEGACY_MKINITCPIO_STUB = """
            |#!/usr/bin/env bash
            |echo "SpatialStudio: mkinitcpio skipped in SRT" >&2
            |exit 0
            |""".trimMargin()
    }
}

/** SRT uses the Android kernel. Mask only ALPM's boot image build, not mkinitcpio itself. */
internal fun maskGuestBootImageHook(root: File) {
    val etc = root.toPath().resolve("etc")
    val pacman = etc.resolve("pacman.d")
    if (!Files.isDirectory(etc, NOFOLLOW_LINKS) || !Files.isDirectory(pacman, NOFOLLOW_LINKS)) return
    val hooks = pacman.resolve("hooks")
    if (Files.notExists(hooks, NOFOLLOW_LINKS)) Files.createDirectory(hooks)
    if (!Files.isDirectory(hooks, NOFOLLOW_LINKS)) return
    val hook = hooks.resolve("90-mkinitcpio-install.hook")
    if (Files.notExists(hook, NOFOLLOW_LINKS)) Files.createSymbolicLink(hook, File("/dev/null").toPath())
}

/** Keep this reversible rule separate from the append-only installed application exclusions. */
internal fun syncGlycinPair(root: File, options: MutableList<String>) {
    // pacman-conf splits the whole value on whitespace, including any trailing '# ...'.
    val marker = "# SpatialStudio: glycin 2.1.5"
    val rule = "IgnorePkg = gdk-pixbuf2"
    val managed = listOf("2.1.5-8", "2.1.5-6").any { version ->
        val files = File(root, "var/lib/pacman/local/glycin-$version/files")
        files.isFile && files.useLines { entries ->
            entries.any { it == "usr/libexec/spatialstudio-image/glycin-host-proxy" }
        }
    }
    val index = options.indexOf(marker)
    if (managed) {
        if (index < 0) options.addAll(0, listOf(marker, rule))
    } else if (index >= 0 && options.getOrNull(index + 1) == rule) {
        options.subList(index, index + 2).clear()
    }
}
