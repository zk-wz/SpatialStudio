package com.zkwz.spatialstudio.catalog

data class WindowApplicationName(val name: String?, val source: String)
data class WindowLaunchName(val appId: String, val name: String, val terminal: Boolean)

/** Resolve display identity only. Never infer parents, process ownership or capabilities. */
object WindowApplicationResolver {
    fun resolve(appId: String?, executable: String?, entries: List<AppEntry>, launch: WindowLaunchName?): WindowApplicationName {
        val id = appId.orEmpty().removeSuffix(".desktop")
        val candidates = entries.filterNot { it.hidden }
        val exact = candidates.filter { it.appId == id || it.desktopId.removeSuffix(".desktop") == id }
            .distinctBy { it.desktopId }
        // A Terminal=true entry deliberately runs inside the terminal peer. A GUI
        // forked by an interactive terminal must use its own app_id/executable.
        if (launch != null && (id == launch.appId ||
                (launch.terminal && executable == "foot"))) {
            return WindowApplicationName(launch.name, "launch")
        }
        if (exact.size == 1) return WindowApplicationName(exact.single().name, "desktop-app-id")
        val byExecutable = candidates.filter { entry ->
            !entry.terminal && executable != null && listOfNotNull(entry.tryExec, entry.argv.firstOrNull())
                .any { it.substringAfterLast('/') == executable }
        }.distinctBy { it.desktopId }
        if (byExecutable.size == 1) return WindowApplicationName(byExecutable.single().name, "desktop-executable")
        if (launch != null && id.isEmpty() && executable != null && byExecutable.isEmpty()) {
            return WindowApplicationName(launch.name, "launch")
        }
        return WindowApplicationName(null, "fallback")
    }
}
