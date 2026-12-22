package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.GuestAccount
import com.zkwz.spatialstudio.runtime.api.GuestApplicationDefaults
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns rootfs install state, sequential install/reinstall, post-extract
 * provisioning and interrupted-install reporting. Pure JVM (all android.* seams injected)
 * so every transition is unit-testable with a fake extractor.
 */
class RootfsManager internal constructor(
    private val paths: RootfsPaths,
    private val extractor: RootfsExtractor,
    private val guestInitSource: File,
    private val openAsset: () -> Int,
    private val assetStartOffset: () -> Long,
    private val closeAssetFd: (Int) -> Unit,
    private val availableBytes: () -> Long,
    private val ioDispatcher: CoroutineDispatcher,
    private val moveDir: (File, File) -> Unit = ::defaultMoveDir,
    private val openOverlayAsset: () -> Int = { -1 },
    private val overlayAssetStartOffset: () -> Long = { 0L },
    private val overlayBytes: () -> Long = { 0L },
    private val prepareSharedFonts: (File) -> Unit = {},
    private val prepareDesktopIntegration: (File) -> Unit = {},
    private val prepareOverlay: (InitializationReporter) -> Unit = {},
    private val managedUpdatesAllowed: (File) -> Boolean = { true },
    private val initializeBaseline: (File) -> Unit = {},
    private val deferEnvironment: Boolean = false,
) {
    companion object {
        // Guest-base installs Arch sudo via base-devel. The Android extractor
        // strips privileged bits, so take the Guest mode from the installed mtree.
        fun managedRootFiles(root: File): Map<String, Boolean> {
            val local = File(root, "var/lib/pacman/local")
            val packageName = Regex("sudo-[0-9][^-]*-[^-]+")
            val pkg = local.listFiles()?.firstOrNull { packageName.matches(it.name) }
                ?: return emptyMap()
            return try {
                File(pkg, "mtree").inputStream().buffered().use { input ->
                    java.util.zip.GZIPInputStream(input).bufferedReader().useLines { lines ->
                        buildMap {
                            for (line in lines) {
                                val path = line.substringBefore(' ').removePrefix("./")
                                when (path) {
                                    "usr/bin/sudo" -> put(path, "mode=4755" in line.split(' '))
                                    "etc/sudo.conf", "etc/sudoers", "usr/lib/sudo/sudoers.so" -> put(path, false)
                                }
                            }
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                logIdentityWarn("sudo mtree", e)
                emptyMap()
            }
        }

        private fun logIdentityWarn(what: String, e: Throwable) {
            StructuredLog.event(
                LogLevel.WARN, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "warn",
                fields = mapOf("detail" to "identity_defaults_failed($what): ${e.message}"),
            )
        }

        const val STATE_SCHEMA_VERSION = 1
        const val SPACE_MARGIN_BYTES = 256L * 1024L * 1024L
        /** Extra headroom when the guest-base overlay (gcc/base-devel) is present. */
        const val OVERLAY_MARGIN_BYTES = 512L * 1024L * 1024L
        private const val ELF_MAGIC_LE = 0x464C457F  // "\x7fELF"
        private const val EM_AARCH64 = 0xB7
        private const val OVERLAY_SUPERSEDED_LOCAL_DB =
            "usr/local/share/spatialdesktop/guest-base-superseded-local-db-v1"
        private val SAFE_LOCAL_DB_ENTRY = Regex("[A-Za-z0-9@._+:-]+")
        private val SAFE_SYNC_DB_BASENAME = Regex("[A-Za-z0-9@._+-]+")
        private val SYNC_DB_SUFFIXES = arrayOf(".db", ".db.sig", ".db.part", ".db.sig.part")
        // GIMP_3_2_6/etc/sessionrc. Only this pristine upstream configuration is adopted.
        private const val GIMP_FACTORY_SESSION_SHA256 =
            "97fcaa1cdac0ef83feee4b4b1e8940e5c58a657d7c227c1e72acf056a652ff26"
        private const val GIMP_FACTORY_CONFIG_SHA256 =
            "e199a8c38fa877e6a0bea9e46d61ac8032740c287d7bbfc7cd8ea2bb7d217232"

        private val FOOT_INI_BODY =
            "# SpatialStudio-managed\n" +
                "[main]\n" +
                "font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14\n" +
                "dpi-aware=no\n" +
                "initial-window-size-pixels=${GuestApplicationDefaults.footInitialWindowSize}\n" +
                "pad=8x8\n" +
                "[scrollback]\n" +
                "lines=10000\n" +
                "multiplier=3.0\n" +
                "[mouse]\n" +
                "hide-when-typing=yes\n" +
                "[key-bindings]\n" +
                "clipboard-copy=Control+Shift+c XF86Copy\n" +
                "clipboard-paste=Control+v Control+Shift+v XF86Paste\n"
        private const val LEGACY_FOOT_INI_BODY =
            "[main]\n" +
                "font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14\n" +
                "dpi-aware=no\n"

        private const val MPV_HEADER = "# SpatialStudio-managed\n" +
            "# Guest has no VAAPI, v4l2 decoder, or MediaCodec; hwdec=no records that fact.\n"
        private val MPV_CONF_BODY = MPV_HEADER + GuestApplicationDefaults.mpvOptions.joinToString("\n", postfix = "\n")
        private const val LEGACY_MPV_CONF = MPV_HEADER +
            "vo=gpu-next\ngpu-api=vulkan\ngpu-context=waylandvk\nprofile=fast\nao=pulse\nhwdec=no\n"


        /** Composition root builds instances; no static singleton is kept. */
        fun create(
            paths: RootfsPaths,
            extractor: RootfsExtractor,
            guestInitSource: File,
            openAsset: () -> Int,
            assetStartOffset: () -> Long,
            closeAssetFd: (Int) -> Unit,
            availableBytes: () -> Long,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            moveDir: (File, File) -> Unit = ::defaultMoveDir,
            openOverlayAsset: () -> Int = { -1 },
            overlayAssetStartOffset: () -> Long = { 0L },
            overlayBytes: () -> Long = { 0L },
            prepareSharedFonts: (File) -> Unit = {},
            prepareDesktopIntegration: (File) -> Unit = {},
            prepareOverlay: (InitializationReporter) -> Unit = {},
            managedUpdatesAllowed: (File) -> Boolean = { true },
            initializeBaseline: (File) -> Unit = {},
            deferEnvironment: Boolean = false,
        ): RootfsManager {
            paths.ensureDirs()
            return RootfsManager(
                paths, extractor, guestInitSource, openAsset, assetStartOffset,
                closeAssetFd, availableBytes, ioDispatcher, moveDir,
                openOverlayAsset, overlayAssetStartOffset, overlayBytes, prepareSharedFonts, prepareDesktopIntegration, prepareOverlay, managedUpdatesAllowed, initializeBaseline, deferEnvironment,
            )
        }

        /**
         * Deletes stale ALPM sync databases under `var/lib/pacman/sync`.
         * The local database is never touched. Only regular files that live
         * directly in that directory and whose basename uses a known suffix
         * are removed; the path is reconstructed from the basename.
         */
        fun wipeStaleSyncDatabases(root: File): Int {
            val sync = File(root, "var/lib/pacman/sync")
            if (!sync.isDirectory) return 0
            val names = sync.list() ?: return 0
            var wiped = 0
            for (name in names) {
                if (!SAFE_SYNC_DB_BASENAME.matches(name)) continue
                if (SYNC_DB_SUFFIXES.none { name.endsWith(it) }) continue
                val file = File(sync, name)
                val path = file.toPath()
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue
                Files.deleteIfExists(path)
                wiped++
            }
            return wiped
        }
    }

    private val snapshotFlow = MutableStateFlow(
        RootfsSnapshot(state = currentState(), version = installedVersion(), progress = null, lastError = null)
    )
    val snapshot: StateFlow<RootfsSnapshot> = snapshotFlow.asStateFlow()


    private val cancelFlag = AtomicBoolean(false)
    private val installMutex = Mutex()
    private val access = RootfsAccess()

    /** Keep this lease for the entire period in which a process or host operation uses the tree. */
    fun tryAcquireUse(): AutoCloseable? = access.tryUse()

    private val stateJson: JSONObject
        get() = try {
            if (paths.stateFile.isFile) JSONObject(paths.stateFile.readText()) else JSONObject()
        } catch (e: Exception) {
            JSONObject()
        }

    fun currentState(): RootfsState {
        val persisted = stateJson.optString("state", RootfsState.ABSENT.name)
        val version = stateJson.optString("rootfsVersion", "")
        return when {
            persisted == RootfsState.READY.name &&
                version.isNotEmpty() &&
                paths.rootfsDir(version).isDirectory -> RootfsState.READY
            persisted == RootfsState.INSTALLING.name -> RootfsState.INSTALLING
            persisted == RootfsState.FAILED.name -> RootfsState.FAILED
            else -> RootfsState.ABSENT
        }
    }

    fun installedVersion(): String = stateJson.optString("rootfsVersion", "")

    @Volatile private var pendingAccount: NewGuestAccount? = null
    fun prepareNewAccount(account: NewGuestAccount) { pendingAccount = account }
    fun currentAccount(): GuestAccount? = liveRootfsDir()?.let(GuestAccount::read)
    fun homeDirectory(root: File): File = checkNotNull(GuestAccount.read(root)) { "Ordinary user missing" }.hostHome(root, paths.home)
    fun homeDirectory(account: GuestAccount? = currentAccount()): File? = liveRootfsDir()?.let { root -> account?.hostHome(root, paths.home) }

    /** Live rootfs tree, or null if none is READY. */
    fun liveRootfsDir(): File? {
        val version = installedVersion()
        if (version.isEmpty()) return null
        return paths.rootfsDir(version).takeIf { it.isDirectory }
    }

    /** Cancel an in-flight install (no-op otherwise). */
    fun cancelInstall() {
        cancelFlag.set(true)
    }

    fun onStartupRecovery() {
        checkNotNull(access.tryExclusive()) { "rootfs is in use during startup recovery" }.use {
            recoverExclusive()
        }
    }

    private fun recoverExclusive() {
        val wasInstalling = currentState() == RootfsState.INSTALLING
        if (wasInstalling) {
            deleteTreeForced(paths.staging)
        }

        if (wasInstalling) {
            setState(RootfsState.FAILED, "")
            snapshotFlow.value = snapshotFlow.value.copy(lastError = "Installation interrupted; manual action required")
        }
    }

    /**
     * Install (or reinstall) the rootfs from the packaged zstd asset.
     * Blocking work runs on [ioDispatcher]; cancel via [cancelInstall].
     */
    suspend fun install(manifest: RootfsManifest, force: Boolean = false, progress: InitializationReporter = InitializationReporter.None): InstallOutcome {
        val lease = access.tryExclusive() ?: return InstallOutcome(
            ok = false, errorCode = ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, canceled = false,
            detail = "rootfs in use or maintenance in progress",
        )
        return lease.use {
            installMutex.withLock {
                withContext(ioDispatcher) {
                    installLocked(manifest, force, progress)
                }
            }
        }
    }

    private fun installLocked(manifest: RootfsManifest, force: Boolean, progress: InitializationReporter): InstallOutcome {
        if (currentState() == RootfsState.INSTALLING) {
            // Persisted stale INSTALLING (crash before recovery ran): never
            // start a second install over it.
            return InstallOutcome(
                ok = false,
                errorCode = ErrorCode.ROOTFS_INSTALL_IN_PROGRESS,
                canceled = false,
                detail = "install in progress (stale INSTALLING state)",
            )
        }
        if (!force && currentState() == RootfsState.READY && installedVersion() == manifest.rootfsVersion) {
            return InstallOutcome(ok = true, errorCode = null, canceled = false, detail = "already installed")
        }

        val overlayNeed = if (deferEnvironment) 0L else overlayBytes().coerceAtLeast(0L).let { if (it > 0) it + OVERLAY_MARGIN_BYTES else 0L }
        val need = manifest.totalBytes + SPACE_MARGIN_BYTES + overlayNeed
        val free = availableBytes()
        if (free >= 0 && free < need) {
            StructuredLog.event(
                LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "error", errorCode = ErrorCode.ROOTFS_SPACE_INSUFFICIENT,
                fields = mapOf("state" to RootfsState.ABSENT.name, "detail" to "free=$free need=$need"),
            )
            return InstallOutcome(
                ok = false, errorCode = ErrorCode.ROOTFS_SPACE_INSUFFICIENT, canceled = false,
                detail = "free=$free need=$need",
            )
        }

        cancelFlag.set(false)
        setState(RootfsState.INSTALLING, manifest.rootfsVersion)
        snapshotFlow.value = snapshotFlow.value.copy(progress = RootfsInstallProgress(0, manifest.totalBytes, 0f, ""))

        val outcome = try {
            StructuredLog.span(Component.ROOTFS_MANAGER, Events.ROOTFS_INSTALL, fields = mapOf("version" to manifest.rootfsVersion)) {
                runInstallBlocking(manifest, progress)
            }
        } catch (t: Throwable) {
            InstallOutcome(
                ok = false,
                errorCode = ErrorCode.ROOTFS_INSTALL_FAILED,
                canceled = cancelFlag.get(),
                detail = (t.message ?: t.javaClass.simpleName),
            )
        } finally {
            snapshotFlow.value = snapshotFlow.value.copy(progress = null)
        }

        if (outcome.ok) {
            setState(RootfsState.READY, manifest.rootfsVersion)
            StructuredLog.event(
                LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "ok", fields = mapOf("state" to RootfsState.READY.name, "version" to manifest.rootfsVersion),
            )
        } else if (!outcome.canceled) {
            setState(RootfsState.FAILED, "")
            snapshotFlow.value = snapshotFlow.value.copy(lastError = outcome.detail)
            StructuredLog.event(
                LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                result = "error", errorCode = outcome.errorCode,
                fields = mapOf("state" to RootfsState.FAILED.name, "detail" to (outcome.detail ?: "")),
            )
        } else {
            setState(RootfsState.ABSENT, "")
        }
        return outcome
    }


    private fun runInstallBlocking(manifest: RootfsManifest, progress: InitializationReporter): InstallOutcome {
        progress.image(0, manifest.totalBytes)
        // fresh staging (forced: previous attempts may leave 0555 dirs)
        deleteTreeForced(paths.staging)
        paths.staging.mkdirs()

        val fd = openAsset()
        try {
            val result = extractor.extract(
                assetFd = fd,
                assetStartOffset = assetStartOffset(),
                destDir = paths.staging.absolutePath,
                totalBytes = manifest.totalBytes,
                listener = {
                    snapshotFlow.value = snapshotFlow.value.copy(progress = it)
                    progress.image(it.bytesWritten, manifest.totalBytes)
                },
                cancel = { cancelFlag.get() },
            )
            if (result.canceled) {
                deleteTreeForced(paths.staging)
                return InstallOutcome(ok = false, errorCode = null, canceled = true, detail = "canceled")
            }
            if (!result.ok) {
                deleteTreeForced(paths.staging)
                return InstallOutcome(ok = false, errorCode = result.errorCode ?: ErrorCode.ROOTFS_INSTALL_FAILED, canceled = false, detail = "extract failed: ${result.errorCode} ${result.problems.take(3)}")
            }
            verify(manifest, result)?.let { problem ->
                StructuredLog.event(
                    LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_VERIFY_FAILED,
                    result = "error", errorCode = ErrorCode.ROOTFS_VERIFY_FAILED,
                    fields = mapOf("detail" to problem),
                )
                deleteTreeForced(paths.staging)
                return InstallOutcome(ok = false, errorCode = ErrorCode.ROOTFS_VERIFY_FAILED, canceled = false, detail = problem)
            }
            progress.image(manifest.totalBytes, manifest.totalBytes, complete = true)
            if (!deferEnvironment) {
                prepareOverlay(progress)
                progress.begin("overlay")
                extractOverlay(progress)?.let { overlayFail -> return overlayFail }
                progress.done("overlay")
                progress.begin("configuration")
            }
            provision(manifest, includeEnvironment = !deferEnvironment)
            initializeBaseline(paths.staging)
            switchTo(manifest.rootfsVersion)
            if (!deferEnvironment) progress.done("configuration")
            return InstallOutcome(ok = true, errorCode = null, canceled = false, detail = null)
        } finally {
            closeAssetFd(fd)
        }
    }

    /** Apply the initial patch to an already published baseline, inside the caller's version transaction. */
    suspend fun applyInitialEnvironment(progress: InitializationReporter, beforeWrite: () -> Unit = {}): Boolean {
        val lease = access.tryExclusive() ?: return false
        return lease.use {
            installMutex.withLock {
                withContext(ioDispatcher) {
                    val root = liveRootfsDir() ?: return@withContext false
                    prepareOverlay(progress)
                    beforeWrite()
                    progress.begin("overlay")
                    val failed = extractOverlayInto(root, wipeDestOnFail = false, progress = progress)
                    if (failed != null) return@withContext false
                    progress.done("overlay")
                    progress.begin("configuration")
                    ensureFontEnvironment(root)
                    ensureIdentityDefaults(root)
                    ensureHostApplications(root)
                    progress.done("configuration")
                    true
                }
            }
        }
    }

    /** Returns a problem description, or null when everything checks out. */
    private fun verify(manifest: RootfsManifest, result: ExtractResult): String? {
        if (result.wroteBytes != manifest.totalBytes) {
            return "size mismatch: wrote=${result.wroteBytes} expected=${manifest.totalBytes} problems=${result.problems.take(5)}"
        }
        if (result.entryCount != manifest.entryCount) {
            return "entry mismatch: extracted=${result.entryCount} expected=${manifest.entryCount}"
        }
        if (result.problems.isNotEmpty()) {
            // any degradation (symlink/hardlink failures, unsafe skips) is fatal
            return "extract problems: ${result.problems.take(5)}"
        }
        for (elf in manifest.requiredElfs) {
            val f = File(paths.staging, elf)
            if (!f.isFile || !f.canRead() || f.length() < 20) {
                return "required ELF missing: $elf"
            }
            val head = f.inputStream().use { it.readNBytes(20) }
            val magic = head[0].toInt() and 0xFF or
                ((head[1].toInt() and 0xFF) shl 8) or
                ((head[2].toInt() and 0xFF) shl 16) or
                ((head[3].toInt() and 0xFF) shl 24)
            if (magic != ELF_MAGIC_LE) {
                return "required ELF bad magic: $elf"
            }
            val machine = (head[18].toInt() and 0xFF) or ((head[19].toInt() and 0xFF) shl 8)
            if (machine != EM_AARCH64) {
                return "required ELF wrong arch: $elf"
            }
        }
        for (link in manifest.requiredSymlinks) {
            val p = File(paths.staging, link.name).toPath()
            if (!Files.isSymbolicLink(p)) {
                return "required symlink missing: ${link.name}"
            }
            val target = Files.readSymbolicLink(p).toString().replace('\\', '/')
            if (target != link.target) {
                return "required symlink wrong target: ${link.name} -> $target (expected ${link.target})"
            }
        }
        return null
    }

    /**
     * Host-side guest-base overlay (foot/yay/fonts/base-devel). Skipped
     * when [openOverlayAsset] returns -1 (unit tests / asset-less builds).
     * Failures during install are fatal: a rootfs without the overlay would
     * fall back to on-device pacman -Syu, which Phase 6 forbids.
     */
    private fun extractOverlay(progress: InitializationReporter): InstallOutcome? =
        extractOverlayInto(paths.staging, wipeDestOnFail = true, progress = progress)

    private fun extractOverlayInto(dest: File, wipeDestOnFail: Boolean = false, progress: InitializationReporter = InitializationReporter.None): InstallOutcome? {
        val fd = openOverlayAsset()
        if (fd < 0) return null
        return try {
            val result = extractor.extract(
                assetFd = fd,
                assetStartOffset = overlayAssetStartOffset(),
                destDir = dest.absolutePath,
                totalBytes = overlayBytes().coerceAtLeast(0L),
                listener = { p ->
                    if (p.totalBytes > 0) progress.bytes(p.bytesWritten.coerceIn(0, p.totalBytes), p.totalBytes)
                    snapshotFlow.value = snapshotFlow.value.copy(
                        progress = p.copy(currentEntry = "guest-base: ${p.currentEntry}"),
                    )
                },
                cancel = { cancelFlag.get() },
            )
            if (result.canceled) {
                if (wipeDestOnFail) deleteTreeForced(dest)
                InstallOutcome(ok = false, errorCode = null, canceled = true, detail = "canceled")
            } else if (!result.ok || result.problems.isNotEmpty()) {
                if (wipeDestOnFail) deleteTreeForced(dest)
                InstallOutcome(
                    ok = false,
                    errorCode = result.errorCode ?: ErrorCode.ROOTFS_INSTALL_FAILED,
                    canceled = false,
                    detail = "guest-base overlay extract failed: ${result.errorCode} ${result.problems.take(3)}",
                )
            } else {
                val pruned = try {
                    pruneSupersededOverlayLocalDatabase(dest)
                } catch (e: Exception) {
                    if (wipeDestOnFail) deleteTreeForced(dest)
                    return InstallOutcome(
                        ok = false,
                        errorCode = ErrorCode.ROOTFS_INSTALL_FAILED,
                        canceled = false,
                        detail = "guest-base local database reconciliation failed: ${e.message}",
                    )
                }
                wipeStaleSyncDatabases(dest)
                StructuredLog.event(
                    LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                    result = "ok",
                    fields = mapOf(
                        "target" to "guest-base-overlay",
                        "entries" to result.entryCount.toString(),
                        "wroteBytes" to result.wroteBytes.toString(),
                        "prunedLocalDbEntries" to pruned.toString(),
                    ),
                )
                null
            }
        } finally {
            closeAssetFd(fd)
        }
    }

    /**
     * Removes only the exact old ALPM directories which pacman removed while
     * the guest-base delta was built. The marker is part of that signed APK
     * asset; basename validation prevents it from addressing anything outside
     * the local package database.
     */
    private fun pruneSupersededOverlayLocalDatabase(root: File): Int {
        val marker = File(root, OVERLAY_SUPERSEDED_LOCAL_DB)
        if (!marker.isFile) return 0
        val entries = marker.readLines().map(String::trim).filter(String::isNotEmpty).distinct()
        val localDb = File(root, "var/lib/pacman/local")
        var pruned = 0
        for (entry in entries) {
            require(SAFE_LOCAL_DB_ENTRY.matches(entry) && entry != "." && entry != "..") {
                "unsafe local database entry: $entry"
            }
            val stale = File(localDb, entry)
            if (!stale.exists()) continue
            require(stale.isDirectory) { "local database entry is not a directory: $entry" }
            deleteTreeForced(stale)
            check(!stale.exists()) { "cannot remove local database entry: $entry" }
            pruned++
        }
        return pruned
    }

    /** Post-extract file provisioning (no guest execution; overlay already applied). */
    private fun provision(manifest: RootfsManifest, includeEnvironment: Boolean = true) {
        wipeStaleSyncDatabases(paths.staging)
        val etc = File(paths.staging, "etc")
        File(etc, "pacman.d").mkdirs()
        fun writeReplacing(name: String, content: String) {
            val f = File(etc, name)
            f.delete() // Arch ships symlinks (resolv.conf -> systemd-resolved stub);
                       // guest has no systemd, replace with a real file
            f.writeText(content)
        }

        writeReplacing("locale.conf", "LANG=C.UTF-8\n")
        writeReplacing("hosts",
            "127.0.0.1 localhost\n" +
                "::1 localhost\n",
        )
        writeReplacing("resolv.conf",
            "# SpatialDesktop provisioned (Phase 3 mirror re-test may adjust)\n" +
                "nameserver 223.5.5.5\n" +
                "nameserver 8.8.8.8\n",
        )
        writeReplacing("spatialdesktop-release",
            "SPATIALDESKTOP_ROOTFS_VERSION=${manifest.rootfsVersion}\n" +
                "SPATIALDESKTOP_ASSET_SHA256=${manifest.assetSha256}\n" +
                "SPATIALDESKTOP_SOURCE_URL=${manifest.sourceUrl}\n",
        )
        paths.home.mkdirs()

        checkNotNull(pendingAccount) { "Create the ordinary user before installation" }.install(paths.staging, paths.home)
        pendingAccount = null

        if (includeEnvironment) {
            ensureFontEnvironment(paths.staging)
            ensureIdentityDefaults(paths.staging)
        }


        if (!guestInitSource.isFile) {
            throw IllegalStateException("guest-init binary missing: ${guestInitSource.absolutePath}")
        }
        val guestInit = File(paths.staging, "sbin/guest-init")
        guestInit.parentFile?.mkdirs()
        Files.copy(guestInitSource.toPath(), guestInit.toPath(), StandardCopyOption.REPLACE_EXISTING)
        guestInit.setExecutable(true, false)
        if (includeEnvironment) ensureHostApplications(paths.staging)
    }

    fun ensureHostApplications(rootfsDir: File) { if (managedUpdatesAllowed(rootfsDir)) HostApplications.ensureInstalled(rootfsDir) }

    /** Offline font files and the package's standard rules precede READY/session startup. */
    fun ensureFontEnvironment(rootfsDir: File) {
        if (!managedUpdatesAllowed(rootfsDir)) return
        FontconfigDefaults.ensureInstalled(rootfsDir)
        prepareSharedFonts(rootfsDir)
    }

    /** Account databases are authoritative; never reset user or root passwords on startup. */
    fun ensureIdentityDefaults(rootfsDir: File) {
        if (!managedUpdatesAllowed(rootfsDir)) return
        checkNotNull(GuestAccount.read(rootfsDir)) { "Ordinary user missing" }
        runCatching { ensurePamSha512(File(rootfsDir, "etc/pam.d/system-auth")) }
            .onFailure { logIdentityWarn("pam system-auth", it) }
        runCatching { ensureSuSymlink(File(rootfsDir, "usr/local/bin/su")) }
            .onFailure { logIdentityWarn("su symlink", it) }
        runCatching { ensureChromiumFlags(rootfsDir) }.onFailure { logIdentityWarn("chromium-flags", it) }
        runCatching { ensureFootIni(rootfsDir) }.onFailure { logIdentityWarn("foot.ini", it) }
        ensureApplicationDefaults(rootfsDir)
        runCatching { ensureMpvConf(rootfsDir) }.onFailure { logIdentityWarn("mpv.conf", it) }
        runCatching { ensureMpvWrapper(rootfsDir) }.onFailure { logIdentityWarn("mpv wrapper", it) }
    }

    /**
     * Arch chromium and Chrome wrappers read the managed display configuration.
     * Unsupported sandbox primitives remain upstream errors; provisioning does
     * not turn off protection or override the GPU blocklist.
     */
    private fun ensureChromiumFlags(rootfsDir: File) {
        val body = "# SpatialStudio-managed Chromium flags.\n" +
            "# ANGLE Vulkan uses Turnip/KGSL without requiring a GBM/DRM display.\n" +
            GuestApplicationDefaults.chromiumFlags.joinToString("\n", postfix = "\n")
        writeManaged(File(rootfsDir, "etc/chromium-flags.conf"), body)
        writeManaged(File(rootfsDir, "etc/chrome-flags.conf"), body)
        // Arch's launchers read both /etc and $XDG_CONFIG_HOME. Keeping our
        // managed copy in both places duplicates --use-gl/--use-angle, whose
        // Chromium parsing is not defined. /etc is the single source for all
        // users and for direct terminal launches. Preserve user-owned files.
        val homeCfg = File(homeDirectory(rootfsDir), ".config")
        removeManaged(File(homeCfg, "chromium-flags.conf"))
        removeManaged(File(homeCfg, "chrome-flags.conf"))
    }

    private fun ensureFootIni(rootfsDir: File) {
        writeManaged(
            File(rootfsDir, "etc/xdg/foot/foot.ini"),
            FOOT_INI_BODY,
            legacyBody = LEGACY_FOOT_INI_BODY,
        )
    }

    /** Called with this tree's use lease after installation and before GUI launch. */
    fun ensureApplicationDefaults(rootfsDir: File) {
        if (!managedUpdatesAllowed(rootfsDir)) return
        TerminalDefaults.ensureInstalled(rootfsDir, homeDirectory(rootfsDir))
        prepareDesktopIntegration(rootfsDir)
        runCatching { ensureFirefoxAudioDefault(rootfsDir) }
            .onFailure { logIdentityWarn("firefox-audio-default", it) }
        runCatching { ensureGimpSessionDefaults(rootfsDir) }
            .onFailure { logIdentityWarn("gimp-session-default", it) }
        runCatching { ensureGimpWindowDefaults(rootfsDir) }
            .onFailure { logIdentityWarn("gimp-window-default", it) }
    }

    /** Gecko reads this directory before profile preferences; no profile or policy is rewritten. */
    private fun ensureFirefoxAudioDefault(rootfsDir: File) {
        val root = rootfsDir.canonicalFile
        val dir = File(root, "usr/lib/firefox/defaults/pref")
        if (!dir.isDirectory || dir.canonicalFile != dir) return
        val file = File(dir, "spatialstudio-audio.js").toPath()
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            Files.write(file, "// SpatialStudio-managed\npref(\"media.cubeb.backend\", \"alsa\");\n".toByteArray(), StandardOpenOption.CREATE_NEW)
        }
    }

    /** Upstream GIMP declares known dialog parents before mapping with this policy. */
    private fun ensureGimpWindowDefaults(rootfsDir: File) {
        val file = File(rootfsDir, "etc/gimp/3.0/gimprc")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        val bytes = file.inputStream().use { it.readNBytes(65537) }
        if (bytes.size > 65536) return
        if (bytes.toString(Charsets.UTF_8).lineSequence().any { it.trimStart().startsWith("(dock-window-hint ") }) return
        val updated = bytes.toString(Charsets.UTF_8) +
            "\n# SpatialStudio dialog parenting default; personal gimprc takes precedence.\n" +
            "(dock-window-hint ${GuestApplicationDefaults.gimpDockWindowHint})\n"
        publishApplicationDefault(file, updated)
    }

    /** GIMP reads this only when no personal sessionrc exists; never edit the user's session. */
    private fun ensureGimpSessionDefaults(rootfsDir: File) {
        val file = File(rootfsDir, "etc/gimp/3.0/sessionrc")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        val bytes = file.inputStream().use { it.readNBytes(32769) }
        if (bytes.size > 32768) return
        val original = bytes.toString(Charsets.UTF_8)
        val factorySize = """(factory-entry "gimp-single-image-window")
    (position 0 0)
    (size 800 600)"""
        check(original.contains(factorySize))
        val updated = "# SpatialStudio first-launch default; personal sessionrc takes precedence.\n" +
            original.replace(factorySize, factorySize.replace("800 600", GuestApplicationDefaults.gimpInitialWindowSize))
        publishApplicationDefault(file, updated)
    }

    private fun publishApplicationDefault(file: File, updated: String) {
        val temporary = Files.createTempFile(requireNotNull(file.parentFile).toPath(), ".spatialstudio-app-default-", ".tmp")
        try {
            Files.write(temporary, updated.toByteArray(Charsets.UTF_8))
            check(temporary.toFile().setReadable(true, false))
            try {
                Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun ensureMpvConf(rootfsDir: File) {
        val file = File(homeDirectory(rootfsDir), ".config/mpv/mpv.conf")
        if (Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
            // Migrate only the exact former generated file, including its header.
            // A user may have edited even a file that still has our original marker.
            if (file.length() != LEGACY_MPV_CONF.length.toLong() || file.readText() != LEGACY_MPV_CONF) return
        }
        file.parentFile?.mkdirs()
        publishApplicationDefault(file, MPV_CONF_BODY)
    }

    /**
     * Drop the former process-local Mesa software-WSI wrapper. linux-dmabuf
     * LINEAR clients share host L1. A user-owned /usr/local/bin/mpv is left
     * untouched; a missing file is a no-op.
     */
    private fun ensureMpvWrapper(rootfsDir: File) {
        val wrapper = File(rootfsDir, "usr/local/bin/mpv")
        if (!wrapper.isFile) return
        val managed = runCatching {
            wrapper.useLines { lines ->
                lines.take(3).any { it.contains("SpatialStudio-managed") }
            }
        }.getOrDefault(false)
        if (managed) {
            Files.deleteIfExists(wrapper.toPath())
        }
    }

    private fun writeManaged(file: File, body: String, legacyBody: String? = null) {
        if (file.isFile) {
            val existing = runCatching { file.readText() }.getOrDefault("")
            if (existing.isNotEmpty() && !existing.contains("SpatialStudio-managed")) {
                val isKnownLegacy = legacyBody != null && existing.trim() == legacyBody.trim()
                if (!isKnownLegacy) return
            }
        }
        file.parentFile?.mkdirs()
        file.writeText(body)
    }

    private fun removeManaged(file: File) {
        if (!file.isFile) return
        val firstLine = runCatching { file.useLines { it.firstOrNull().orEmpty() } }
            .getOrDefault("")
        if (firstLine.contains("SpatialStudio-managed")) {
            Files.deleteIfExists(file.toPath())
        }
    }

    private fun ensurePamSha512(systemAuth: File) {
        if (!systemAuth.isFile) return
        val lines = systemAuth.readLines()
        val idx = lines.indexOfFirst {
            it.trimStart().startsWith("password") && it.contains("pam_unix.so") && !it.contains("sha512")
        }
        if (idx < 0) return
        systemAuth.writeText(
            lines.mapIndexed { i, l -> if (i == idx) "$l sha512" else l }
                .joinToString("\n", postfix = "\n"),
        )
    }

    private fun ensureSuSymlink(suLink: File) {
        // NOFOLLOW: the target /sbin/guest-init is a GUEST path that does not
        // resolve host-side, so the default (link-following) exists() would
        // report a valid link as missing and re-create would throw
        // FileAlreadyExistsException on every session start.
        if (Files.exists(suLink.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        suLink.parentFile?.mkdirs()
        Files.createSymbolicLink(suLink.toPath(), java.nio.file.Paths.get("/sbin/guest-init"))
    }

    private fun switchTo(version: String) {
        val target = paths.rootfsDir(version)
        target.parentFile?.mkdirs()
        deleteTreeForced(target)
        moveDir(paths.staging, target)
        setState(RootfsState.READY, version)
    }

    private fun setState(state: RootfsState, version: String) {
        val json = JSONObject()
            .put("schemaVersion", STATE_SCHEMA_VERSION)
            .put("state", state.name)
            .put("rootfsVersion", version)
            .put("installedAt", System.currentTimeMillis())
        val tmp = File(paths.base, "rootfs-state.json.tmp")
        tmp.writeText(json.toString())
        try {
            Files.move(tmp.toPath(), paths.stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), paths.stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        snapshotFlow.value = snapshotFlow.value.copy(state = state, version = version, lastError = null)
    }

}

/** Atomic move with REPLACE_EXISTING fallback (JVM filesystems vary). */
private fun defaultMoveDir(from: File, to: File) {
    to.parentFile?.mkdirs()
    try {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
    } catch (e: AtomicMoveNotSupportedException) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/**
 * Deletes a tree that may contain read-only dirs (rootfs tar modes like 0555
 * survive extraction; plain deleteRecursively then fails silently and leaves
 * stale staging behind). Two passes: chmod dirs writable, then delete deepest
 * first.
 */
private fun deleteTreeForced(dir: File) {
    if (!dir.exists()) return
    fun chmodAll(d: File) {
        runCatching {
            d.setWritable(true, true)
            d.setReadable(true, true)
            d.setExecutable(true, true)
        }
        runCatching { d.listFiles() }.getOrNull()?.forEach { chmodAll(it) }
    }
    // a 000-mode dir is not listable: chmod recursively FIRST, then delete
    chmodAll(dir)
    dir.deleteRecursively()
}
