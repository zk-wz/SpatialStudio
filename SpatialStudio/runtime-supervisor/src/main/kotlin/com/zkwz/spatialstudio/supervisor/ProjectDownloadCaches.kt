package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.nio.file.Files

/** Retire only managed release caches after the previous package writer has stopped. */
internal object ProjectDownloadCaches {
    fun retire(root: File, release: String) {
        require(release.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")))
        val parent = File(root, "usr/local/share/spatialdesktop/appcenter")
        var ancestor: File? = parent
        while (ancestor != null && ancestor != root) {
            require(!Files.isSymbolicLink(ancestor.toPath()))
            ancestor = ancestor.parentFile
        }
        require(ancestor == root)
        for (kind in listOf("repos", "bundles")) {
            val caches = File(parent, kind)
            require(!Files.isSymbolicLink(caches.toPath()))
            caches.listFiles()?.filter { it.name != release }?.forEach { old ->
                require(old.name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")) && !Files.isSymbolicLink(old.toPath()))
                // walk defaults to NOFOLLOW_LINKS: a link inside a retired cache is deleted as a link.
                Files.walk(old.toPath()).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
                }
            }
        }
    }
}
