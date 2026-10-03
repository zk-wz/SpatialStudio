package com.zkwz.spatialstudio.catalog

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Merges builtin terminal + curated APK manifest + scanned .desktop files
 * with AppStream metadata and the ARM package name list.
 * Pure JVM: callers inject rootfs/home/user-config paths.
 */
data class ProjectListing(val components: List<StoreComponent>, val error: String?, val releaseId: String)

class CatalogStore(
    private val rootfsDir: () -> File,
    private val homeDir: () -> File,
    private val userConfigFile: () -> File,
    private val curatedJson: () -> String = { readClasspathCurated() },
    private val inputCapabilitiesJson: () -> String = { readClasspathInputCapabilities() },
    private val appStreamXmlDir: () -> File = { File(rootfsDir(), "usr/share/swcatalog/xml") },
    private val armSyncNamesFile: () -> File = {
        File(rootfsDir(), "usr/local/share/spatialdesktop/arm-sync-names-v1.txt")
    },
    private val locale: () -> String = { "zh_CN" },
    private val projectListing: (() -> ProjectListing)? = null,
    private val acquireRootfsUse: () -> AutoCloseable? = { AutoCloseable {} },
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

    private val storeState = MutableStateFlow(StoreCatalogSnapshot.EMPTY)
    val store: StateFlow<StoreCatalogSnapshot> = storeState.asStateFlow()

    /** Refresh on an IO dispatcher; never resolve a card through appId aliases. */
    @Synchronized
    fun resolveInstalledLauncher(selection: StoreItemSnapshot): AppEntry? {
        if (!selection.installed || !selection.launchable || selection.action != StoreAction.OPEN) return null
        val current = refresh()
        return StoreLaunchResolver.resolve(selection, storeState.value, current)
    }

    @Synchronized
    fun refresh(): CatalogSnapshot {
        val lease = checkNotNull(acquireRootfsUse()) { "rootfs maintenance in progress" }
        return lease.use { refreshWithAccess() }
    }

    /** Old entries cannot survive a failed refresh after the underlying system tree was replaced. */
    @Synchronized
    fun refreshAfterRootfsChange(): CatalogSnapshot {
        val nextGeneration = snapshot.generation + 1
        snapshot = CatalogSnapshot(emptyList(), emptyList(), nextGeneration)
        storeState.value = StoreCatalogSnapshot.EMPTY.copy(
            generation = storeState.value.generation.copy(localDbGeneration = nextGeneration, desktopGeneration = nextGeneration),
            catalogError = "Linux 环境已变更，应用目录等待刷新",
        )
        return refresh()
    }

    private fun refreshWithAccess(): CatalogSnapshot {
        val builtin = listOf(builtinTerminal())
        val project = projectListing?.invoke()
        val curated = loadCurated().map { if (project != null) it.copy(validation = ValidationStatus.UNVERIFIED) else it }
        val discovered = scanDesktops()
        val user = loadUserEntries()
        val byId = LinkedHashMap<String, AppEntry>()
        for (e in discovered + curated + user + builtin) {
            byId[e.desktopId] = e
        }
        val all = byId.values.toList()
        val installed = all.filter { entry ->
            val visible = entry.hidden.not() && entry.noDisplay.not()
            visible && (
                entry.source == AppSource.BUILTIN ||
                    entry.source == AppSource.USER ||
                    desktopExists(entry) ||
                    entry.source == AppSource.DISCOVERED
                )
        }
        val localeTag = locale()
        val parsed = if (project != null) AppStreamParseResult(project.components, project.error)
            else AppStreamParser.parseDirectory(appStreamXmlDir())
        val armNames = if (project != null) project.components.flatMap { it.packageNames }.toSet()
            else loadArmNames(armSyncNamesFile())
        val generation = CatalogGeneration(
            rootfsVersion = rootfsDir().name,
            metadataHash = project?.releaseId ?: hashMetadata(appStreamXmlDir()),
            localDbGeneration = snapshot.generation + 1,
            syncIndexGeneration = armSyncNamesFile().let { if (it.isFile) it.lastModified() else 0L },
            desktopGeneration = snapshot.generation + 1,
            locale = localeTag,
            compatibilityVersion = "2",
        )
        val catalogAvailable = parsed.error == null
        val storeSnap = StoreMerger.merge(
            components = parsed.components,
            armNames = armNames,
            launchers = installed,
            curated = curated,
            locale = localeTag,
            generation = generation,
            catalogAvailable = catalogAvailable,
            catalogError = parsed.error,
        )
        storeState.value = storeSnap

        val discover = curated.filter { c ->
            val storeItem = storeSnap.discover.firstOrNull { item ->
                item.appId == c.appId || item.desktopId == c.desktopId ||
                    (c.packageName != null && c.packageName in item.packageNames)
            }
            if (storeItem != null) {
                storeItem.installed.not()
            } else {
                installed.none { it.appId == c.appId }
            }
        }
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
        val desktopFile = listOf(
            File(rootfsDir(), "usr/share/applications/${entry.desktopId}"),
            File(rootfsDir(), "usr/local/share/applications/${entry.desktopId}"),
            File(homeDir(), ".local/share/applications/${entry.desktopId}"),
        ).any { it.isFile }
        if (desktopFile) return true
        fun guestBinary(path: String): File? {
            // Host-staged /usr/local/bin wrappers exist before the package is
            // installed; they must not mark curated cards as installed.
            if (path.startsWith("/usr/local/bin/")) return null
            return if (path.startsWith("/")) {
                File(rootfsDir(), path.removePrefix("/"))
            } else {
                File(rootfsDir(), "usr/bin/$path")
            }
        }
        val tryExec = entry.tryExec
        if (!tryExec.isNullOrBlank()) {
            val f = guestBinary(tryExec) ?: return false
            return f.isFile
        }
        val bin = entry.argv.firstOrNull() ?: return false
        if (!bin.startsWith("/")) return true
        val f = guestBinary(bin) ?: return false
        return f.isFile
    }

    private fun desktopOwners(): Map<String, String> {
        val local = File(rootfsDir(), "var/lib/pacman/local")
        val result = HashMap<String, String>()
        for (dir in local.listFiles().orEmpty().take(10000)) {
            if (!dir.isDirectory) continue
            val files = File(dir, "files"); val desc = File(dir, "desc")
            if (!files.isFile || !desc.isFile || files.length() > 16*1024*1024 || desc.length() > 1024*1024) continue
            val lines = desc.readLines(); val nameIndex = lines.indexOf("%NAME%")
            val name = lines.getOrNull(nameIndex+1)?.takeIf { nameIndex >= 0 && it.matches(Regex("[a-zA-Z0-9@._+-]+")) } ?: continue
            files.useLines { paths -> paths.filter { it.endsWith(".desktop") }.forEach { result[it] = name } }
        }
        return result
    }

    private fun scanDesktops(): List<AppEntry> {
        val dirs = listOf(
            File(rootfsDir(), "usr/share/applications"),
            File(rootfsDir(), "usr/local/share/applications"),
            File(homeDir(), ".local/share/applications"),
        )
        val out = ArrayList<AppEntry>()
        val owners = desktopOwners()
        val localeTag = locale()
        for (dir in dirs) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".desktop") } ?: continue
            for (f in files.sortedBy { it.name }) {
                val text = runCatching { f.readText() }.getOrNull() ?: continue
                val parsed = DesktopEntryParser.parse(f.name, text, localeTag) ?: continue
                val source = if (dir.absolutePath.contains("${File.separator}.local${File.separator}")) {
                    AppSource.USER
                } else {
                    AppSource.DISCOVERED
                }
                val relative = f.toPath().toAbsolutePath().normalize().let { path ->
                val root = rootfsDir().toPath().toAbsolutePath().normalize()
                if (path.startsWith(root)) root.relativize(path).toString() else null
            }
            val owner = relative?.let { owners[it] }
            out += parsed.copy(source = source, packageName = owner ?: parsed.packageName)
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
                ?: return "{\"schemaVersion\":1,\"apps\":[]}"
            return stream.bufferedReader().use { it.readText() }
        }

        private fun readClasspathInputCapabilities(): String {
            val stream = CatalogStore::class.java.classLoader.getResourceAsStream("input-capabilities.json")
                ?: return "{\"schemaVersion\":1,\"apps\":[]}"
            return stream.bufferedReader().use { it.readText() }
        }

        internal fun loadArmNames(file: File): Set<String> {
            if (file.isFile.not()) return emptySet()
            return file.readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.startsWith("#").not() }
                .toSet()
        }

        private fun hashMetadata(dir: File): String {
            if (dir.isDirectory.not()) return ""
            val md = MessageDigest.getInstance("SHA-256")
            dir.listFiles { f -> f.isFile }
                ?.sortedBy { it.name }
                ?.forEach { f ->
                    md.update(f.name.toByteArray())
                    md.update(f.length().toString().toByteArray())
                    md.update(f.lastModified().toString().toByteArray())
                }
            return md.digest().joinToString("") { b -> "%02x".format(b) }
        }
    }
}
