package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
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
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns rootfs install state, atomic install/reinstall, post-extract
 * provisioning and startup recovery. Pure JVM (all android.* seams injected)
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
) {
    companion object {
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

        /** sha512crypt("root") - ALARM default root password (device-research F17). */
        const val DEFAULT_ROOT_PASSWD_HASH =
            "\$6\$8EzC3MLlZB49TRza\$qpobSIITPVQr4JhGVzNeRzi.OZVozlH/u/We3LnFLJ70cqrRWf80K86077hecDzfsSP.C3q4x3tyPPDx0kH1s1"

        private const val CHROMIUM_FLAGS_BODY =
            "# SpatialStudio-managed Chromium flags.\n" +
                "# ANGLE Vulkan uses Turnip/KGSL without requiring a GBM/DRM display.\n" +
                "--ozone-platform=wayland\n" +
                "--use-gl=angle\n" +
                "--use-angle=vulkan\n" +
                "--disable-features=Vulkan\n"

        private const val FOOT_INI_BODY =
            "# SpatialStudio-managed\n" +
                "[main]\n" +
                "font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14\n" +
                "dpi-aware=no\n" +
                "initial-window-size-pixels=1280x800\n" +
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

        private const val MPV_CONF_BODY =
            "# SpatialStudio-managed\n" +
                "# Guest has no VAAPI, v4l2 decoder, or MediaCodec; hwdec=no records that fact.\n" +
                "vo=gpu-next\n" +
                "gpu-api=vulkan\n" +
                "gpu-context=waylandvk\n" +
                "profile=fast\n" +
                "ao=pulse\n" +
                "hwdec=no\n"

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
        ): RootfsManager {
            paths.ensureDirs()
            return RootfsManager(
                paths, extractor, guestInitSource, openAsset, assetStartOffset,
                closeAssetFd, availableBytes, ioDispatcher, moveDir,
                openOverlayAsset, overlayAssetStartOffset, overlayBytes, prepareSharedFonts, prepareDesktopIntegration,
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

        // backup-<version> dirs: recover an interrupted switch (target missing
        // -> restore the parked old version) or finish a completed switch's
        // leftover cleanup (target present -> backup is garbage).
        paths.base.listFiles { f -> f.isDirectory && f.name.startsWith("backup-") }
            ?.forEach { backup ->
                val version = backup.name.removePrefix("backup-")
                if (version.isEmpty()) {
                    deleteTreeForced(backup)
                    return@forEach
                }
                val target = paths.rootfsDir(version)
                if (target.isDirectory) {
                    deleteTreeForced(backup)
                } else {
                    runCatching { moveDir(backup, target) }
                        .onSuccess {
                            setState(RootfsState.READY, version)
                            StructuredLog.event(
                                LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                                result = "ok", fields = mapOf("state" to RootfsState.READY.name, "reason" to "backup_restored", "version" to version),
                            )
                        }
                        .onFailure {
                            StructuredLog.event(
                                LogLevel.ERROR, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                                result = "error", errorCode = ErrorCode.ROOTFS_INSTALL_FAILED,
                                fields = mapOf("state" to currentState().name, "reason" to "backup_restore_failed", "detail" to (it.message ?: it.javaClass.simpleName)),
                            )
                        }
                }
            }

        if (currentState() == RootfsState.INSTALLING) {
            // Interrupted extraction: the previous version's dir was never
            // touched (backup-swap happens only at switch time) - restore it.
            val prev = stateJson.optString("prevRootfsVersion", "")
            if (prev.isNotEmpty() && paths.rootfsDir(prev).isDirectory) {
                setState(RootfsState.READY, prev)
                StructuredLog.event(
                    LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                    result = "ok", fields = mapOf("state" to RootfsState.READY.name, "reason" to "previous_version_restored", "version" to prev),
                )
            } else {
                setState(RootfsState.ABSENT, "")
                StructuredLog.event(
                    LogLevel.INFO, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
                    result = "ok", fields = mapOf("state" to RootfsState.ABSENT.name, "reason" to "staging_cleaned"),
                )
            }
        }

        if (currentState() == RootfsState.READY) {
            val version = installedVersion()
            val root = paths.rootfsDir(version)
            if (version.isNotEmpty() && root.isDirectory) {
                val hasFoot = File(root, "usr/bin/foot").isFile
                val hasCatalog = File(root, "usr/share/swcatalog/xml/extra.xml.gz").isFile
                // Existing devices already have foot from the previous overlay;
                // still apply the new APK overlay so AppStream metadata lands
                // without wiping Linux home.
                if (!hasFoot || !hasCatalog) {
                    extractOverlayInto(root)
                } else {
                    runCatching { pruneSupersededOverlayLocalDatabase(root) }
                        .onFailure { logIdentityWarn("overlay_local_db", it) }
                }
                wipeStaleSyncDatabases(root)
            }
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

        val overlayNeed = overlayBytes().coerceAtLeast(0L).let { if (it > 0) it + OVERLAY_MARGIN_BYTES else 0L }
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
        val prevVersion = if (currentState() == RootfsState.READY) installedVersion() else ""
        setState(RootfsState.INSTALLING, manifest.rootfsVersion, prevVersion)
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
            progress.begin("overlay")
            extractOverlay(progress)?.let { overlayFail -> return overlayFail }
            progress.done("overlay")
            progress.begin("configuration")
            provision(manifest)
            switchTo(manifest.rootfsVersion)
            progress.done("configuration")
            return InstallOutcome(ok = true, errorCode = null, canceled = false, detail = null)
        } finally {
            closeAssetFd(fd)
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
     * Host-side guest-base overlay (foot/yay/fonts/base-devel/pulse). Skipped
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
    private fun provision(manifest: RootfsManifest) {
        wipeStaleSyncDatabases(paths.staging)
        val etc = File(paths.staging, "etc")
        File(etc, "pacman.d").mkdirs()
        fun writeReplacing(name: String, content: String) {
            val f = File(etc, name)
            f.delete() // Arch ships symlinks (resolv.conf -> systemd-resolved stub);
                       // guest has no systemd, replace with a real file
            f.writeText(content)
        }

        writeReplacing("pacman.d/mirrorlist",
            "# SpatialDesktop-maintained Arch Linux ARM mirrors (device-validated, docs §14.6)\n" +
                "Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo\n" +
                "Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo\n" +
                "Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo\n" +
                "Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo\n" +
                "Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo\n",
        )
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

        // Persistent-home user (P1-1): PRoot binds home/, the supervisor sets
        // HOME/USER to spatialdesktop; the entries must exist inside the guest.
        val passwd = File(paths.staging, "etc/passwd")
        if (passwd.isFile && !passwd.readText().contains("spatialdesktop:x:")) {
            passwd.appendText("spatialdesktop:x:1000:1000::/home/spatialdesktop:/bin/bash\n")
        }
        val group = File(paths.staging, "etc/group")
        if (group.isFile && !group.readText().contains("spatialdesktop:x:")) {
            group.appendText("spatialdesktop:x:1000:\n")
        }

        ensureFontEnvironment(paths.staging)
        ensureIdentityDefaults(paths.staging)


        if (!guestInitSource.isFile) {
            throw IllegalStateException("guest-init binary missing: ${guestInitSource.absolutePath}")
        }
        val guestInit = File(paths.staging, "sbin/guest-init")
        guestInit.parentFile?.mkdirs()
        Files.copy(guestInitSource.toPath(), guestInit.toPath(), StandardCopyOption.REPLACE_EXISTING)
        guestInit.setExecutable(true, false)
        ensureHostApplications(paths.staging)
    }

    fun ensureHostApplications(rootfsDir: File) = HostApplications.ensureInstalled(rootfsDir)

    /** Offline font files and the package's standard rules precede READY/session startup. */
    fun ensureFontEnvironment(rootfsDir: File) {
        FontconfigDefaults.ensureInstalled(rootfsDir)
        prepareSharedFonts(rootfsDir)
    }

    /**
     * Idempotent identity/password file provisioning (host-side, no guest
     * execution). Runs at provision time and again at every session start so
     * already-installed rootfs images pick it up without a reinstall.
     * - /etc/passwd: alarm and spatialdesktop share the bound persistent HOME;
     *   the upstream alarm entry is also returned by UID-based lookups.
     * - /etc/shadow: the ALARM factory random yescrypt hash or a locked root
     *   entry is replaced with the default root password ("root"); a user-set
     *   $6$/$5$/$1$ hash is never touched.
     * - /etc/pam.d/system-auth: pins pam_unix password hashing to sha512 so
     *   `passwd root` keeps writing $6$ (guest-init su only verifies $6$/$5$/$1$).
     * - /usr/local/bin/su: symlink to /sbin/guest-init (argv[0] su dispatch).
     * HOME provisioning failures block install/session rather than starting
     * with inconsistent identity paths. Other defaults log WARN on failure.
     */
    fun ensureIdentityDefaults(rootfsDir: File) {
        ensurePasswdHome(File(rootfsDir, "etc/passwd"))
        runCatching { ensureShadowRootPassword(File(rootfsDir, "etc/shadow")) }
            .onFailure { logIdentityWarn("shadow", it) }
        runCatching { ensurePamSha512(File(rootfsDir, "etc/pam.d/system-auth")) }
            .onFailure { logIdentityWarn("pam system-auth", it) }
        runCatching { ensureSuSymlink(File(rootfsDir, "usr/local/bin/su")) }
            .onFailure { logIdentityWarn("su symlink", it) }
        runCatching { ensureChromiumFlags(rootfsDir) }
            .onFailure { logIdentityWarn("chromium-flags", it) }
        runCatching { ensureFootIni(rootfsDir) }
            .onFailure { logIdentityWarn("foot.ini", it) }
        ensureApplicationDefaults(rootfsDir)
        runCatching { ensureMpvConf() }
            .onFailure { logIdentityWarn("mpv.conf", it) }
        runCatching { ensureMpvWrapper(rootfsDir) }
            .onFailure { logIdentityWarn("mpv wrapper", it) }
        runCatching { ensureUserInDeviceGroups(rootfsDir) }
            .onFailure { logIdentityWarn("device groups", it) }
    }

    /** Keep login shells, ~alarm and getpwuid(1000) aligned with the PRoot HOME bind. */
    private fun ensurePasswdHome(passwd: File) {
        if (!Files.exists(passwd.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        check(Files.isRegularFile(passwd.toPath(), LinkOption.NOFOLLOW_LINKS)) { "invalid passwd file" }
        val original = passwd.readText()
        val updated = original.split('\n').joinToString("\n") { line ->
            if (line.substringBefore(':') !in setOf("alarm", "spatialdesktop")) {
                line
            } else {
                val fields = line.split(':').toMutableList()
                check(fields.size == 7) { "invalid persistent-home passwd entry" }
                fields[5] = "/home/spatialdesktop"
                fields.joinToString(":")
            }
        }
        if (updated == original) return
        val temporary = Files.createTempFile(passwd.parentFile.toPath(), ".spatialstudio-passwd-", ".tmp")
        try {
            Files.copy(passwd.toPath(), temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            Files.write(temporary, updated.toByteArray(Charsets.UTF_8))
            Files.move(temporary, passwd.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    /**
     * Arch chromium and Chrome wrappers read the managed display configuration.
     * Unsupported sandbox primitives remain upstream errors; provisioning does
     * not turn off protection or override the GPU blocklist.
     */
    private fun ensureChromiumFlags(rootfsDir: File) {
        val body = CHROMIUM_FLAGS_BODY
        writeManaged(File(rootfsDir, "etc/chromium-flags.conf"), body)
        writeManaged(File(rootfsDir, "etc/chrome-flags.conf"), body)
        // Arch's launchers read both /etc and $XDG_CONFIG_HOME. Keeping our
        // managed copy in both places duplicates --use-gl/--use-angle, whose
        // Chromium parsing is not defined. /etc is the single source for all
        // users and for direct terminal launches. Preserve user-owned files.
        val homeCfg = File(paths.home, ".config")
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
        TerminalDefaults.ensureInstalled(rootfsDir, paths.home)
        prepareDesktopIntegration(rootfsDir)
        runCatching { ensureGimpSessionDefaults(rootfsDir) }
            .onFailure { logIdentityWarn("gimp-session-default", it) }
        runCatching { ensureGimpWindowDefaults(rootfsDir) }
            .onFailure { logIdentityWarn("gimp-window-default", it) }
    }

    /** Upstream GIMP declares known dialog parents before mapping with this policy. */
    private fun ensureGimpWindowDefaults(rootfsDir: File) {
        val file = File(rootfsDir, "etc/gimp/3.0/gimprc")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        val bytes = file.inputStream().use { it.readNBytes(65537) }
        if (bytes.size > 65536) return
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        if (hash != GIMP_FACTORY_CONFIG_SHA256) return
        val updated = bytes.toString(Charsets.UTF_8) +
            "\n# SpatialStudio dialog parenting default; personal gimprc takes precedence.\n" +
            "(dock-window-hint keep-above)\n"
        publishApplicationDefault(file, updated)
    }

    /** GIMP reads this only when no personal sessionrc exists; never edit the user's session. */
    private fun ensureGimpSessionDefaults(rootfsDir: File) {
        val file = File(rootfsDir, "etc/gimp/3.0/sessionrc")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        val bytes = file.inputStream().use { it.readNBytes(32769) }
        if (bytes.size > 32768) return
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        if (hash != GIMP_FACTORY_SESSION_SHA256) return
        val original = bytes.toString(Charsets.UTF_8)
        val factorySize = """(factory-entry "gimp-single-image-window")
    (position 0 0)
    (size 800 600)"""
        check(original.contains(factorySize))
        val updated = "# SpatialStudio first-launch default; personal sessionrc takes precedence.\n" +
            original.replace(factorySize, factorySize.replace("800 600", "1720 976"))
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

    private fun ensureMpvConf() {
        writeManaged(File(paths.home, ".config/mpv/mpv.conf"), MPV_CONF_BODY)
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

    /** uid 1000 must be in video/render so Turnip can open kgsl (0660). */
    private fun ensureUserInDeviceGroups(rootfsDir: File) {
        val group = File(rootfsDir, "etc/group")
        if (!group.isFile) return
        val user = "spatialdesktop"
        val extra = listOf("video", "render", "input", "audio")
        val lines = group.readLines().toMutableList()
        var changed = false
        for (i in lines.indices) {
            val line = lines[i]
            val name = line.substringBefore(':')
            if (name !in extra) continue
            val parts = line.split(':')
            if (parts.size < 3) continue
            val members = if (parts.size >= 4) parts[3].split(',').filter { it.isNotEmpty() } else emptyList()
            if (user in members) continue
            val head = parts.take(3).joinToString(":")
            val joined = (members + user).joinToString(",")
            lines[i] = "$head:$joined"
            changed = true
        }
        if (changed) group.writeText(lines.joinToString("\n") + "\n")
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

    private fun ensureShadowRootPassword(shadow: File) {
        if (!shadow.isFile) return
        val replacement = "root:${DEFAULT_ROOT_PASSWD_HASH}::0:99999:7:::"
        val lines = shadow.readLines()
        val idx = lines.indexOfFirst { it.startsWith("root:") }
        val updated: List<String> = if (idx < 0) {
            lines + replacement
        } else {
            val hash = lines[idx].split(":").getOrNull(1).orEmpty()
            val factoryDefault = hash.contains("\$y\$") || hash.startsWith("!") || hash.startsWith("*")
            if (factoryDefault) {
                lines.mapIndexed { i, l -> if (i == idx) replacement else l }
            } else {
                lines // user-set $6$/$5$/$1$ or empty: never overwrite
            }
        }
        shadow.writeText(updated.joinToString("\n", postfix = "\n"))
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

    private fun logIdentityWarn(what: String, e: Throwable) {
        StructuredLog.event(
            LogLevel.WARN, Component.ROOTFS_MANAGER, Events.ROOTFS_STATE,
            result = "warn",
            fields = mapOf("detail" to "identity_defaults_failed($what): ${e.message}"),
        )
    }
    private fun switchTo(version: String) {
        val target = paths.rootfsDir(version)
        val backup = paths.backupDir(version)
        deleteTreeForced(backup)
        target.parentFile?.mkdirs()
        val hadTarget = target.isDirectory
        if (hadTarget) moveDir(target, backup)
        try {
            moveDir(paths.staging, target)
        } catch (e: Exception) {
            // roll back: the old version must not be lost on a failed switch
            if (hadTarget) runCatching { moveDir(backup, target) }
            throw e
        }
        // READY marker is persisted before the old version is deleted
        setState(RootfsState.READY, version)
        deleteTreeForced(backup)
    }

    private fun setState(state: RootfsState, version: String, prevVersion: String? = null) {
        val json = JSONObject()
            .put("schemaVersion", STATE_SCHEMA_VERSION)
            .put("state", state.name)
            .put("rootfsVersion", version)
            .put("installedAt", System.currentTimeMillis())
        if (prevVersion != null && prevVersion.isNotEmpty()) {
            json.put("prevRootfsVersion", prevVersion)
        }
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
