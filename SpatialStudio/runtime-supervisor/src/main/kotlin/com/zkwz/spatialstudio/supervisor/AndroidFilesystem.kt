package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths

/** A view of the host namespace; Android still checks the real app UID for every operation. */
object AndroidFilesystem {
    const val ROOT = "/mnt/android"
    const val SHARED = "/mnt/shared"
    const val SHARED_TARGET = "$ROOT/sdcard"
    const val ROOT_BIND = "/:$ROOT"

    internal fun prepare(rootfs: File) {
        // Keep host absolute symlinks within one PRoot binding. A second asymmetric
        // storage bind breaks PRoot's same-binding translation of /sdcard aliases.
        val entry = File(rootfs, SHARED.removePrefix("/")).toPath()
        Files.createDirectories(entry.parent)
        if (Files.exists(entry, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isSymbolicLink(entry) || Files.readSymbolicLink(entry) != Paths.get(SHARED_TARGET)) {
                throw IOException("$SHARED is occupied; existing user entry was preserved")
            }
        } else {
            Files.createSymbolicLink(entry, Paths.get(SHARED_TARGET))
        }
    }
}
