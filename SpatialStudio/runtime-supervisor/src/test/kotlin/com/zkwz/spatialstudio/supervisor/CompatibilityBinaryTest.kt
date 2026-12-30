package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class CompatibilityBinaryTest {
    private val shim = "#!/bin/bash\nexec loader-without-isolation\n"
    private val image = ByteArray(5000) { 42 }.apply { byteArrayOf(0x7f, 69, 76, 70).copyInto(this) }

    private fun withTree(action: (File, File, File) -> Unit) {
        val folder = File("build/compatibility-tests").apply { mkdirs() }
        val root = Files.createTempDirectory(folder.toPath(), "bwrap-").toFile()
        val target = File(root, "usr/bin/bwrap").apply { requireNotNull(parentFile).mkdirs() }
        val backup = File(root, "usr/local/lib/compat/bwrap.real").apply { requireNotNull(parentFile).mkdirs() }
        try { action(root, target, backup) } finally { root.deleteRecursively() }
    }

    private fun packageMetadata(root: File, bytes: ByteArray) {
        val database = File(root, "var/lib/pacman/local/bubblewrap-1").apply { mkdirs() }
        File(database, "desc").writeText("%NAME%\nbubblewrap\n\n%VERSION%\n1\n")
        File(database, "files").writeText("%FILES%\nusr/bin/bwrap\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        GZIPOutputStream(File(database, "mtree").outputStream()).use { it.write("./usr/bin/bwrap size=${bytes.size} sha256digest=$digest\n".toByteArray()) }
    }

    @Test fun masksOnlyAutomaticImageGenerationAcrossSessions() = withTree { root, _, _ ->
        val pacman = File(root, "etc/pacman.d").apply { mkdirs() }
        val program = File(root, "usr/bin/mkinitcpio").apply { writeText("distribution tool") }
        val hooks = File(pacman, "hooks")
        repeat(2) { maskGuestBootImageHook(root) }
        assertEquals(listOf("90-mkinitcpio-install.hook"), hooks.list()?.toList())
        assertEquals("/dev/null", Files.readSymbolicLink(hooks.listFiles()!!.single().toPath()).toString())
        assertEquals("distribution tool", program.readText())
    }

    @Test fun preservesUserHookIncludingDanglingLink() = withTree { root, _, _ ->
        val file = File(root, "etc/pacman.d/hooks/90-mkinitcpio-install.hook")
        file.parentFile!!.mkdirs()
        file.writeText("user hook")
        maskGuestBootImageHook(root)
        assertEquals("user hook", file.readText())
        Files.delete(file.toPath())
        val target = File("custom.hook").toPath()
        Files.createSymbolicLink(file.toPath(), target)
        maskGuestBootImageHook(root)
        assertEquals(target, Files.readSymbolicLink(file.toPath()))
    }

    @Test fun neverStagesHookThroughLinkedParents() = withTree { root, _, _ ->
        val hooks = root.toPath().resolve("etc/pacman.d/hooks")
        val external = Files.createDirectory(root.toPath().resolve("external"))
        for (link in listOf(hooks.parent.parent, hooks.parent, hooks)) {
            Files.createSymbolicLink(link, external.toAbsolutePath())
            maskGuestBootImageHook(root)
            assertTrue(external.toFile().list()!!.isEmpty())
            Files.delete(link)
            Files.createDirectory(link)
        }
    }

    @Test fun glycinProtectionFollowsInstalledProxyOwnershipNotLeftoverFiles() = withTree { root, _, _ ->
        val proxy = "usr/libexec/spatialstudio-image/glycin-host-proxy"
        File(root, proxy).apply { parentFile!!.mkdirs(); writeText("leftover") }
        val original = listOf("# user", "IgnorePkg = custom-*", "IgnoreGroup = local", "Include = /etc/local.conf")
        val options = original.toMutableList()
        for (version in listOf("2.1.5-6", "2.1.5-8")) {
            val files = File(root, "var/lib/pacman/local/glycin-$version/files")
            files.parentFile!!.mkdirs()
            files.writeText("%FILES%\nusr/lib/libglycin-2.so.0\n")
            syncGlycinPair(root, options)
            assertEquals(original, options)
            files.appendText("$proxy\n")
            repeat(2) { syncGlycinPair(root, options) }
            assertEquals(listOf("IgnorePkg = gdk-pixbuf2"), options.filterNot { it in original || it.startsWith('#') })
            Files.delete(files.toPath())
            syncGlycinPair(root, options)
            assertEquals(original, options)
        }
        val userRule = "IgnorePkg = gdk-pixbuf2"
        options.add(userRule)
        File(root, "var/lib/pacman/local/glycin-2.2.0-1/files").apply {
            parentFile!!.mkdirs()
            writeText("%FILES%\n$proxy\n")
        }
        syncGlycinPair(root, options)
        assertEquals(original + userRule, options)
    }

    @Test fun restoresVerifiedPackageScriptsWithoutClaimingTheHookSucceeded() = withTree { root, target, backup ->
        val original = "#!/bin/bash\nprintf 'original-hook\\n'\n".toByteArray()
        packageMetadata(root, original)
        target.writeText(shim)
        backup.writeBytes(original)
        assertEquals(ShimRetirement.Restored, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup, requireElf = false))
        assertArrayEquals(original, target.readBytes())
    }

    @Test fun restoresOnlyTheInstalledPackageVersionAndLeavesItsBackup() = withTree { root, target, backup ->
        target.writeText(shim); backup.writeBytes(image); packageMetadata(root, image)
        assertEquals(ShimRetirement.Restored, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup))
        assertArrayEquals(image, target.readBytes()); assertArrayEquals(image, backup.readBytes())
        assertTrue(target.canExecute())
    }

    @Test fun staleBackupDoesNotRestoreAnOlderProgramOrKeepTheBypass() = withTree { root, target, backup ->
        target.writeText(shim); backup.writeBytes(image)
        val newer = image.copyOf().apply { this[100] = 43 }; packageMetadata(root, newer)
        assertEquals(ShimRetirement.PackageRepairRequired, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup))
        assertFalse(target.exists()); assertArrayEquals(image, backup.readBytes())
    }

    @Test fun missingBackupDoesNotKeepTheBypass() = withTree { root, target, backup ->
        target.writeText(shim); packageMetadata(root, image)
        assertEquals(ShimRetirement.PackageRepairRequired, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup))
        assertFalse(target.exists())
    }

    @Test fun unownedLegacyShimIsRemovedButArbitraryUserProgramSurvives() = withTree { root, target, backup ->
        target.writeText(shim)
        assertEquals(ShimRetirement.Removed, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup))
        target.writeText("user program")
        assertEquals(ShimRetirement.Unchanged, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup))
        assertEquals("user program", target.readText())
    }

    @Test fun packageUpgradeAndRepeatPreserveTheRealProgramInode() = withTree { root, target, backup ->
        target.writeBytes(image); packageMetadata(root, image)
        val inode = Files.getAttribute(target.toPath(), "unix:ino")
        repeat(2) { assertEquals(ShimRetirement.Unchanged, retirePackageShim(root, "usr/bin/bwrap", "bubblewrap", shim, backup)) }
        assertEquals(inode, Files.getAttribute(target.toPath(), "unix:ino")); assertArrayEquals(image, target.readBytes())
    }

    @Test fun symlinksAndUserModifiedCompatibilityPathsAreNotDeleted() = withTree { _, target, _ ->
        val userFile = File(target.parentFile, "custom").apply { writeText(shim) }
        Files.createSymbolicLink(target.toPath(), userFile.toPath())
        removeExactShim(target, shim)
        assertTrue(Files.isSymbolicLink(target.toPath())); assertEquals(shim, userFile.readText())
        val managed = File(target.parentFile, "managed").apply { writeText(shim) }
        removeExactShim(managed, shim); assertFalse(managed.exists())
        managed.writeText("user modification"); removeExactShim(managed, shim); assertEquals("user modification", managed.readText())
    }
}
