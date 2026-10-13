package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ApplicationDataProcessesTest {
    @Test fun helpersAndProotInterpretedProgramsBlockCleanup() {
        val base = Files.createTempDirectory(File("build/tmp/application-data-tests").apply { mkdirs() }.toPath(), "data-processes-").toAbsolutePath().toFile()
        try {
            val proc = File(base, "proc").apply { mkdirs() }; File(proc, "self").mkdir()
            val root = File(base, "rootfs").apply { mkdirs() }
            val process = File(proc, "17").apply { mkdirs() }
            val exe = File(process, "exe").toPath()
            Files.createSymbolicLink(exe, File(root, "usr/lib/fixture/helper").toPath())
            try { ApplicationDataProcesses(proc).requireStopped(root, listOf("usr/lib/fixture/")); fail() }
            catch (_: IllegalStateException) { }
            Files.delete(exe)
            Files.createSymbolicLink(exe, File(root, "usr/lib/ld-linux-aarch64.so.1").toPath())
            File(process, "cmdline").writeBytes("ld-linux\u0000/usr/bin/fixture\u0000".toByteArray())
            try { ApplicationDataProcesses(proc).requireStopped(root, listOf("usr/bin/fixture")); fail() }
            catch (_: IllegalStateException) { }
            ApplicationDataProcesses(proc).requireStopped(root, listOf("usr/bin/other"))
            Files.delete(exe)
            Files.createSymbolicLink(exe, File(root, "usr/bin/python3").toPath())
            File(process, "cmdline").writeBytes("python3\u0000/usr/lib/fixture/helper.py\u0000".toByteArray())
            try { ApplicationDataProcesses(proc).requireStopped(root, listOf("usr/lib/fixture/")); fail() }
            catch (_: IllegalStateException) { }
            File(process, "cmdline").writeBytes("python3\u0000unrelated.py\u0000fixture\u0000".toByteArray())
            ApplicationDataProcesses(proc).requireStopped(root, listOf("usr/bin/fixture"))
        } finally { base.deleteRecursively() }
    }
}
