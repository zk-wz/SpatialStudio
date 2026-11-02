package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Fake extractor: writes real files so verification/provisioning run against a realistic staging tree. */
private class FakeExtractor(
    var behavior: (destDir: File, listener: (RootfsInstallProgress) -> Unit) -> ExtractResult,
) : RootfsExtractor {
    var lastFd = -1
    override fun extract(
        assetFd: Int,
        assetStartOffset: Long,
        destDir: String,
        totalBytes: Long,
        listener: (RootfsInstallProgress) -> Unit,
        cancel: () -> Boolean,
    ): ExtractResult {
        lastFd = assetFd
        return behavior(File(destDir), listener)
    }
}
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RootfsManagerTest {

    private lateinit var tmp: File
    private lateinit var paths: RootfsPaths
    private lateinit var extractor: FakeExtractor
    private lateinit var manager: RootfsManager
    private var available: Long = Long.MAX_VALUE
    private var openCount = 0
    private var closeCount = 0

    @Before
    fun setUp() {
        tmp = Files.createTempDirectory("rootfs-test").toFile()
        paths = RootfsPaths(File(tmp, "linux"))
        paths.ensureDirs()
        extractor = FakeExtractor { _, _ ->
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        manager = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { openCount++; 42 },
            assetStartOffset = { 0L },
            closeAssetFd = { closeCount++ },
            availableBytes = { available },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        tmp.deleteRecursively()
    }

    private fun manifest(totalBytes: Long = 10, entryCount: Long = 3, version: String = "20260815"): RootfsManifest =
        RootfsManifest(
            schemaVersion = 1,
            sourceUrl = "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
            sourceSha256 = "s",
            assetSha256 = "a",
            fetchedAt = "2026-08-15",
            rootfsVersion = version,
            entryCount = entryCount,
            totalBytes = totalBytes,
            requiredElfs = emptyList(),
            requiredSymlinks = emptyList(),
        )

    @Test fun `progress validates image before starting component steps`() = runBlocking {
        val events = mutableListOf<String>()
        val reporter = object : InitializationReporter {
            override fun image(bytes: Long, total: Long, complete: Boolean) { events += "image:$bytes/$total:$complete" }
            override fun begin(step: String) { events += "begin:$step" }
            override fun done(step: String) { events += "done:$step" }
        }
        extractor.behavior = { dest, listener ->
            provisionDirs(dest)
            listener(RootfsInstallProgress(5, 10, 0.5f, "not-logged"))
            ExtractResult(true, null, false, 10, 3, emptyList())
        }
        assertTrue(manager.install(manifest(), progress = reporter).ok)
        assertEquals(listOf("image:0/10:false", "image:5/10:false", "image:10/10:true",
            "begin:overlay", "done:overlay", "begin:configuration", "done:configuration"), events)
        events.clear()
        extractor.behavior = { _, listener ->
            listener(RootfsInstallProgress(10, 10, 1f, "not-logged"))
            ExtractResult(true, null, false, 10, 2, emptyList()) // Invalid entry count.
        }
        assertFalse(manager.install(manifest(), force = true, progress = reporter).ok)
        assertFalse(events.any { it.endsWith(":true") || it.startsWith("begin:") })
    }

    private fun provisionDirs(dest: File) {
        File(dest, "etc/pacman.d").mkdirs()
        File(dest, "sbin").mkdirs()
        File(dest, "etc/fonts/conf.d").mkdirs()
        File(dest, "usr/share/fontconfig/conf.avail").mkdirs()
        File(dest, "usr/share/fontconfig/conf.default").mkdirs()
        File(dest, "usr/share/fontconfig/conf.default/60-latin.conf").writeText("<fontconfig/>")
    }

    @Test fun `fresh rootfs provisions shared fonts before ready`() = runBlocking {
        var fontCalls = 0
        manager = RootfsManager(
            paths, extractor,
            guestInitSource = File(tmp, "guest-init.bin"),
            openAsset = { 42 }, assetStartOffset = { 0L }, closeAssetFd = {},
            availableBytes = { available }, ioDispatcher = UnconfinedTestDispatcher(),
            prepareSharedFonts = { root ->
                assertEquals(RootfsState.INSTALLING, manager.currentState())
                assertTrue(File(root, FontconfigDefaults.MARKER).isFile)
                File(root, "shared-font-fixture").writeText("font")
                fontCalls++
            },
        )
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        assertTrue(manager.install(manifest()).ok)
        assertEquals(1, fontCalls)
        assertEquals("font", File(paths.rootfsDir("20260815"), "shared-font-fixture").readText())
        assertTrue(Files.isSymbolicLink(File(paths.rootfsDir("20260815"), "etc/fonts/conf.d/60-latin.conf").toPath()))
        assertTrue(File(paths.rootfsDir("20260815"), FontconfigDefaults.MARKER).isFile)
        assertTrue(File(paths.rootfsDir("20260815"), HostApplications.DATA_DIRECTORY.removePrefix("/") + "/applications/spatialstudio-player.desktop").isFile)
    }

    @Test fun `missing fontconfig sources fail installation before ready`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            File(dest, "usr/share/fontconfig/conf.default/60-latin.conf").delete()
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertFalse(manager.currentState() == RootfsState.READY)
    }

    @Test fun `active user rejects forced install before any asset or state write`() = runBlocking {
        val lease = manager.tryAcquireUse()!!
        try {
            val result = manager.install(manifest(), force = true)
            assertFalse(result.ok)
            assertEquals(ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, result.errorCode)
            assertEquals(0, openCount)
            assertFalse(paths.stateFile.exists())
        } finally { lease.close() }
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        assertTrue(manager.install(manifest()).ok)
    }

    @Test fun `install rejects new users and duplicate install rather than queueing`() = runBlocking {
        extractor.behavior = { dest, _ ->
            assertNull(manager.tryAcquireUse())
            val duplicate = runBlocking { manager.install(manifest(), force = true) }
            assertFalse(duplicate.ok)
            assertEquals(ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, duplicate.errorCode)
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        assertTrue(manager.install(manifest()).ok)
        assertEquals(1, openCount)
        manager.tryAcquireUse()!!.close()
    }

    @Test fun `startup recovery refuses to touch a tree with an active owner`() {
        manager.tryAcquireUse()!!.use {
            var rejected = false
            try { manager.onStartupRecovery() } catch (_: IllegalStateException) { rejected = true }
            assertTrue(rejected)
            assertFalse(paths.stateFile.exists())
        }
        manager.onStartupRecovery()
    }

    @Test
    fun `manifest parse accepts valid json`() {
        val json = """
            {"schemaVersion":1,"sourceUrl":"u","sourceSha256":"s","assetSha256":"a","fetchedAt":"d",
             "rootfsVersion":"v","entryCount":3,"totalBytes":10,
             "requiredElfs":["usr/bin/bash"],"requiredSymlinks":[{"name":"bin","target":"usr/bin"}]}
        """.trimIndent()
        val m = RootfsManifest.parse(json)
        assertEquals("v", m.rootfsVersion)
        assertEquals(3L, m.entryCount)
        assertEquals(listOf("usr/bin/bash"), m.requiredElfs)
        assertEquals(RootfsSymlink("bin", "usr/bin"), m.requiredSymlinks[0])
    }

    @Test(expected = ManifestException::class)
    fun `manifest parse rejects missing field`() {
        RootfsManifest.parse("""{"sourceUrl":"u"}""")
    }

    @Test(expected = ManifestException::class)
    fun `manifest parse rejects malformed json`() {
        RootfsManifest.parse("{not json")
    }

    @Test
    fun `initial state is absent`() {
        assertEquals(RootfsState.ABSENT, manager.currentState())
    }

    @Test
    fun `install success reaches ready and is idempotent`() = runBlocking {
        extractor.behavior = { dest, listener ->
            provisionDirs(dest)
            listener(RootfsInstallProgress(5, 10, 0.5f, "etc/hosts"))
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertTrue(outcome.ok)
        assertEquals(RootfsState.READY, manager.currentState())
        assertEquals("20260815", manager.installedVersion())
        assertEquals(1, openCount)
        assertEquals(1, closeCount)
        assertTrue(File(paths.rootfsDir("20260815"), "etc/pacman.d/mirrorlist").isFile)
        assertTrue(File(paths.rootfsDir("20260815"), "sbin/guest-init").isFile)
        assertFalse(paths.staging.exists())
        val snap = manager.snapshot.value
        assertEquals(RootfsState.READY, snap.state)
        assertEquals("20260815", snap.version)
        assertNull(snap.progress)

        val again = manager.install(manifest())
        assertTrue(again.ok)
        assertEquals(1, openCount) // idempotent: no second extraction
    }

    @Test
    fun `install verifies size and entry count`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 9, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_VERIFY_FAILED, outcome.errorCode)
        assertEquals(RootfsState.FAILED, manager.currentState())
    }

    @Test
    fun `install fails on insufficient space before extraction`() = runBlocking {
        available = 10 + RootfsManager.SPACE_MARGIN_BYTES - 1
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_SPACE_INSUFFICIENT, outcome.errorCode)
        assertEquals(0, openCount)
    }

    @Test
    fun `canceled extraction cleans staging and returns absent`() = runBlocking {
        extractor.behavior = { dest, listener ->
            provisionDirs(dest)
            listener(RootfsInstallProgress(1, 10, 0.1f, "x"))
            ExtractResult(ok = false, errorCode = null, canceled = true, wroteBytes = 1, entryCount = 1, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertTrue(outcome.canceled)
        assertEquals(RootfsState.ABSENT, manager.currentState())
        assertFalse(paths.staging.exists())
    }

    @Test
    fun `startup recovery cleans interrupted install`() {
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"INSTALLING","rootfsVersion":"v","installedAt":1}""")
        paths.staging.mkdirs()
        File(paths.staging, "half.txt").writeText("partial")
        assertEquals(RootfsState.INSTALLING, manager.currentState())
        manager.onStartupRecovery()
        assertEquals(RootfsState.ABSENT, manager.currentState())
        assertFalse(paths.staging.exists())
    }
    @Test
    fun `interrupted reinstall restores previous version`() {
        val oldTarget = paths.rootfsDir("20260815")
        oldTarget.parentFile?.mkdirs()
        oldTarget.mkdirs()
        File(oldTarget, "old.txt").writeText("old")
        File(paths.base, "rootfs-state.json").writeText(
            """{"schemaVersion":1,"state":"INSTALLING","rootfsVersion":"20260816","prevRootfsVersion":"20260815","installedAt":1}"""
        )
        paths.staging.mkdirs()
        File(paths.staging, "half.txt").writeText("partial")
        manager.onStartupRecovery()
        assertEquals(RootfsState.READY, manager.currentState())
        assertEquals("20260815", manager.installedVersion())
        assertTrue(File(oldTarget, "old.txt").isFile)
        assertFalse(paths.staging.exists())
    }

    @Test
    fun `ready state with missing dir reports absent`() {
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"READY","rootfsVersion":"v","installedAt":1}""")
        assertEquals(RootfsState.ABSENT, manager.currentState())
    }

    @Test
    fun `verify rejects non-elf required binary`() = runBlocking {
        extractor.behavior = { dest, _ ->
            File(dest, "usr/bin").mkdirs()
            provisionDirs(dest)
            File(dest, "usr/bin/bash").writeText("not an elf at all")
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val m = manifest().copy(requiredElfs = listOf("usr/bin/bash"))
        val outcome = manager.install(m)
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_VERIFY_FAILED, outcome.errorCode)
    }

    @Test
    fun `verify rejects wrong symlink target`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            Files.createSymbolicLink(File(dest, "bin").toPath(), File(dest, "etc").toPath())
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val m = manifest().copy(requiredSymlinks = listOf(RootfsSymlink("bin", "usr/bin")))
        val outcome = manager.install(m)
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_VERIFY_FAILED, outcome.errorCode)
    }

    @Test
    fun `extractor problems fail verification`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(
                ok = true, errorCode = null, canceled = false,
                wroteBytes = 10, entryCount = 3, problems = listOf("symlink failed"),
            )
        }
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_VERIFY_FAILED, outcome.errorCode)
        assertEquals(RootfsState.FAILED, manager.currentState())
        assertFalse(paths.staging.exists())
    }

    @Test
    fun `stale installing state blocks reinstall`() = runBlocking {
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"INSTALLING","rootfsVersion":"v","installedAt":1}""")
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        assertEquals(ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, outcome.errorCode)
        assertEquals(0, openCount)
    }

    @Test
    fun `failed switch rolls back to previous version`() = runBlocking {
        val oldTarget = paths.rootfsDir("20260815")
        oldTarget.parentFile?.mkdirs()
        oldTarget.mkdirs()
        File(oldTarget, "old-marker.txt").writeText("old")
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"READY","rootfsVersion":"20260815","installedAt":1}""")
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val failing = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin"),
            openAsset = { openCount++; 42 },
            assetStartOffset = { 0L },
            closeAssetFd = { closeCount++ },
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            moveDir = { from, to ->
                if (from == paths.staging) throw IOException("injected move failure")
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            },
        )
        val outcome = failing.install(manifest(), force = true)
        assertFalse(outcome.ok)
        assertEquals(RootfsState.FAILED, failing.currentState())
        assertTrue(File(oldTarget, "old-marker.txt").isFile)
        assertFalse(paths.backupDir("20260815").exists())
    }

    @Test
    fun `startup recovery restores interrupted switch from backup`() {
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"INSTALLING","rootfsVersion":"20260815","installedAt":1}""")
        val backup = paths.backupDir("20260815")
        backup.mkdirs()
        File(backup, "marker.txt").writeText("old")
        paths.staging.mkdirs()
        File(paths.staging, "half.txt").writeText("partial")
        manager.onStartupRecovery()
        assertEquals(RootfsState.READY, manager.currentState())
        assertEquals("20260815", manager.installedVersion())
        assertTrue(File(paths.rootfsDir("20260815"), "marker.txt").isFile)
        assertFalse(paths.staging.exists())
        assertFalse(backup.exists())
    }

    @Test
    fun `startup recovery cleans backup when target already present`() {
        File(paths.base, "rootfs-state.json")
            .writeText("""{"schemaVersion":1,"state":"READY","rootfsVersion":"20260815","installedAt":1}""")
        val target = paths.rootfsDir("20260815")
        target.parentFile?.mkdirs()
        target.mkdirs()
        val backup = paths.backupDir("20260815")
        backup.mkdirs()
        File(backup, "junk.txt").writeText("junk")
        manager.onStartupRecovery()
        assertEquals(RootfsState.READY, manager.currentState())
        assertFalse(backup.exists())
        assertTrue(target.isDirectory)
    }

    @Test
    fun `snapshot tracks state and errors`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 9, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertFalse(outcome.ok)
        val snap = manager.snapshot.value
        assertEquals(RootfsState.FAILED, snap.state)
        assertNotNull(snap.lastError)
        assertNull(snap.progress)
    }

    @Test
    fun `provision adds persistent home user entries`() = runBlocking {
        extractor.behavior = { dest, _ ->
            provisionDirs(dest)
            File(dest, "etc/passwd").writeText("root:x:0:0::/root:/bin/bash\nalarm:x:1000:1000::/home/alarm:/bin/bash\n")
            File(dest, "etc/group").writeText("root:x:0:\nvideo:x:985:\nrender:x:989:\n")
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertTrue(outcome.ok)
        val passwd = File(paths.rootfsDir("20260815"), "etc/passwd").readText()
        val group = File(paths.rootfsDir("20260815"), "etc/group").readText()
        assertTrue(passwd.contains("spatialdesktop:x:1000:1000::/home/spatialdesktop:/bin/bash"))
        assertTrue(passwd.contains("alarm:x:1000:1000::/home/spatialdesktop:/bin/bash"))
        assertFalse(passwd.contains("/home/alarm"))
        assertTrue(group.contains("spatialdesktop:x:1000:"))
        assertTrue(group.contains("video:x:985:spatialdesktop"))
        val flags = File(paths.rootfsDir("20260815"), "etc/chromium-flags.conf").readText()
        assertFalse(flags.contains("--no-sandbox"))
        assertFalse(flags.contains("--disable-gpu-sandbox"))
        assertFalse(flags.contains("--ignore-gpu-blocklist"))
        assertTrue(flags.contains("--use-gl=angle"))
        assertTrue(flags.contains("--use-angle=vulkan"))
        assertFalse(flags.contains("--in-process-gpu"))
        assertTrue(flags.contains("SpatialStudio-managed"))
        assertFalse(File(paths.home, ".config/chromium-flags.conf").exists())
        val footIni = File(paths.rootfsDir("20260815"), "etc/xdg/foot/foot.ini").readText()
        assertTrue(footIni.contains("scrollback"))
        assertTrue(footIni.contains("initial-window-size-pixels=1280x800\n"))
        val mpvConf = File(paths.home, ".config/mpv/mpv.conf").readText()
        assertTrue(mpvConf.contains("gpu-next"))
        assertTrue(mpvConf.contains("gpu-api=vulkan"))
        assertTrue(mpvConf.contains("gpu-context=waylandvk"))
        val mpvWrapper = File(paths.rootfsDir("20260815"), "usr/local/bin/mpv")
        assertFalse(mpvWrapper.exists())
    }

    @Test
    fun `identity defaults align installed passwd homes without changing other identity fields or data`() {
        val root = File(tmp, "installed-home-root").apply { mkdirs() }
        val passwd = File(root, "etc/passwd").apply {
            parentFile.mkdirs()
            writeText(
                "root:x:0:0::/root:/bin/bash\n" +
                    "alarm:x:1000:1000:Arch Linux ARM:/home/alarm:/bin/zsh\n" +
                    "spatialdesktop:x:1000:1000:Desktop:/home/old-desktop:/bin/bash\n" +
                    "other:x:1001:1001::/home/other:/bin/bash",
            )
        }
        val permissions = Files.getPosixFilePermissions(passwd.toPath())
        val persistent = File(paths.home, "keep").apply { writeText("persistent") }
        val legacy = File(root, "home/alarm/keep").apply {
            parentFile.mkdirs()
            writeText("legacy")
        }

        manager.ensureIdentityDefaults(root)

        val expected = "root:x:0:0::/root:/bin/bash\n" +
            "alarm:x:1000:1000:Arch Linux ARM:/home/spatialdesktop:/bin/zsh\n" +
            "spatialdesktop:x:1000:1000:Desktop:/home/spatialdesktop:/bin/bash\n" +
            "other:x:1001:1001::/home/other:/bin/bash"
        assertEquals(expected, passwd.readText())
        assertEquals(permissions, Files.getPosixFilePermissions(passwd.toPath()))
        val fileKey = Files.readAttributes(passwd.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey()
        manager.ensureIdentityDefaults(root)
        assertEquals(expected, passwd.readText())
        assertEquals(fileKey, Files.readAttributes(passwd.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey())
        assertEquals("persistent", persistent.readText())
        assertEquals("legacy", legacy.readText())
    }

    @Test
    fun `identity defaults reject redirected or malformed passwd without modifying it`() {
        val root = File(tmp, "invalid-home-root").apply { mkdirs() }
        val passwd = File(root, "etc/passwd").apply { parentFile.mkdirs() }
        val target = File(tmp, "external-passwd").apply { writeText("alarm:x:1000:1000::/home/alarm:/bin/bash\n") }
        Files.createSymbolicLink(passwd.toPath(), target.toPath())
        assertTrue(runCatching { manager.ensureIdentityDefaults(root) }.isFailure)
        assertEquals("alarm:x:1000:1000::/home/alarm:/bin/bash\n", target.readText())
        Files.delete(passwd.toPath())
        passwd.writeText("alarm:x:1000\n")
        assertTrue(runCatching { manager.ensureIdentityDefaults(root) }.isFailure)
        assertEquals("alarm:x:1000\n", passwd.readText())
    }

    @Test
    fun `identity defaults remove managed mpv wrapper`() {
        val root = File(tmp, "managed-wrapper-root").apply { mkdirs() }
        val mpvWrapper = File(root, "usr/local/bin/mpv").apply {
            requireNotNull(parentFile).mkdirs()
            writeText(
                "#!/bin/sh\n" +
                    "# SpatialStudio-managed: old WSI workaround\n" +
                    "exec env MESA_VK_WSI_DEBUG=sw /usr/bin/mpv \"\$@\"\n",
            )
            setExecutable(true, false)
        }

        manager.ensureIdentityDefaults(root)

        assertFalse(mpvWrapper.exists())
    }

    @Test
    fun `identity defaults update installed foot configuration and preserve home overrides`() {
        val legacy = "[main]\nfont=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14\ndpi-aware=no\n"
        val custom = "[main]\ninitial-window-size-chars=100x30\n"
        val userConfig = File(paths.home, ".config/foot/foot.ini").apply {
            requireNotNull(parentFile).mkdirs()
            writeText(custom)
        }
        for ((index, previous) in listOf(legacy, "# SpatialStudio-managed\n$legacy[scrollback]\nlines=10000\n").withIndex()) {
            val root = File(tmp, "installed-foot-$index").apply { mkdirs() }
            val ini = File(root, "etc/xdg/foot/foot.ini").apply {
                requireNotNull(parentFile).mkdirs()
                writeText(previous)
            }
            manager.ensureIdentityDefaults(root)
            val updated = ini.readText()
            assertTrue(updated.contains("initial-window-size-pixels=1280x800\n"))
            assertTrue(updated.contains("lines=10000\n"))
            manager.ensureIdentityDefaults(root)
            assertEquals(updated, ini.readText())
            assertEquals(custom, userConfig.readText())
        }
    }

    @Test
    fun `identity defaults preserve user application configs`() {
        val root = File(tmp, "custom-root").apply { mkdirs() }
        val gimp = File(root, "etc/gimp/3.0/sessionrc").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("(session-info \"toplevel\" (factory-entry \"gimp-single-image-window\") (size 800 600))\n")
        }
        val gimpUser = File(paths.home, ".config/GIMP/3.2/sessionrc").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("(session-info \"toplevel\" (factory-entry \"gimp-single-image-window\") (size 1200 900))\n")
        }
        val gimpOriginal = gimp.readText()
        val gimpUserOriginal = gimpUser.readText()
        val gimpConfig = File(root, "etc/gimp/3.0/gimprc").apply {
            writeText("(dock-window-hint normal)\n")
        }
        val gimpUserConfig = File(paths.home, ".config/GIMP/3.2/gimprc").apply {
            writeText("(dock-window-hint utility)\n")
        }
        val foot = File(root, "etc/xdg/foot/foot.ini").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("[main]\nfont=User Font:size=12\n")
        }
        val mpv = File(paths.home, ".config/mpv/mpv.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("profile=high-quality\n")
        }
        val chromium = File(paths.home, ".config/chromium-flags.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("--user-data-dir=/tmp/custom\n")
        }
        val mpvWrapper = File(root, "usr/local/bin/mpv").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("#!/bin/sh\nexec /opt/custom-mpv \"\$@\"\n")
            setExecutable(true, false)
        }

        manager.ensureIdentityDefaults(root)

        assertEquals(gimpOriginal, gimp.readText())
        assertEquals(gimpUserOriginal, gimpUser.readText())
        assertEquals("(dock-window-hint normal)\n", gimpConfig.readText())
        assertEquals("(dock-window-hint utility)\n", gimpUserConfig.readText())
        assertEquals("[main]\nfont=User Font:size=12\n", foot.readText())
        assertEquals("profile=high-quality\n", mpv.readText())
        assertEquals("--user-data-dir=/tmp/custom\n", chromium.readText())
        assertEquals("#!/bin/sh\nexec /opt/custom-mpv \"\$@\"\n", mpvWrapper.readText())
    }

    @Test
    fun `identity defaults migrate duplicate managed chromium home flags`() {
        val root = File(tmp, "managed-flags-root").apply { mkdirs() }
        val chromium = File(paths.home, ".config/chromium-flags.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("# SpatialStudio-managed Chromium flags.\n--use-gl=angle\n")
        }

        manager.ensureIdentityDefaults(root)

        assertFalse(chromium.exists())
        assertTrue(File(root, "etc/chromium-flags.conf").isFile)
    }

    @Test
    fun `identity defaults upgrade managed angle backend and preserve custom flags`() {
        val root = File(tmp, "angle-upgrade-root").apply { mkdirs() }
        val chromium = File(root, "etc/chromium-flags.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("# SpatialStudio-managed Chromium flags.\n--use-angle=gles\n")
        }
        val chrome = File(root, "etc/chrome-flags.conf").apply {
            writeText("--use-angle=gles\n--user-data-dir=/tmp/custom\n")
        }
        val custom = chrome.readText()

        manager.ensureIdentityDefaults(root)
        manager.ensureIdentityDefaults(root)

        assertTrue(chromium.readText().contains("--use-angle=vulkan\n"))
        assertFalse(chromium.readText().contains("--use-angle=gles"))
        assertEquals(custom, chrome.readText())
    }

    @Test
    fun `overlay extract is skipped when overlay fd is absent`() = runBlocking {
        var extractCalls = 0
        extractor.behavior = { dest, _ ->
            extractCalls++
            provisionDirs(dest)
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val outcome = manager.install(manifest())
        assertTrue(outcome.ok)
        assertEquals(1, extractCalls)
    }

    @Test
    fun `overlay extract runs after rootfs verify`() = runBlocking {
        var extractCalls = 0
        var overlayFdSeen = -1
        extractor.behavior = { dest, _ ->
            extractCalls++
            overlayFdSeen = extractor.lastFd
            provisionDirs(dest)
            File(dest, "usr/bin").mkdirs()
            File(dest, "usr/bin/foot").writeText("fake")
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val overlayed = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { openCount++; 42 },
            assetStartOffset = { 0L },
            closeAssetFd = { closeCount++ },
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            openOverlayAsset = { 99 },
        )
        val outcome = overlayed.install(manifest())
        assertTrue(outcome.ok)
        assertEquals(2, extractCalls)
        assertEquals(99, overlayFdSeen)
        assertTrue(File(paths.rootfsDir("20260815"), "usr/bin/foot").isFile)
    }

    @Test
    fun `overlay removes only explicitly superseded local database entries`() = runBlocking {
        var extractCalls = 0
        extractor.behavior = { dest, _ ->
            extractCalls++
            provisionDirs(dest)
            val localDb = File(dest, "var/lib/pacman/local").apply { mkdirs() }
            if (extractCalls == 1) {
                File(localDb, "libelf-0.195-1").mkdirs()
                File(localDb, "bash-5.3-1").mkdirs()
            } else {
                File(dest, "usr/bin").mkdirs()
                File(dest, "usr/bin/foot").writeText("fake")
                File(localDb, "libelf-0.196-1").mkdirs()
                File(dest, "usr/local/share/spatialdesktop").mkdirs()
                File(dest, "usr/local/share/spatialdesktop/guest-base-superseded-local-db-v1")
                    .writeText("libelf-0.195-1\n")
            }
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val overlayed = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { 42 },
            assetStartOffset = { 0L },
            closeAssetFd = {},
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            openOverlayAsset = { 99 },
        )

        val outcome = overlayed.install(manifest())

        assertTrue(outcome.ok)
        val root = paths.rootfsDir("20260815")
        assertFalse(File(root, "var/lib/pacman/local/libelf-0.195-1").exists())
        assertTrue(File(root, "var/lib/pacman/local/libelf-0.196-1").isDirectory)
        assertTrue(File(root, "var/lib/pacman/local/bash-5.3-1").isDirectory)
    }

    @Test
    fun `overlay and provision wipe stale pacman sync databases`() = runBlocking {
        var extractCalls = 0
        extractor.behavior = { dest, _ ->
            extractCalls++
            provisionDirs(dest)
            File(dest, "var/lib/pacman/local/bash-1").mkdirs()
            val sync = File(dest, "var/lib/pacman/sync").apply { mkdirs() }
            File(sync, "core.db").writeText("stale")
            File(sync, "extra.db.sig").writeText("stale")
            File(sync, "alarm.db.part").writeText("stale")
            File(sync, "community.db.sig.part").writeText("stale")
            if (extractCalls == 2) {
                File(dest, "usr/bin").mkdirs()
                File(dest, "usr/bin/foot").writeText("fake")
            }
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val overlayed = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { 42 },
            assetStartOffset = { 0L },
            closeAssetFd = {},
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            openOverlayAsset = { 99 },
        )

        val outcome = overlayed.install(manifest())

        assertTrue(outcome.ok)
        val root = paths.rootfsDir("20260815")
        assertFalse(File(root, "var/lib/pacman/sync/core.db").exists())
        assertFalse(File(root, "var/lib/pacman/sync/extra.db.sig").exists())
        assertFalse(File(root, "var/lib/pacman/sync/alarm.db.part").exists())
        assertFalse(File(root, "var/lib/pacman/sync/community.db.sig.part").exists())
        assertTrue(File(root, "var/lib/pacman/local/bash-1").isDirectory)
    }

    @Test
    fun `overlay rejects unsafe superseded local database entry`() = runBlocking {
        var extractCalls = 0
        extractor.behavior = { dest, _ ->
            extractCalls++
            provisionDirs(dest)
            if (extractCalls == 2) {
                File(dest, "usr/local/share/spatialdesktop").mkdirs()
                File(dest, "usr/local/share/spatialdesktop/guest-base-superseded-local-db-v1")
                    .writeText("../../etc\n")
            }
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 3, problems = emptyList())
        }
        val overlayed = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { 42 },
            assetStartOffset = { 0L },
            closeAssetFd = {},
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            openOverlayAsset = { 99 },
        )

        val outcome = overlayed.install(manifest())

        assertFalse(outcome.ok)
        assertTrue(outcome.detail.orEmpty().contains("unsafe local database entry"))
        assertFalse(paths.staging.exists())
    }

    @Test
    fun `startup recovery applies overlay when appstream catalog is missing`() {
        val root = paths.rootfsDir("20260815")
        root.mkdirs()
        File(root, "usr/bin").mkdirs()
        File(root, "usr/bin/foot").writeText("fake")
        val sync = File(root, "var/lib/pacman/sync").apply { mkdirs() }
        File(sync, "core.db").writeText("stale")
        File(paths.base, "rootfs-state.json").writeText(
            """{"schemaVersion":1,"state":"READY","rootfsVersion":"20260815","installedAt":1}"""
        )
        var extractCalls = 0
        extractor.behavior = { dest, _ ->
            extractCalls++
            File(dest, "usr/share/swcatalog/xml").mkdirs()
            File(dest, "usr/share/swcatalog/xml/extra.xml.gz").writeText("catalog")
            ExtractResult(ok = true, errorCode = null, canceled = false, wroteBytes = 10, entryCount = 1, problems = emptyList())
        }
        val overlayed = RootfsManager(
            paths,
            extractor,
            guestInitSource = File(tmp, "guest-init.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) },
            openAsset = { 42 },
            assetStartOffset = { 0L },
            closeAssetFd = {},
            availableBytes = { Long.MAX_VALUE },
            ioDispatcher = UnconfinedTestDispatcher(),
            openOverlayAsset = { 99 },
        )
        overlayed.onStartupRecovery()
        assertEquals(1, extractCalls)
        assertTrue(File(root, "usr/share/swcatalog/xml/extra.xml.gz").isFile)
        assertTrue(File(root, "usr/bin/foot").isFile)
        assertFalse(File(root, "var/lib/pacman/sync/core.db").exists())
    }
}
