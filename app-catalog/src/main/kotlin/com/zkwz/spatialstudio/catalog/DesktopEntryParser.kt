package com.zkwz.spatialstudio.catalog

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.util.Locale

/**
 * Desktop Entry 1.5 subset used by the app center. Parses the `[Desktop Entry]`
 * group only (actions are recorded but not launched in MVP).
 */
object DesktopEntryParser {
    const val MAX_FILE_CHARS = 64 * 1024

    fun parse(desktopId: String, text: String, locale: String = "zh_CN"): AppEntry? {
        if (text.length > MAX_FILE_CHARS) return null
        return try {
            parseInner(desktopId, text, locale)
        } catch (_: CatalogException) {
            null
        }
    }

    /** NoDisplay hides launcher cards, not MIME handlers; desktop environment exclusions still apply. */
    internal fun fileHandlerAllowed(text: String): Boolean {
        val group = firstGroup(text, "Desktop Entry") ?: return false
        val current = setOf("SpatialDesktop", "PICO")
        val only = group["OnlyShowIn"].orEmpty().split(';').filter(String::isNotEmpty)
        val excluded = group["NotShowIn"].orEmpty().split(';').any { it in current }
        if (excluded || only.isNotEmpty() && only.none { it in current }) return false
        return !group["NoDisplay"].equals("true", true) || group["MimeType"].orEmpty().split(';').any { it.matches(Regex("[a-z0-9][a-z0-9.+-]*/[a-z0-9.+-]+")) }
    }

    private fun parseInner(desktopId: String, text: String, locale: String): AppEntry? {
        val group = firstGroup(text, "Desktop Entry") ?: return null
        if (group["Type"] != "Application") return null
        if (group["Hidden"].equals("true", ignoreCase = true)) {
            return entry(desktopId, group, locale, hidden = true)
        }
        val exec = group["Exec"] ?: return null
        val argv = ExecParser.parse(exec).getOrElse { return null }
        val terminal = group["Terminal"].equals("true", ignoreCase = true)
        val wrapped = if (terminal) ExecParser.wrapTerminal(argv) else argv
        val onlyShow = group["OnlyShowIn"]?.split(';')?.filter { it.isNotEmpty() }.orEmpty()
        val notShow = group["NotShowIn"]?.split(';')?.filter { it.isNotEmpty() }.orEmpty()
        val currentDesktops = setOf("SpatialDesktop", "PICO")
        // Preserve the identity even when excluded so a lower-priority entry
        // cannot reappear after the user has overridden it.
        val noDisplay = group["NoDisplay"].equals("true", ignoreCase = true) ||
            (onlyShow.isNotEmpty() && onlyShow.none { it in currentDesktops }) ||
            notShow.any { it in currentDesktops }
        return entry(
            desktopId, group, locale,
            argv = wrapped,
            terminal = terminal,
            noDisplay = noDisplay,
            hidden = false,
        )
    }

    private fun entry(
        desktopId: String,
        group: Map<String, String>,
        locale: String,
        argv: List<String> = emptyList(),
        terminal: Boolean = false,
        noDisplay: Boolean = false,
        hidden: Boolean = false,
    ): AppEntry {
        val name = localized(group, "Name", locale) ?: desktopId
        val comment = localized(group, "Comment", locale).orEmpty()
        val categories = group["Categories"]?.split(';')?.filter { it.isNotEmpty() }.orEmpty()
        val dbus = group["DBusActivatable"].equals("true", ignoreCase = true)
        val backend = inferBackend(group, argv)
        return AppEntry(
            appId = desktopId.removeSuffix(".desktop"),
            desktopId = if (desktopId.endsWith(".desktop")) desktopId else "$desktopId.desktop",
            source = AppSource.DISCOVERED,
            name = name,
            comment = comment,
            icon = group["Icon"].orEmpty(),
            argv = argv,
            workingDir = group["Path"]?.takeIf { it.isNotBlank() && !it.contains("..") },
            env = emptyMap(),
            terminal = terminal,
            backend = backend,
            validation = if (dbus && argv.isEmpty()) ValidationStatus.INCOMPATIBLE else ValidationStatus.UNVERIFIED,
            multiInstance = !group["SingleMainWindow"].equals("true", ignoreCase = true),
            backgroundAllowed = false,
            packageName = null,
            categories = categories,
            noDisplay = noDisplay,
            hidden = hidden,
            tryExec = group["TryExec"],
            managedAppImage = group["X-SpatialStudio-AppImage"] == "true",
            appImageVersion = group["X-AppImage-Version"]?.takeIf(String::isNotBlank),
        )
    }

    private fun inferBackend(group: Map<String, String>, argv: List<String>): BackendPolicy {
        val expl = group["X-SpatialDesktop-Backend"]?.lowercase(Locale.ROOT)
        if (expl == "xwayland") return BackendPolicy.XWAYLAND_REQUIRED
        if (expl == "unsupported") return BackendPolicy.UNSUPPORTED
        if (expl == "wayland") return BackendPolicy.NATIVE_WAYLAND
        val program = argv.firstOrNull()?.substringAfterLast('/').orEmpty()
        if (program == "foot") return BackendPolicy.NATIVE_WAYLAND
        return BackendPolicy.AUTO
    }

    private fun localized(group: Map<String, String>, key: String, locale: String): String? {
        val lang = locale.substringBefore('_')
        return group["$key[$locale]"] ?: group["$key[$lang]"] ?: group[key]
    }

    internal fun firstGroup(text: String, name: String): Map<String, String>? {
        val map = LinkedHashMap<String, String>()
        var inGroup = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#') || line.startsWith(';')) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                if (inGroup) break
                inGroup = line.substring(1, line.length - 1) == name
                continue
            }
            if (!inGroup) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim()
            val v = line.substring(eq + 1).trim()
            if (k.length > 256 || v.length > 8192) {
                throw CatalogException(ErrorCode.CATALOG_PARSE_FAILED, "field too long")
            }
            map.putIfAbsent(k, v)
        }
        return map.takeIf { it.isNotEmpty() }
    }
}
