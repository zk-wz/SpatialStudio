package com.zkwz.spatialstudio.download

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Older releases moved private downloads here. Never create, modify or remove shared files. */
class SharedArtifactDirectory(private val root: File, private val permitted: () -> Boolean) {
    private val completed = Regex("(?:[a-f0-9]{16}\\.)?[a-f0-9-]{36}\\.artifact")

    fun open(artifact: Artifact): InputStream? {
        if (!permitted() || !root.isDirectory || root.canonicalFile != root.absoluteFile) return null
        val prefix = "${artifact.sha256}.${artifact.size}."
        val file = root.listFiles { _, name -> name.startsWith(prefix) && completed.matches(name.substring(prefix.length)) }
            ?.asSequence()
            ?.filter { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) && it.length() == artifact.size }
            ?.maxByOrNull { it.lastModified() } ?: return null
        return Files.newInputStream(file.toPath(), NOFOLLOW_LINKS)
    }
}
