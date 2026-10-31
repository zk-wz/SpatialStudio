package com.zkwz.spatialstudio.catalog

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Merges builtin terminal + curated APK manifest + scanned .desktop files
 * with the build-time application manifest. Browsing never contacts a server.
 * Pure JVM: callers inject rootfs/home/user-config paths.
 */
class CatalogStore(
    private val rootfsDir: () -> File,
    private val homeDir: () -> File,
    private val userConfigFile: () -> File,
    private val curatedJson: () -> String = { readClasspathCurated() },
    private val inputCapabilitiesJson: () -> String = { readClasspathInputCapabilities() },
    private val locale: () -> String = { "zh_CN" },
    private val acquireRootfsUse: () -> AutoCloseable? = { AutoCloseable {} },
) {
    private val clientDocument by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { JSONObject(curatedJson()) }
    private val curatedEntries: List<AppEntry> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        parseCurated()
    }
    private val presentations: List<StorePresentation> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val rows = clientDocument.optJSONArray("presentations") ?: JSONArray()
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            StorePresentation(row.getString("desktopId"), row.getString("packageName"), row.getString("version"),
                row.getString("summary"), row.getString("usageInstructions"), row.optString("description"),
                row.optString("name"), row.optBoolean("communityClient", false),
                row.optJSONObject("softwareVersions")?.let { versions ->
                    versions.keys().asSequence().associateWith { versions.getString(it) }
                }.orEmpty(), notice = row.optString("notice"))
        }.also { check(it.map(StorePresentation::desktopId).distinct().size == it.size) }
    }
    private val inputCapabilities: Map<String, BackBehavior> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        parseInputCapabilities()
    }
    private val storeOpenPolicies: List<StoreOpenPolicy> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val rows = clientDocument.optJSONArray("storeOpenPolicies") ?: JSONArray()
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            StoreOpenPolicy(row.getString("desktopId"), row.getString("packageName"), row.getBoolean("openFromCenter"))
        }.also { check(it.map(StoreOpenPolicy::desktopId).distinct().size == it.size) }
    }

    @Volatile
    var snapshot: CatalogSnapshot = CatalogSnapshot(emptyList(), emptyList(), 0)
        private set

    private val storeState = MutableStateFlow(compiledStore(CatalogGeneration.EMPTY))
    val store: StateFlow<StoreCatalogSnapshot> = storeState.asStateFlow()
    private val windowEntries = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Includes NoDisplay entries: launcher visibility is independent of window identity. */
    val windowApplications: StateFlow<List<AppEntry>> = windowEntries.asStateFlow()

    private val dataPolicies: List<ApplicationDataPolicy> by lazy {
        val rows = clientDocument.optJSONArray("applicationDataPolicies") ?: JSONArray()
        check(rows.length() <= 32)
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            fun strings(name: String): List<String> = row.getJSONArray(name).let { a ->
                check(a.length() <= 16)
                (0 until a.length()).map(a::getString)
            }
            ApplicationDataPolicy(row.getString("packageName"), strings("packageVersions").toSet(),
                strings("desktopIds").toSet(), strings("homePaths"), strings("processPaths"))
        }.also { check(it.map { p -> p.packageName }.distinct().size == it.size) }
    }

    fun applicationDataPolicy(item: StoreItemSnapshot): ApplicationDataPolicy? =
        dataPolicies.singleOrNull { it.matches(item) }

    fun applicationDataPolicies(): List<ApplicationDataPolicy> = dataPolicies.toList()

    /** Refresh on an IO dispatcher; never resolve a card through appId aliases. */
    @Synchronized
    fun resolveInstalledLauncher(selection: StoreItemSnapshot): AppEntry? {
        if (!selection.installed || !selection.launchable || selection.action != StoreAction.OPEN) return null
        val current = refresh()
        return StoreLaunchResolver.resolve(selection, storeState.value, current)
    }

    private var fileHandlerStamp: List<String>? = null
    private var fileHandlerGeneration: Long? = null
    private var cachedFileHandlers: List<InstalledFileApplication> = emptyList()
    private fun fileHandlerStamp(): List<String> = buildList {
        add(rootfsDir().canonicalPath); add(homeDir().canonicalPath); add(locale())
        for (directory in listOf(File(rootfsDir(), "usr/share/applications"), File(rootfsDir(), "usr/local/share/applications"),
            File(rootfsDir(), "usr/local/share/spatialstudio/host-apps/applications"), File(homeDir(), ".local/share/applications"))) {
            add(directory.path)
            directory.listFiles { f -> f.name.endsWith(".desktop") }?.sortedBy { it.name }?.forEach { file ->
                add("${file.name}:${file.lastModified()}:${file.length()}")
            }
        }
        add(File(rootfsDir(), "var/lib/pacman/local").lastModified().toString())
    }
    /** Cached metadata; launches force a fresh validation. Desktop edits/install/uninstall retire the cache. */
    @Synchronized
    fun fileApplications(force: Boolean = false, metadataGeneration: Long? = null): List<InstalledFileApplication> {
        val lease = checkNotNull(acquireRootfsUse()) { "rootfs maintenance in progress" }
        return lease.use {
            val stamp = fileHandlerStamp()
            if (!force && stamp == fileHandlerStamp && (metadataGeneration == null || metadataGeneration == fileHandlerGeneration)) return@use cachedFileHandlers
            refreshWithAccess()
            windowEntries.value.filter { !it.hidden && !it.terminal && it.backend !in setOf(BackendPolicy.UNSUPPORTED, BackendPolicy.XWAYLAND_REQUIRED, BackendPolicy.HOST_FILES) }
                .mapNotNull { entry ->
                    val id = entry.desktopId
                    if (!id.endsWith(".desktop") || id.any { it == '/' || it == '\\' || it.isISOControl() }) return@mapNotNull null
                    val candidates = listOf(
                        File(homeDir(), ".local/share/applications/$id") to "/home/spatialdesktop/.local/share/applications/$id",
                        guestCatalogFile(rootfsDir(), "usr/local/share/spatialstudio/host-apps/applications/$id") to "/usr/local/share/spatialstudio/host-apps/applications/$id",
                        guestCatalogFile(rootfsDir(), "usr/local/share/applications/$id") to "/usr/local/share/applications/$id",
                        guestCatalogFile(rootfsDir(), "usr/share/applications/$id") to "/usr/share/applications/$id",
                    )
                    val selected = candidates.firstOrNull { (file, _) -> file != null && file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()) } ?: return@mapNotNull null
                    val file = checkNotNull(selected.first)
                    if (selected.second.startsWith("/home/") && !file.canonicalFile.toPath().startsWith(homeDir().canonicalFile.toPath())) return@mapNotNull null
                    if (file.length() > DesktopEntryParser.MAX_FILE_CHARS) return@mapNotNull null
                    val text = file.readText()
                    val parsed = DesktopEntryParser.parse(id, text, locale()) ?: return@mapNotNull null
                    if (parsed.hidden || parsed.terminal || !DesktopEntryParser.fileHandlerAllowed(text) || !tryExecAvailable(parsed.tryExec)) return@mapNotNull null
                    val group = DesktopEntryParser.firstGroup(text, "Desktop Entry").orEmpty()
                    // User launchers and Exec substitutions that depend on entry identity stay distinct.
                    val identity = if (selected.second.startsWith("/home/") || group["DBusActivatable"].equals("true", true) || Regex("%[ick]").containsMatchIn(group["Exec"].orEmpty())) listOf(id)
                        else listOf(group["Exec"].orEmpty(), parsed.workingDir.orEmpty(), group["DBusActivatable"].orEmpty(),
                            group["StartupWMClass"].orEmpty(), group["TryExec"].orEmpty(), group["StartupNotify"].orEmpty(),
                            group["PrefersNonDefaultGPU"].orEmpty(), parsed.name, parsed.icon) + entry.argv + entry.env.toSortedMap().map { "${it.key}=${it.value}" }
                    InstalledFileApplication(id, entry.name, selected.second, entry.takeIf { it.source == AppSource.CURATED && it.argv.isNotEmpty() }, identity, parsed.noDisplay)
                }.distinctBy { it.desktopId }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).also {
                    cachedFileHandlers = it; fileHandlerStamp = stamp
                    if (metadataGeneration != null) fileHandlerGeneration = metadataGeneration
                }
        }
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
        windowEntries.value = emptyList()
        storeState.value = compiledStore(
            storeState.value.generation.copy(localDbGeneration = nextGeneration, desktopGeneration = nextGeneration),
        ).copy(
            catalogError = "Linux 环境已变更，应用目录等待刷新",
        )
        return refresh()
    }

    private fun refreshWithAccess(): CatalogSnapshot {
        val hostBuiltin = hostBuiltins()
        val builtin = (listOf(builtinTerminal()) + hostBuiltin).map { it.copy(name = CatalogTranslations.text(it.desktopId, "name", locale(), it.name)) }
        val curated = loadCurated()
        val discovered = scanDesktops()
        val user = loadUserEntries()
        val byId = LinkedHashMap<String, AppEntry>()
        for (e in discovered + curated + user + builtin) {
            val local = byId[e.desktopId]
            if (e.source == AppSource.CURATED && local != null && local.packageName != e.packageName) continue
            byId[e.desktopId] = e
        }
        val all = byId.values.toList()
        windowEntries.value = all.filter { !it.hidden && (
            it.source == AppSource.BUILTIN || it.source == AppSource.USER ||
                it.source == AppSource.DISCOVERED || desktopExists(it)
        ) }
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
        val generation = CatalogGeneration(
            rootfsVersion = rootfsDir().name,
            metadataHash = clientDocument.optString("clientVersion"),
            localDbGeneration = snapshot.generation + 1,
            syncIndexGeneration = 0L,
            desktopGeneration = snapshot.generation + 1,
            locale = localeTag,
            compatibilityVersion = "2",
        )
        val storeSnap = compiledStore(generation, installed, installedPackageVersions())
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

    private fun hostBuiltins(): List<AppEntry> {
        val hostRows = clientDocument.optJSONArray("builtinApps") ?: JSONArray()
        return (0 until hostRows.length()).map { index ->
            val row = hostRows.getJSONObject(index)
            val expected = when (row.getString("backend")) {
                "host-media" -> builtinPlayer()
                "host-files" -> builtinFiles()
                else -> error("unknown Host application backend")
            }
            require(row.getString("desktopId") == expected.desktopId && row.getString("packageName") == expected.packageName && row.getString("appId") == expected.appId)
            expected.copy(name = row.getString("name"))
        }.also { entries -> require(entries.size <= 2 && entries.map { it.desktopId }.distinct().size == entries.size) }
    }

    /** APK membership and copy are available before any filesystem scan or server access. */
    private fun compiledStore(
        generation: CatalogGeneration,
        launchers: List<AppEntry>? = null,
        versions: Map<String, String> = emptyMap(),
    ): StoreCatalogSnapshot {
        val curated = loadCurated()
        val localeTag = locale()
        val hostBuiltin = hostBuiltins()
        val components = curated.map { entry ->
            val row = clientDocument.getJSONArray("apps").let { rows ->
                (0 until rows.length()).map(rows::getJSONObject).single { it.getString("desktopId") == entry.desktopId }
            }
            StoreComponent(
                componentId = entry.appId, origin = "spatial-apk", metadataVersion = "1", type = "desktop-application",
                names = LocalizedText(mapOf("" to entry.name)), summaries = LocalizedText(mapOf("" to entry.comment)),
                descriptionHtml = LocalizedText.EMPTY, categories = entry.categories,
                keywordsByLang = emptyMap(), iconRefs = emptyList(), packageNames = setOfNotNull(entry.packageName),
                launchableDesktopIds = setOf(entry.desktopId),
                homepage = row.optString("homepage").takeIf(String::isNotBlank),
                license = row.optString("license").takeIf(String::isNotBlank),
            )
        }
        val armNames = components.flatMap { it.packageNames }.toSet()
        val storeSnap = StoreMerger.merge(
            components = components,
            armNames = armNames,
            launchers = launchers ?: hostBuiltin,
            curated = curated,
            locale = localeTag,
            generation = generation,
            catalogAvailable = true,
            catalogError = null,
            presentations = presentations,
            openPolicies = storeOpenPolicies,
            installedVersions = versions,
            clientVersion = clientDocument.optString("clientVersion"),
            recommendationOrder = clientDocument.optJSONArray("recommendationOrder")?.let { rows ->
                (0 until rows.length()).map(rows::getString)
            }.orEmpty(),
        )
        fun localize(item: StoreItemSnapshot) = if (item.source == StoreSource.LOCAL) item else item.copy(
            name = CatalogTranslations.text(item.desktopId, "name", localeTag, item.name),
            summary = CatalogTranslations.text(item.desktopId, "summary", localeTag, item.summary),
            description = CatalogTranslations.text(item.desktopId, "description", localeTag, item.description),
            usageInstructions = CatalogTranslations.text(item.desktopId, "usageInstructions", localeTag, item.usageInstructions),
            notice = CatalogTranslations.text(item.desktopId, "notice", localeTag, item.notice),
        )
        return storeSnap.copy(
            discover = storeSnap.discover.map(::localize), installed = storeSnap.installed.map(::localize))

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
        if (entry.source == AppSource.BUILTIN) return entry.backend in setOf(BackendPolicy.HOST_MEDIA, BackendPolicy.HOST_FILES) || File(rootfsDir(), "usr/bin/foot").isFile
        val desktopFile = listOf(
            guestCatalogFile(rootfsDir(), "usr/share/applications/${entry.desktopId}"),
            guestCatalogFile(rootfsDir(), "usr/local/share/applications/${entry.desktopId}"),
            File(homeDir(), ".local/share/applications/${entry.desktopId}"),
        ).any { it?.isFile == true }
        if (desktopFile) return true
        // APK launch overrides may begin with env or a pre-staged wrapper.
        // Those executables do not prove that the application's desktop is installed.
        if (entry.source == AppSource.CURATED) return false
        fun guestBinary(path: String): File? {
            // Host-staged /usr/local/bin wrappers exist before the package is
            // installed; they must not mark curated cards as installed.
            if (path.startsWith("/usr/local/bin/")) return null
            return if (path.startsWith("/")) {
                guestCatalogFile(rootfsDir(), path)
            } else {
                guestCatalogFile(rootfsDir(), "usr/bin/$path")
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

    private fun installedPackageVersions(): Map<String, String> {
        val local = File(rootfsDir(), "var/lib/pacman/local")
        val result = HashMap<String, String>()
        for (dir in local.listFiles().orEmpty().take(10000)) {
            val desc = File(dir, "desc")
            if (!desc.isFile || desc.length() > 1024 * 1024) continue
            val lines = desc.readLines()
            fun field(key: String): String? = lines.indexOf(key).takeIf { it >= 0 }?.let { lines.getOrNull(it + 1) }
            val name = field("%NAME%") ?: continue
            val version = field("%VERSION%") ?: continue
            if (name.matches(Regex("[a-zA-Z0-9@._+-]+")) && version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}"))) {
                result[name] = version
            }
        }
        return result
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

    private fun tryExecAvailable(tryExec: String?): Boolean = runCatching { tryExec.isNullOrBlank() || if (tryExec.startsWith('/')) {
                    val binary = if (tryExec.startsWith("/home/spatialdesktop/")) {
                        val home = homeDir().canonicalFile.toPath()
                        File(homeDir(),tryExec.removePrefix("/home/spatialdesktop/")).canonicalFile
                            .takeIf { it.toPath().startsWith(home) }
                    } else guestCatalogFile(rootfsDir(), tryExec)
                    binary?.let { it.isFile && it.canExecute() } == true
                } else if ('/' !in tryExec) {
                    listOf("usr/local/bin", "usr/bin", "bin").any { path ->
                        guestCatalogFile(rootfsDir(), "$path/$tryExec")?.let { it.isFile && it.canExecute() } == true
                    }
                } else false }.getOrDefault(false)

    private fun scanDesktops(): List<AppEntry> {
        val dirs = listOf(
            File(rootfsDir(), "usr/share/applications"),
            File(rootfsDir(), "usr/local/share/applications"),
            File(homeDir(), ".local/share/applications"),
        )
        val out = ArrayList<AppEntry>()
        val root = rootfsDir().toPath().toAbsolutePath().normalize()
        val owners = desktopOwners()
        val localeTag = locale()
        for (dir in dirs) {
            val nominal = dir.toPath().toAbsolutePath().normalize()
            val guestRelative = if (nominal.startsWith(root)) root.relativize(nominal).toString() else null
            val resolvedDir = if (guestRelative != null) guestCatalogFile(root.toFile(), guestRelative) ?: continue else dir
            val files = resolvedDir.listFiles { f -> f.name.endsWith(".desktop") } ?: continue
            for (listed in files.sortedBy { it.name }) {
                val f = File(dir, listed.name)
                val desktopFile = if (guestRelative != null) {
                    guestCatalogFile(root.toFile(), "$guestRelative/${listed.name}") ?: continue
                } else listed
                if (!desktopFile.isFile) continue
                val text = runCatching { desktopFile.readText() }.getOrNull() ?: continue
                val entry = DesktopEntryParser.parse(f.name, text, localeTag) ?: continue
                val executable = tryExecAvailable(entry.tryExec)
                val parsed = if (executable) entry else entry.copy(noDisplay = true)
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

    fun resolveDesktopIcon(item: StoreItemSnapshot): File? = item.iconRefs.asSequence()
        .filter { it.kind == IconKind.LOCAL || it.kind == IconKind.STOCK }
        .mapNotNull { DesktopIconResolver.resolve(rootfsDir(), homeDir(), it.fileName) }.firstOrNull()

    private fun loadCurated(): List<AppEntry> = curatedEntries.map { entry ->
        entry.copy(name = CatalogTranslations.text(entry.desktopId, "name", locale(), entry.name))
    }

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
                    "verified" -> ValidationStatus.VERIFIED
                    "incompatible" -> ValidationStatus.INCOMPATIBLE
                    else -> ValidationStatus.UNVERIFIED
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
        fun builtinFiles(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.files", desktopId = "spatialstudio-files.desktop",
            source = AppSource.BUILTIN, name = "文件管理器", comment = "浏览和管理本地文件",
            icon = "system-file-manager", argv = emptyList(), workingDir = null, env = emptyMap(), terminal = false,
            backend = BackendPolicy.HOST_FILES, validation = ValidationStatus.UNVERIFIED,
            multiInstance = true, backgroundAllowed = false, packageName = "spatialstudio-files",
            categories = listOf("System", "FileManager"), noDisplay = false, hidden = false, tryExec = null,
        )

        fun builtinPlayer(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.player", desktopId = "spatialstudio-player.desktop",
            source = AppSource.BUILTIN, name = "SpatialStudio 播放器", comment = "SpatialStudio 默认播放工具",
            icon = "video-x-generic", argv = emptyList(), workingDir = null, env = emptyMap(), terminal = false,
            backend = BackendPolicy.HOST_MEDIA, validation = ValidationStatus.UNVERIFIED,
            multiInstance = true, backgroundAllowed = false, packageName = "spatialstudio-player",
            categories = listOf("AudioVideo", "Player"), noDisplay = false, hidden = false, tryExec = null,
        )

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

    }
}

/** Stable ID and the exact guest desktop path; no caller-supplied commands. */
data class InstalledFileApplication(val desktopId: String, val name: String, val guestDesktopPath: String, val launchEntry: AppEntry? = null,
    val handlerIdentity: List<String> = listOf(desktopId), val noDisplay: Boolean = false) {
    fun commandForFile(path: String): List<String> {
        require(path.startsWith('/') && path.length <= 4096 && path.none { it.isISOControl() })
        return launchEntry?.argv?.plus(path) ?: listOf("/usr/bin/gio", "launch", "--", guestDesktopPath, path)
    }
}

/** Group format-specific system desktop registrations, retaining the actual default's exact ID. */
fun List<InstalledFileApplication>.fileApplicationChoices(defaultDesktopId: String?): List<InstalledFileApplication> =
    groupBy { it.handlerIdentity }.values.map { entries ->
        entries.minWith(compareBy<InstalledFileApplication> { it.desktopId != defaultDesktopId }
            .thenBy { it.launchEntry == null }.thenBy { it.noDisplay }.thenBy { it.desktopId })
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
