package com.zkwz.spatialstudio.catalog

import java.io.File

/** Bounded raster lookup for local desktop Icon keys, independent of remote metadata. */
object DesktopIconResolver {
    fun resolve(root: File, home: File, icon: String, guestHome: String = com.zkwz.spatialstudio.runtime.api.GuestAccount.read(root)?.home ?: "/home"): File? {
        if (icon.isBlank() || icon.length > 512 || '\u0000' in icon || ".." in icon.split('/')) return null
        fun homeFile(relative: String): File? {
            return runCatching {
                val base = home.canonicalFile.toPath()
                File(home, relative).canonicalFile.takeIf { it.toPath().startsWith(base) }
            }.getOrNull()
        }
        fun readable(file: File?): File? = file?.takeIf {
            it.isFile && it.length() in 1..(2L * 1024 * 1024) &&
                it.extension.lowercase() in setOf("png", "jxl")
        }
        if (icon.startsWith("/")) {
            val file = if (icon.startsWith("$guestHome/")) {
                homeFile(icon.removePrefix("$guestHome/"))
            } else guestCatalogFile(root, icon)
            return readable(file)
        }
        if ('/' in icon || !icon.matches(Regex("[A-Za-z0-9._+-]+"))) return null
        val names = if (icon.endsWith(".png") || icon.endsWith(".jxl")) listOf(icon) else listOf("$icon.png", "$icon.jxl")
        val directories = buildList {
            for (size in listOf(512, 256, 128, 96, 64, 48, 32, 24, 16)) {
                add(".local/share/icons/hicolor/${size}x$size/apps")
                add(".icons/hicolor/${size}x$size/apps")
            }
            add(".local/share/icons"); add(".icons")
        }
        for (directory in directories) for (name in names) readable(homeFile("$directory/$name"))?.let { return it }
        for (size in listOf(512, 256, 128, 96, 64, 48, 32, 24, 16)) {
            for (name in names) readable(guestCatalogFile(root, "usr/share/icons/hicolor/${size}x$size/apps/$name"))?.let { return it }
        }
        for (directory in listOf("usr/local/share/pixmaps", "usr/share/pixmaps", "usr/share/icons")) {
            for (name in names) readable(guestCatalogFile(root, "$directory/$name"))?.let { return it }
        }
        return null
    }
}
