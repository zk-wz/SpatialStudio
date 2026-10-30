package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Standard XDG application metadata for real host-backed launchers, separate from pacman files. */
object HostApplications {
    const val DATA_DIRECTORY = "/usr/local/share/spatialstudio/host-apps"
    private const val ID = "spatialstudio-player.desktop"
    private val mimeTypes = listOf("video/mp4", "video/x-m4v", "video/x-matroska", "video/webm", "video/quicktime")

    @Synchronized
    fun ensureInstalled(root: File) {
        fun directory(relative: String): File {
            var path = root.toPath()
            require(Files.isDirectory(path, NOFOLLOW_LINKS))
            for (part in relative.split('/')) {
                path = path.resolve(part)
                if (!Files.exists(path, NOFOLLOW_LINKS)) Files.createDirectory(path)
                require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "redirected host application directory" }
            }
            return path.toFile()
        }
        val binary = directory("usr/local/bin").resolve("spatial-host-open").toPath()
        if (Files.exists(binary, NOFOLLOW_LINKS)) {
            require(Files.isSymbolicLink(binary) && Files.readSymbolicLink(binary).toString() == "/sbin/guest-init") {
                "host application launcher path occupied"
            }
        } else Files.createSymbolicLink(binary, File("/sbin/guest-init").toPath())
        val applications = directory(DATA_DIRECTORY.removePrefix("/") + "/applications")
        val desktop = "# SpatialStudio-managed\n[Desktop Entry]\nType=Application\nName=SpatialStudio Player\nName[zh_CN]=SpatialStudio播放器\nExec=/usr/local/bin/spatial-host-open com.zkwz.spatialstudio.player %f\nTryExec=/usr/local/bin/spatial-host-open\nIcon=video-x-generic\nTerminal=false\nStartupNotify=false\nCategories=AudioVideo;Video;Player;\nMimeType=${mimeTypes.joinToString(";")};\n"
        writeManaged(File(applications, ID), desktop)
        writeManaged(File(applications, "spatialstudio-files.desktop"), "# SpatialStudio-managed\n[Desktop Entry]\nType=Application\nName=File Manager\nName[zh_CN]=文件管理器\nExec=/usr/local/bin/spatial-host-open com.zkwz.spatialstudio.files %f\nTryExec=/usr/local/bin/spatial-host-open\nIcon=system-file-manager\nTerminal=false\nStartupNotify=false\nCategories=System;FileManager;\nMimeType=inode/directory;\n")
        // This XDG directory contains APK-owned Host entries and version-bound
        // guest desktop overrides. Its standard
        // MIME cache never overwrites a package's or user's associations/cache.
        DesktopIntegration.refreshCache(applications)
    }

    private fun writeManaged(target: File, content: String, generated: Boolean = false) {
        if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) { "redirected host application metadata" }
            val previous = target.readText()
            if (previous == content) return
            // Normal desktop-file-utils may regenerate this disposable cache
            // without our comment. It must not make the next session unstartable.
            require(generated || previous.startsWith("# SpatialStudio-managed\n")) { "host application metadata path occupied" }
        }
        val temporary = Files.createTempFile(checkNotNull(target.parentFile).toPath(), ".host-app-", ".tmp")
        try {
            temporary.toFile().writeText(content)
            check(temporary.toFile().setReadable(true, false))
            Files.move(temporary, target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
}
