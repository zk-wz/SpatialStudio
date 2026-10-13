package com.zkwz.spatialstudio.catalog

/** APK-owned, version-bound data scope. No scripts, remote paths or display-name matching. */
data class ApplicationDataPolicy(
    val packageName: String,
    val packageVersions: Set<String>,
    val desktopIds: Set<String>,
    val homePaths: List<String>,
    val processPaths: List<String>,
) {
    init {
        require(packageName.matches(Regex("[a-z0-9][a-z0-9+._-]*")))
        require(packageVersions.isNotEmpty() && packageVersions.size <= 16)
        packageVersions.forEach { require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}"))) }
        require(desktopIds.isNotEmpty() && desktopIds.size <= 16)
        require(homePaths.isNotEmpty() && homePaths.size <= 16 && homePaths.distinct().size == homePaths.size)
        homePaths.forEach { require(validHomePath(it)) }
        require(processPaths.isNotEmpty() && processPaths.size <= 16)
        processPaths.forEach { require(it.startsWith("usr/") && validRelativePath(it.removeSuffix("/"))) }
    }

    fun matches(item: StoreItemSnapshot): Boolean = item.installed && item.source == StoreSource.DOWNLOAD &&
        item.desktopId in desktopIds && item.packageNames == setOf(packageName) && item.version in packageVersions

    companion object {
        fun validRelativePath(path: String): Boolean = path.length in 1..256 &&
            path.split('/').all { it.isNotEmpty() && it != "." && it != ".." &&
                it.none { c -> c.isISOControl() || c in "*?[]\\" } }

        fun validHomePath(path: String): Boolean = validRelativePath(path) &&
            setOf(".config/dconf", ".local/share/keyrings", ".cache/thumbnails", ".local/share/recently-used.xbel", ".config/xfce4").none { path == it || path.startsWith("$it/") } &&
            (path.startsWith(".config/") && path.count { it == '/' } >= 1 ||
                path.startsWith(".cache/") && path.count { it == '/' } >= 1 ||
                path.startsWith(".local/share/") && path.count { it == '/' } >= 2 ||
                path.startsWith(".local/state/") && path.count { it == '/' } >= 2 ||
                path.startsWith(".mozilla/") && path.count { it == '/' } >= 1 ||
                path in setOf(".vscode", ".mpv", ".imv", ".imv_config", ".gimp-3.2", ".gimp-3.0", ".gimp-2.10", ".gimp-2.8", ".gimp-2.6", ".gimp-2.4", ".gimp-2.2", ".gimp-2.0"))
    }
}
