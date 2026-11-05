package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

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
    private val readTestClient: (name: String) -> ByteArray?,
    private val readGpuProbe: (name: String) -> ByteArray?,
    private val readMesaAsset: () -> ByteArray?,
    private val prepareApplicationDefaults: (File) -> Unit = {},
    private val environmentUpdatesAllowed: () -> Boolean = { true },
) {

    private suspend fun withRootfsUse(writesPackages: Boolean = false, action: suspend () -> Boolean): Boolean {
        val lease = supervisor.tryAcquireProvisionUse(writesPackages) ?: return false
        return lease.use { action() }
    }

    suspend fun applyEnvironmentPatch(source: File, from: String, target: String, step: String, beforeWrite: () -> Unit = {}): Boolean {
        val lease = supervisor.tryAcquireProvisionUse(writesPackages = true)
        if (lease == null) {
            StructuredLog.event(LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ENVIRONMENT_PATCH_STEP,
                result = "error", fields = mapOf("patch_id" to target, "step_id" to step,
                    "phase" to "admission", "reason" to "maintenance_busy"))
            return false
        }
        return lease.use { applyEnvironmentPatchWithLease(source, from, target, step, beforeWrite) }
    }

    private suspend fun applyEnvironmentPatchWithLease(source: File, from: String, target: String, step: String,
        beforeWrite: () -> Unit = {}): Boolean {
        var phase = "admission"
        fun report(result: String, reason: String = "") = StructuredLog.event(
            if (result == "error") LogLevel.ERROR else LogLevel.INFO, Component.RUNTIME_SUPERVISOR,
            Events.ENVIRONMENT_PATCH_STEP, result = result,
            fields = mapOf("patch_id" to target, "step_id" to step, "phase" to phase, "reason" to reason))
        return run {
            try {
                report("ok")
                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(from)
                com.zkwz.spatialstudio.rootfs.EnvironmentVersion.parse(target)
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
                val destination = File(runtime, "environment-patches/$target")
                if (!destination.exists()) check(source.copyRecursively(destination, overwrite = false))
                report("ok")
                for (script in listOf("apply.sh", "verify.sh")) {
                    phase = script.removeSuffix(".sh")
                    report("begin")
                    check(File(destination, script).isFile)
                    val result = supervisor.launchProvisionCommand(listOf("/usr/bin/bash",
                        "/run/spatialdesktop/environment-patches/$target/$script", from, target, step), 300_000)
                    if (!exitedOk(result)) { report("error", "command_not_completed_successfully"); return@run false }
                    report("ok")
                }
                true
            } catch (cancelled: CancellationException) { report("error", "cancelled"); throw cancelled
            } catch (failure: Exception) { report("error", failure.javaClass.simpleName); throw failure }
        }
    }

    private val inFlight = AtomicBoolean(false)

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
    suspend fun ensureProvisioned(): Boolean = withRootfsUse { ensureProvisionedWithLease() }

    private suspend fun ensureProvisionedWithLease(): Boolean {
        if (!inFlight.compareAndSet(false, true)) {
            return File(rootfsBase, "usr/bin/foot").isFile || marker.isFile
        }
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
        } finally {
            inFlight.set(false)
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
                val bytes = readGpuProbe(name)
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

    fun isGpuReady(): Boolean = gpuMarker.isFile && gpuMarker.readText().contains(GPU_PROVISION_REV)

    /**
     * Phase 4 GPU provision: vulkan loader/glvnd runtime packages + the
     * private Mesa 26.2.2 prefix at /opt/spatial-gpu (glvnd vendor JSON +
     * Vulkan ICD JSON dispatch; no LD_LIBRARY_PATH, no system mesa replace).
     * Idempotent via the gpu-provision-v1 marker (content includes the Mesa
     * artifact revision: a new driver build re-provisions automatically).
     * Requires a running session
     * (pacman + tar run in-guest); the Mesa asset itself is staged host-side.
     */
    suspend fun ensureGpuProvisioned(): Boolean = withRootfsUse(writesPackages = true) { ensureGpuProvisionedLocked() }

    private suspend fun ensureGpuProvisionedLocked(runtimeTargets: List<String> = GPU_RUNTIME_PACKAGES,
        progress: InitializationReporter = InitializationReporter.None): Boolean {
        if (gpuMarker.isFile && gpuMarker.readText().contains(GPU_PROVISION_REV)) {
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
            if (!ensureKeyring()) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                    fields = mapOf("target" to "gpu-provision", "detail" to "pacman-key init failed"),
                )
                return false
            }
            // Install only missing runtime dependencies from the staged offline database.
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
            val tar = readMesaAsset()
            if (tar == null) {
                StructuredLog.event(
                    LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                    result = "error", errorCode = ErrorCode.GPU_PROBE_FAILED,
                    fields = mapOf("target" to "gpu-provision", "detail" to "mesa asset missing"),
                )
                return false
            }
            val staging = File(rootfsBase, "opt/.gpu-mesa.tar.zst")
            staging.parentFile?.mkdirs()
            staging.writeBytes(tar)
            val failedStep = installMesaArchive(supervisor::launchProvisionCommand) {
                gpuMarker.writeText("v1\nmesa-26.2.2\nvulkan-icd-loader\nvulkan-tools\nlibdrm\nlibglvnd\nlibxml2\nzstd\nsystemd-libs\n$GPU_PROVISION_REV\n")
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

    /**
     * Official Arch Linux ARM tarball ships `archlinuxarm-keyring` files but
     * no `/etc/pacman.d/gnupg`. A mere gnupg directory is not enough — uid 1000
     * `pacman` can leave an empty dir that would skip init.
     */
    private fun keyringPopulated(): Boolean {
        val dir = File(rootfsBase, "etc/pacman.d/gnupg")
        return File(dir, "pubring.kbx").isFile || File(dir, "pubring.gpg").isFile
    }

    /** Reuse only our tracked package-service agent, after an actual no-autostart health check.
     * Unknown agents fail closed through gpg-agent's command mode. All commands remain
     * inside the caller's package-write lease and the supervisor's protected guest tree.
     */
    private suspend fun runManagedPackageCommand(argv: List<String>, timeoutMs: Long): LaunchOutcome {
        prepareOfflineKeyring()
        if (argv.firstOrNull() == "/usr/bin/pacman") {
            val config = File(rootfsBase, "etc/spatialdesktop/appcenter-pacman.conf")
            val source = File(rootfsBase, "etc/spatialdesktop/appcenter-source").readText().trim()
            require(source.matches(Regex("file:///usr/local/share/spatialdesktop/appcenter/repos/[A-Za-z0-9][A-Za-z0-9._-]{0,79}/repo")))
            require(config.readText() == offlineRepositoryConfig(source)) { "Offline package configuration changed" }
            require(File(rootfsBase, "var/lib/pacman/sync/spatial.db").isFile) { "Offline package database missing" }
        }
        val fixed = if (argv.firstOrNull() == "/usr/bin/pacman")
            listOf(argv.first(), "--config", "/etc/spatialdesktop/appcenter-pacman.conf") + argv.drop(1)
        else argv
        if (supervisor.guests.value.any { it.argv == packageServiceCommand() }) {
            val ready = supervisor.launchProvisionCommand(
                listOf("/usr/bin/gpg-connect-agent", "--no-autostart", "--homedir",
                    "/etc/pacman.d/gnupg", "NOP", "/bye"), timeoutMs = 15_000,
            )
            if (!exitedOk(ready)) return ready
            return supervisor.launchProvisionCommand(fixed, timeoutMs)
        }
        return supervisor.launchProvisionCommand(
            listOf("/usr/bin/gpg-agent", "--homedir", "/etc/pacman.d/gnupg", "--daemon") + fixed,
            timeoutMs,
        )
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
                if (!ensureKeyring(progress)) return@withRootfsUse false
                progress.begin("trust")
                if (!ensureProjectRepositoryLocked(apps.guestRepository, apps.key(), apps.fingerprint)) return@withRootfsUse false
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
    suspend fun ensureProjectRepository(guestPath: String, publicKey: ByteArray, fingerprint: String): Boolean =
        withRootfsUse(writesPackages = true) { ensureProjectRepositoryLocked(guestPath, publicKey, fingerprint) }

    private suspend fun ensureProjectRepositoryLocked(guestPath: String, publicKey: ByteArray, fingerprint: String): Boolean {
        require(guestPath.matches(Regex("/usr/local/share/spatialdesktop/appcenter/repos/[A-Za-z0-9][A-Za-z0-9._-]{0,79}/repo")))
        require(fingerprint.matches(Regex("[A-F0-9]{40}")))
        val dir = File(rootfsBase, "etc/spatialdesktop"); dir.mkdirs()
        val source = File(dir, "appcenter-source")
        val previousSource = if (source.isFile) source.readText().trim() else null
        val url = "file://$guestPath\n"
        // A new signed release may switch after app/session restart. Never leave a live
        // native sidecar using its old in-memory repository while changing the source.
        if (source.isFile && source.readText() != url &&
            supervisor.guests.value.any { it.argv == packageServiceCommand() }) return false
        ProjectDownloadCaches.retire(rootfsBase, guestPath.substringAfter("/repos/").substringBefore('/'))
        val marker = File(dir, "appcenter-trust")
        if (!marker.isFile || marker.readText() != fingerprint) {
            File(dir, "appcenter-publisher.asc").writeBytes(publicKey)
            val added = runManagedPackageCommand(listOf(
                "/usr/bin/pacman-key", "--add", "/etc/spatialdesktop/appcenter-publisher.asc"), timeoutMs=180_000)
            if (!exitedOk(added)) return false
            val signed = runManagedPackageCommand(listOf(
                "/usr/bin/pacman-key", "--lsign-key", fingerprint), timeoutMs=180_000)
            if (!exitedOk(signed)) return false
            marker.writeText(fingerprint)
        }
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
        val tmp = File(dir,"appcenter-source.tmp");tmp.writeText(url)
        check(tmp.renameTo(source))
        return true
    }


    /** Initializes a missing keyring locally, without upgrading or changing foot state. */
    private suspend fun ensureKeyring(progress: InitializationReporter = InitializationReporter.None): Boolean {
        prepareOfflineKeyring()
        if (keyringPopulated()) {
            progress.skip("keyring-init")
            progress.skip("keyring-populate")
            return true
        }
        progress.begin("keyring-init")
        val keyringDir = File(rootfsBase, "etc/pacman.d/gnupg")
        if (!keyringDir.isDirectory && !keyringDir.mkdirs()) return false
        val init = runManagedPackageCommand(
            argv = listOf("/usr/bin/pacman-key", "--init"),
            timeoutMs = 180_000,
        )
        if (!exitedOk(init)) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                fields = mapOf("target" to "pacman-key", "detail" to "init failed: $init"),
            )
            return false
        }
        progress.done("keyring-init")
        progress.begin("keyring-populate")
        val populate = runManagedPackageCommand(
            argv = listOf("/usr/bin/pacman-key", "--populate", "archlinuxarm"),
            timeoutMs = 180_000,
        )
        if (!exitedOk(populate)) {
            StructuredLog.event(
                LogLevel.ERROR, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.GUEST_CMD_LAUNCH_FAILED,
                fields = mapOf("target" to "pacman-key", "detail" to "populate failed: $populate"),
            )
            return false
        }
        progress.done("keyring-populate")
        StructuredLog.event(
            LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
            result = "ok",
            fields = mapOf("target" to "pacman-key"),
        )
        return true
    }

    private fun offlineRepositoryConfig(source: String): String =
        "[options]\nInclude = /etc/pacman.d/spatialstudio-ignore.conf\nArchitecture = aarch64\nSigLevel = Required\n[spatial]\nServer = $source\n"

    private fun prepareUpgradeExclusions() {
        val directory = File(rootfsBase, "etc/pacman.d")
        directory.mkdirs()
        val file = File(directory, "spatialstudio-ignore.conf")
        check(!java.nio.file.Files.isSymbolicLink(directory.toPath()) &&
            !java.nio.file.Files.isSymbolicLink(file.toPath())) { "Invalid package exclusion path" }
        if (file.createNewFile()) file.writeText("# SpatialStudio application-centre upgrade exclusions\n")
        check(file.isFile) { "Package exclusions unavailable" }
    }

    /** Package signing keys must be bundled; missing keys fail without contacting a keyserver. */
    private fun prepareOfflineKeyring() {
        val directory = File(rootfsBase, "etc/pacman.d/gnupg")
        directory.mkdirs()
        val config = File(directory, "gpg.conf")
        check(!java.nio.file.Files.isSymbolicLink(directory.toPath()) &&
            !java.nio.file.Files.isSymbolicLink(config.toPath())) { "Invalid package keyring path" }
        val policy = "\n# SpatialStudio offline package verification\nno-auto-key-retrieve\nauto-key-locate clear\ndisable-dirmngr\n"
        val current = if (config.isFile) config.readText() else ""
        if (!current.endsWith(policy)) config.appendText(policy)
    }

    /**
     * Initializes the pacman keyring (local, seconds). Used by PackageService
     * before the first signed transaction; never upgrades packages and never
     * blocks opening a terminal.
     */
    suspend fun ensureKeyringReady(): Boolean = withRootfsUse(writesPackages = true) { ensureKeyringReadyWithLease() }

    private suspend fun ensureKeyringReadyWithLease(): Boolean {
        val sessionUp = supervisor.state.value == SessionState.RUNNING || supervisor.startSession()
        if (!sessionUp) return false
        return ensureKeyring()
    }

    /** Host-side writes only. App configs are owned by RootfsManager. */
    private fun stageHostFiles() {
        prepareApplicationDefaults(rootfsBase)
        val binDir = File(rootfsBase, "usr/local/bin")
        binDir.mkdirs()
        for (name in listOf("guest-shm-client", "guest-window-probe", "package-service", "guest-render-demo")) {
            readTestClient(name)?.let { bytes ->
                val bin = File(binDir, name)
                stageGuestExecutable(bin,bytes)
            }
        }
        stageGuiCompat()
    }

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
        stageAppWrapper("mousepad", "/usr/bin/mousepad")
        stageAppWrapper("thunar", "/usr/bin/thunar")
        stageAppWrapper("gimp", "/usr/bin/gimp")
        for (name in listOf("lowriter", "localc", "loimpress")) {
            stageAppWrapper(name, "/usr/bin/libreoffice", libreOfficeWrapper)
        }
        val hook = retirePackageShim(rootfsBase, "usr/bin/mkinitcpio", "mkinitcpio", LEGACY_MKINITCPIO_STUB, File(compat, "mkinitcpio.real"), requireElf = false)
        if (hook == ShimRetirement.PackageRepairRequired) {
            StructuredLog.event(LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.ROOTFS_STATE,
                result = "error", fields = mapOf("target" to "hook-retirement", "package" to "mkinitcpio", "reason" to "installed-package-backup-mismatch"))
        }
        ensureMachineId()
    }

    /** Only wrap packages that actually shipped a real binary. */
    private fun stageAppWrapper(name: String, guestBinary: String, body: String = guiWrapper(guestBinary)) {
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
    private val libreOfficeWrapper: String get() = """
        |#!/usr/bin/env bash
        |set -u
        |export GDK_BACKEND="${'$'}{GDK_BACKEND:-wayland}"
        |export SAL_USE_VCLPLUGIN="${'$'}{SAL_USE_VCLPLUGIN:-gtk3}"
        |case "${'$'}{0##*/}" in
        |    lowriter) set -- --writer "${'$'}@" ;;
        |    localc) set -- --calc "${'$'}@" ;;
        |    loimpress) set -- --impress "${'$'}@" ;;
        |esac
        |exec /usr/bin/libreoffice "${'$'}@"
        |""".trimMargin()

    private fun guiWrapper(binary: String): String = """
        |#!/usr/bin/env bash
        |set -euo pipefail
        |export GDK_BACKEND="${'$'}{GDK_BACKEND:-wayland}"
        |exec $binary "${'$'}@"
        |""".trimMargin()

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
            ?.runCatching { readText().takeLast(1500) }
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

    companion object {
        /** Bump when the Mesa artifact or provision recipe changes: forces guest re-provision. */
        private val GPU_RUNTIME_PACKAGES = listOf(
            "vulkan-icd-loader", "vulkan-tools", "libdrm", "libglvnd",
            "libxml2", "zstd", "systemd-libs",
        )
        private const val GPU_PROVISION_REV = "gpu-rev-18-mesa-26.2.2-offline-install"

        private val LEGACY_GLYCIN_BWRAP_SHIM = """
            |#!/usr/bin/env bash
            |# PRoot cannot unshare. Skip bubblewrap flags and exec the loader.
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
            |echo "SpatialStudio: mkinitcpio skipped in PRoot" >&2
            |exit 0
            |""".trimMargin()
    }
}
