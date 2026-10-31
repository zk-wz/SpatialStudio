package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Xfce preferred-terminal registration for the offline foot supplied by the APK. */
object TerminalDefaults {
    private const val HEADER = "# SpatialStudio-managed terminal defaults v1\n"
    private const val CHOICE = "TerminalEmulator=foot\n"
    private val helper = HEADER + "[Desktop Entry]\nVersion=1.0\nType=X-XFCE-Helper\n" +
        "Name=foot\nIcon=utilities-terminal\nStartupNotify=false\n" +
        "X-XFCE-Category=TerminalEmulator\nX-XFCE-Binaries=foot;\n" +
        "X-XFCE-Commands=%B;\nX-XFCE-CommandsWithParameter=%B -e %s;\n"

    @Synchronized fun ensureInstalled(root: File, home: File) {
        val target = directory(root, "usr/local/share/xfce4/helpers").resolve("foot.desktop")
        val previous = read(target)
        if (previous == null || previous.startsWith(HEADER)) publish(target, helper)
        val system = directory(root, "etc/xdg/xfce4").resolve("helpers.rc")
        addMissingChoice(system)
        // exo 4.20 without xfce4-mime-helper reads only the user's helpers.rc
        // and resolves its value as an executable. "foot" is both helper ID
        // and binary name, so the same selection supports both upstream paths.
        if (terminalChoice(read(system).orEmpty()) == "foot")
            addMissingChoice(directory(home, ".config/xfce4").resolve("helpers.rc"))
    }

    private fun addMissingChoice(file: File) {
        val previous = read(file)
        val lines = previous.orEmpty().lines()
        if (terminalChoice(previous.orEmpty()) != null) return
        // Insert before any named group: Xfce's preferred choices are ungrouped.
        val group = lines.indexOfFirst { it.trimStart().startsWith('[') }
        val updated = when {
            previous == null -> HEADER + CHOICE
            group < 0 -> previous + (if (previous.isNotEmpty() && !previous.endsWith('\n')) "\n" else "") + CHOICE
            else -> (lines.take(group) + CHOICE.trimEnd() + lines.drop(group)).joinToString("\n")
        }
        publish(file, updated)
    }

    private fun terminalChoice(content: String): String? = content.lineSequence()
        .takeWhile { !it.trimStart().startsWith('[') }
        .map(String::trim)
        .firstOrNull { !it.startsWith('#') && !it.startsWith(';') && '=' in it &&
            it.substringBefore('=').trim() == "TerminalEmulator" }
        ?.substringAfter('=')?.trim()

    private fun directory(base: File, relative: String): File {
        var path = base.toPath()
        require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "redirected terminal defaults root" }
        for (part in relative.split('/')) {
            path = path.resolve(part)
            if (!Files.exists(path, NOFOLLOW_LINKS)) Files.createDirectory(path)
            require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "redirected terminal defaults directory" }
        }
        return path.toFile()
    }

    private fun read(file: File): String? {
        if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) return null
        require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() <= 64 * 1024) {
            "invalid terminal defaults file"
        }
        return file.readText()
    }

    private fun publish(file: File, content: String) {
        if (read(file) == content) return
        val temporary = Files.createTempFile(checkNotNull(file.parentFile).toPath(), ".terminal-defaults-", ".tmp")
        try {
            if (Files.exists(file.toPath(), NOFOLLOW_LINKS))
                Files.copy(file.toPath(), temporary, REPLACE_EXISTING, COPY_ATTRIBUTES)
            else check(temporary.toFile().setReadable(true, false))
            temporary.toFile().writeText(content)
            Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
}
