package com.zkwz.spatialstudio.catalog

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Merges builtin terminal + curated APK manifest + scanned .desktop files.
 * Pure JVM: callers inject rootfs/home/user-config paths.
 */
class CatalogStore(
    private val rootfsDir: () -> File,
    private val homeDir: () -> File,
    private val userConfigFile: () -> File,
    private val curatedJson: () -> String = { readClasspathCurated() },
    private val inputCapabilitiesJson: () -> String = { readClasspathInputCapabilities() },
) {
    private val curatedEntries: List<AppEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        parseCurated()
    }
    private val inputCapabilities: Map<String, BackBehavior> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        parseInputCapabilities()
    }

    @Volatile
    var snapshot: CatalogSnapshot = CatalogSnapshot(emptyList(), emptyList(), 0)
        private set

    fun refresh(): CatalogSnapshot {
        val builtin = listOf(builtinTerminal())
        val curated = loadCurated()
        val discovered = scanDesktops()
        val user = loadUserEntries()
        val byId = LinkedHashMap<String, AppEntry>()
        for (e in discovered + curated + user + builtin) {
            byId[e.desktopId] = e
        }
        val all = byId.values.toList()
        val installed = all.filter {
            !it.hidden && !it.noDisplay && (it.source == AppSource.BUILTIN || it.source == AppSource.USER || desktopExists(it) || it.source == AppSource.DISCOVERED)
        }
        val discover = curated.filter { c -> installed.none { it.appId == c.appId } }
        val next = CatalogSnapshot(
            installed = installed.sortedBy { it.name.lowercase() },
            discover = discover,
            generation = snapshot.generation + 1,
        )
        snapshot = next
        return next
    }

    fun addUserEntry(entry: AppEntry): AppEntry {
        val file = userConfigFile()
        file.parentFile?.mkdirs()
        val arr = if (file.isFile) JSONArray(file.readText()) else JSONArray()
        val obj = JSONObject()
            .put("appId", entry.appId)
            .put("desktopId", entry.desktopId)
            .put("name", entry.name)
            .put("argv", JSONArray(entry.argv))
            .put("terminal", entry.terminal)
            .put("backend", entry.backend.name)
        entry.backBehavior?.let { obj.put("backBehavior", it.wireValue) }
        arr.put(obj)
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(file)
        return refresh().installed.first { it.appId == entry.appId }
    }

    /**
     * Resolve a Wayland app_id to its explicit Back contract. Desktop/user and
     * curated declarations override the shared compatibility registry. The
     * registry is available before App Center refresh and is deliberately
     * independent of whether an application is curated or merely test-supplied.
     */
    fun backBehaviorForAppId(appId: String): BackBehavior {
        val active = snapshot.installed.asSequence() + snapshot.discover.asSequence()
        return active.firstNotNullOfOrNull { entry ->
            entry.backBehavior.takeIf { entry.appId == appId }
        }
            ?: curatedEntries.firstNotNullOfOrNull { entry ->
                entry.backBehavior.takeIf { entry.appId == appId }
            }
            ?: inputCapabilities[appId]
            ?: BackBehavior.PICO_SYSTEM
    }

    private fun desktopExists(entry: AppEntry): Boolean {
        if (entry.source == AppSource.BUILTIN) return File(rootfsDir(), "usr/bin/foot").isFile
        val tryExec = entry.tryExec
        if (!tryExec.isNullOrBlank()) {
            val f = if (tryExec.startsWith("/")) File(rootfsDir(), tryExec.removePrefix("/")) else File(rootfsDir(), "usr/bin/$tryExec")
            return f.isFile
        }
        val bin = entry.argv.firstOrNull() ?: return false
        return if (bin.startsWith("/")) File(rootfsDir(), bin.removePrefix("/")).isFile else true
    }

    private fun scanDesktops(): List<AppEntry> {
        val dirs = listOf(
            File(rootfsDir(), "usr/share/applications"),
            File(rootfsDir(), "usr/local/share/applications"),
            File(homeDir(), ".local/share/applications"),
        )
        val out = ArrayList<AppEntry>()
        for (dir in dirs) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".desktop") } ?: continue
            for (f in files.sortedBy { it.name }) {
                val text = runCatching { f.readText() }.getOrNull() ?: continue
                val parsed = DesktopEntryParser.parse(f.name, text) ?: continue
                val source = if (dir.absolutePath.contains("${File.separator}.local${File.separator}")) {
                    AppSource.USER
                } else {
                    AppSource.DISCOVERED
                }
                out += parsed.copy(source = source)
            }
        }
        return out
    }

    private fun loadCurated(): List<AppEntry> = curatedEntries

    private fun parseCurated(): List<AppEntry> {
        val json = runCatching { JSONObject(curatedJson()) }.getOrElse { return emptyList() }
        val apps = json.optJSONArray("apps") ?: return emptyList()
        val out = ArrayList<AppEntry>(apps.length())
        for (i in 0 until apps.length()) {
            val o = apps.getJSONObject(i)
            val argvJson = o.optJSONArray("execOverride") ?: JSONArray()
            val argv = (0 until argvJson.length()).map { argvJson.getString(it) }
            val catsJson = o.optJSONArray("categories") ?: JSONArray()
            out += AppEntry(
                appId = o.getString("appId"),
                desktopId = o.getString("desktopId"),
                source = AppSource.CURATED,
                name = o.getString("name"),
                comment = o.optString("comment"),
                icon = o.optString("icon"),
                argv = argv,
                workingDir = null,
                env = emptyMap(),
                terminal = false,
                backend = when (o.optString("backend")) {
                    "xwayland-required" -> BackendPolicy.XWAYLAND_REQUIRED
                    "unsupported" -> BackendPolicy.UNSUPPORTED
                    "auto" -> BackendPolicy.AUTO
                    else -> BackendPolicy.NATIVE_WAYLAND
                },
                validation = when (o.optString("validation")) {
                    "incompatible" -> ValidationStatus.INCOMPATIBLE
                    "unverified" -> ValidationStatus.UNVERIFIED
                    else -> ValidationStatus.VERIFIED
                },
                multiInstance = true,
                backgroundAllowed = false,
                packageName = o.optString("packageName").ifEmpty { null },
                categories = (0 until catsJson.length()).map { catsJson.getString(it) },
                noDisplay = false,
                hidden = false,
                tryExec = argv.firstOrNull(),
                backBehavior = BackBehavior.fromOptionalWireValue(o.optString("backBehavior")),
            )
        }
        return out
    }

    private fun loadUserEntries(): List<AppEntry> {
        val file = userConfigFile()
        if (!file.isFile) return emptyList()
        val arr = runCatching { JSONArray(file.readText()) }.getOrElse { return emptyList() }
        val out = ArrayList<AppEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val argvJson = o.optJSONArray("argv") ?: continue
            val argv = (0 until argvJson.length()).map { argvJson.getString(it) }
            if (ExecParser.parse(argv.joinToString(" ")).isFailure && argv.isEmpty()) continue
            out += AppEntry(
                appId = o.getString("appId"),
                desktopId = o.optString("desktopId", o.getString("appId") + ".desktop"),
                source = AppSource.USER,
                name = o.optString("name", o.getString("appId")),
                comment = "",
                icon = o.optString("icon"),
                argv = argv,
                workingDir = o.optString("workingDir").ifEmpty { null },
                env = emptyMap(),
                terminal = o.optBoolean("terminal"),
                backend = runCatching { BackendPolicy.valueOf(o.optString("backend", "AUTO")) }
                    .getOrDefault(BackendPolicy.AUTO),
                validation = ValidationStatus.UNVERIFIED,
                multiInstance = true,
                backgroundAllowed = false,
                packageName = null,
                categories = emptyList(),
                noDisplay = o.optBoolean("hidden"),
                hidden = false,
                tryExec = argv.firstOrNull(),
                backBehavior = BackBehavior.fromOptionalWireValue(o.optString("backBehavior")),
            )
        }
        return out
    }

    private fun parseInputCapabilities(): Map<String, BackBehavior> {
        val json = runCatching { JSONObject(inputCapabilitiesJson()) }.getOrElse { return emptyMap() }
        val apps = json.optJSONArray("apps") ?: return emptyMap()
        val out = LinkedHashMap<String, BackBehavior>()
        for (i in 0 until apps.length()) {
            val entry = apps.optJSONObject(i) ?: continue
            val appId = entry.optString("appId").takeIf { it.isNotBlank() } ?: continue
            val behavior = BackBehavior.fromOptionalWireValue(entry.optString("backBehavior")) ?: continue
            out[appId] = behavior
        }
        return out
    }

    companion object {
        fun builtinTerminal(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.terminal",
            desktopId = "spatialdesktop-terminal.desktop",
            source = AppSource.BUILTIN,
            name = "终端",
            comment = "foot Wayland 终端（每次点击新窗口）",
            icon = "utilities-terminal",
            argv = listOf("/usr/bin/foot", "--app-id=com.zkwz.spatialstudio.terminal"),
            workingDir = "/home/spatialdesktop",
            env = mapOf(
                "WAYLAND_DISPLAY" to "wayland-0",
                "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
            ),
            terminal = false,
            backend = BackendPolicy.NATIVE_WAYLAND,
            validation = ValidationStatus.VERIFIED,
            multiInstance = true,
            backgroundAllowed = false,
            packageName = "foot",
            categories = listOf("System", "TerminalEmulator"),
            noDisplay = false,
            hidden = false,
            tryExec = "/usr/bin/foot",
        )

        private fun readClasspathCurated(): String {
            val stream = CatalogStore::class.java.classLoader.getResourceAsStream("curated-catalog.json")
                ?: return """{"schemaVersion":1,"apps":[]}"""
            return stream.bufferedReader().use { it.readText() }
        }

        private fun readClasspathInputCapabilities(): String {
            val stream = CatalogStore::class.java.classLoader.getResourceAsStream("input-capabilities.json")
                ?: return """{"schemaVersion":1,"apps":[]}"""
            return stream.bufferedReader().use { it.readText() }
        }
    }
}
