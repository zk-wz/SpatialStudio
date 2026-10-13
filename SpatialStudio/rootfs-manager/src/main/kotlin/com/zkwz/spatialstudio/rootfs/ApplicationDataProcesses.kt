package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException

/** Checks real Host-UID processes, including helpers which no longer have a Wayland window. */
class ApplicationDataProcesses(private val proc: File = File("/proc")) {
    fun requireStopped(rootfs: File, executablePaths: List<String>) {
        val uid = Files.getAttribute(File(proc, "self").toPath(), "unix:uid")
        val base = rootfs.canonicalPath + "/"
        val directories = checkNotNull(proc.listFiles())
        check(directories.size <= 100_000)
        val deadline = System.nanoTime() + 15_000_000_000L
        for (directory in directories) {
            check(System.nanoTime() <= deadline)
            if (directory.name.toLongOrNull() == null) continue
            try {
                if (Files.getAttribute(directory.toPath(), "unix:uid") != uid) continue
                val exe = Files.readSymbolicLink(File(directory, "exe").toPath()).toString().removeSuffix(" (deleted)")
                fun matches(candidate: String, programName: Boolean = false): Boolean = executablePaths.any { path ->
                    val target = base + path
                    if (path.endsWith('/')) candidate.startsWith(target) || candidate.startsWith("/" + path)
                    else candidate == target || candidate == "/" + path || programName && candidate == path.substringAfterLast('/')
                }
                check(!matches(exe)) { "Application process is still running" }
                // Guest loaders and script interpreters carry the real program/helper
                // path in argv. Inspect bounded tokens in memory, never log them.
                if (exe.startsWith(base)) {
                    val tokens = File(directory, "cmdline").inputStream().use { input ->
                        val bytes = ByteArray(16384)
                        val count = input.read(bytes)
                        if (count <= 0) emptyList() else String(bytes, 0, count, Charsets.UTF_8).split('\u0000').take(16)
                    }
                    check(tokens.withIndex().none { matches(it.value, programName = it.index == 0) }) {
                        "Application process is still running"
                    }
                }
            } catch (_: NoSuchFileException) { /* Process exited during the bounded scan. */ }
        }
    }
}
