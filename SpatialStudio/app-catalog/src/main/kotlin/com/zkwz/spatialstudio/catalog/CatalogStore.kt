package com.zkwz.spatialstudio.catalog

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Merges host entries, confirmed directory policies and installed desktop files. Browsing never contacts a server.
 * Pure JVM: callers inject rootfs/home/user-config paths.
 */
class CatalogStore(
    private val rootfsDir: () -> File,
    private val homeDir: () -> File,
    private val userConfigFile: () -> File,
    private val curatedJson: () -> String = { readClasspathCurated() },
    private val locale: () -> String = { "zh_CN" },
    private val guestHome: () -> String = { com.zkwz.spatialstudio.runtime.api.GuestAccount.read(rootfsDir())?.home ?: "/home" },
    private val localDownloadPackages: Set<String> = emptySet(),
    private val policyFile: File? = null,
    private val desktopEnvironments: (JSONArray, JSONArray) -> Unit = { _, _ -> },
    private val acquireRootfsUse: () -> AutoCloseable? = { AutoCloseable {} },
) {
    private val hostDocument = JSONObject(curatedJson())
    private val policies = DirectoryPolicies(policyFile)
    private var clientDocument = hostDocument
    // The compositor reads the published policy without waiting for directory scans.
    @Volatile
    private var client = Client(hostDocument)

    private class Client(val clientDocument: JSONObject) {
        val fixedResizeAppIds = run {
            val rows = clientDocument.optJSONArray("apps") ?: JSONArray()
            (0 until rows.length()).mapNotNull { index ->
                val config = rows.optJSONObject(index)?.optJSONObject("windowResize") ?: return@mapNotNull null
                config.optString("waylandAppId").takeIf {
                    it.isNotEmpty() && config.optString("mode") == "aspect-locked-fixed"
                }
            }.toSet()
        }

        val presentations: List<StorePresentation> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            val rows = clientDocument.optJSONArray("presentations") ?: JSONArray()
            (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                StorePresentation(row.getString("desktopId"), row.getString("packageName"), row.getString("version"),
                    row.getString("summary"), row.getString("usageInstructions"), row.optString("description"),
                    row.optString("name"), row.optBoolean("communityClient", false),
                    row.optJSONObject("softwareVersions")?.let { versions ->
                        versions.keys().asSequence().associateWith { versions.getString(it) }
                    }.orEmpty(), notice = row.optString("notice"), launchNotice = row.optString("launchNotice"),
                    resourceIntensive = row.optBoolean("resourceIntensive"),
                    categories = row.optJSONArray("categories")?.let { values ->
                        (0 until values.length()).map(values::getString)
                    }.orEmpty())
            }.also { check(it.map(StorePresentation::desktopId).distinct().size == it.size) }
        }
        val storeOpenPolicies: List<StoreOpenPolicy> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            val rows = clientDocument.optJSONArray("storeOpenPolicies") ?: JSONArray()
            (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                StoreOpenPolicy(row.getString("desktopId"), row.getString("packageName"), row.getBoolean("openFromCenter"))
            }.also { check(it.map(StoreOpenPolicy::desktopId).distinct().size == it.size) }
        }
    }

    fun usesFixedWindowResize(waylandAppId: String): Boolean = waylandAppId in client.fixedResizeAppIds

    private var curatedEntries = parseCurated()
    private fun selectPolicies(versions: Map<String, String>?) {
        val directory = downloadDirectory ?: return
        val next = policies.select(directory, versions, hostDocument) ?: return
        clientDocument = next
        client = Client(next)
        curatedEntries = parseCurated()
        fileHandlerStamp = null
        if (versions != null) desktopEnvironments(policies.environments, policies.associations)
    }

    @Volatile
    var snapshot: CatalogSnapshot = CatalogSnapshot(emptyList(), emptyList(), 0)
        private set

    private var bundledStore = compiledStore(CatalogGeneration.EMPTY)
    private var downloadDirectory: DownloadDirectory? = null
    private val storeState = MutableStateFlow(bundledStore)
    val store: StateFlow<StoreCatalogSnapshot> = storeState.asStateFlow()

    private var publicEntries = emptyList<StoreDirectoryEntry>()
    private var usbEntries = emptyList<StoreDirectoryEntry>()

    @Synchronized
    fun replaceLocalDirectory(entries: List<StoreDirectoryEntry>) {
        usbEntries = entries
        replaceDownloadDirectory(publicEntries, downloadDirectory?.catalogVersion)
    }

    @Synchronized
    fun replaceDownloadDirectory(entries: List<StoreDirectoryEntry>, catalogVersion: String?) {
        publicEntries = entries.toList()
        val local = usbEntries.flatMap { it.packageNames }.toSet()
        downloadDirectory = DownloadDirectory(entries.filterNot { it.packageNames.any(local::contains) } + usbEntries, catalogVersion)
        fileHandlerStamp = null
        val lease = acquireRootfsUse()
        if (lease != null) lease.use { refreshWithAccess() }
        else {
            publishStore(compiledStore(bundledStore.generation, snapshot.installed))
        }
    }

    private fun publishStore(bundled: StoreCatalogSnapshot) {
        bundledStore = bundled
        storeState.value = downloadDirectory?.let { bundled.withDownloadDirectory(it, localDownloadPackages) } ?: bundled
    }
    private val windowEntries = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Includes NoDisplay entries: launcher visibility is independent of window identity. */
    val windowApplications: StateFlow<List<AppEntry>> = windowEntries.asStateFlow()

    /** Refresh on an IO dispatcher; never resolve a card through appId aliases. */
    @Synchronized
    fun resolveInstalledLauncher(selection: StoreItemSnapshot): AppEntry? {
        if (!selection.installed || !selection.launchable || selection.action != StoreAction.OPEN) return null
        val current = refresh()
        return StoreLaunchResolver.resolve(selection, storeState.value, current)
    }

    private class LocalCatalog(val rootfs: File, val home: File, val locale: String, guestHome: () -> String) {
        val guestHome by lazy(LazyThreadSafetyMode.NONE, guestHome)
        val desktopDirectories = listOf(
            File(rootfs, "usr/share/applications"),
            File(rootfs, "usr/local/share/applications"),
            File(home, ".local/share/applications"),
        )
    }

    private fun localCatalog() = LocalCatalog(rootfsDir(), homeDir(), locale(), guestHome)

    fun desktopDirectories(): List<File> = localCatalog().desktopDirectories

    private var fileHandlerStamp: List<String>? = null
    private var fileHandlerGeneration: Long? = null
    private var cachedFileHandlers: List<InstalledFileApplication> = emptyList()
    private fun fileHandlerStamp(local: LocalCatalog): List<String> = buildList {
        add(local.rootfs.canonicalPath); add(local.home.canonicalPath); add(local.locale)
        for (directory in local.desktopDirectories + File(local.rootfs, "usr/local/share/spatialstudio/host-apps/applications")) {
            add(directory.path)
            directory.listFiles { f -> f.name.endsWith(".desktop") }?.sortedBy { it.name }?.forEach { file ->
                add("${file.name}:${file.lastModified()}:${file.length()}")
            }
        }
        add(File(local.rootfs, "var/lib/pacman/local").lastModified().toString())
    }
    /** Cached metadata; launches force a fresh validation. Desktop edits/install/uninstall retire the cache. */
    @Synchronized
    fun fileApplications(force: Boolean = false, metadataGeneration: Long? = null): List<InstalledFileApplication> {
        val lease = checkNotNull(acquireRootfsUse()) { "rootfs maintenance in progress" }
        return lease.use {
            val local = localCatalog()
            val stamp = fileHandlerStamp(local)
            if (!force && stamp == fileHandlerStamp && (metadataGeneration == null || metadataGeneration == fileHandlerGeneration)) return@use cachedFileHandlers
            refreshWithAccess(local)
            windowEntries.value.filter { !it.hidden && !it.terminal && it.backend !in setOf(BackendPolicy.UNSUPPORTED, BackendPolicy.XWAYLAND_REQUIRED, BackendPolicy.HOST_FILES, BackendPolicy.HOST_TRANSLATION) }
                .mapNotNull { entry ->
                    val id = entry.desktopId
                    if (!id.endsWith(".desktop") || id.any { it == '/' || it == '\\' || it.isISOControl() }) return@mapNotNull null
                    val candidates = listOf(
                        File(local.home, ".local/share/applications/$id") to "${local.guestHome}/.local/share/applications/$id",
                        guestCatalogFile(local.rootfs, "usr/local/share/spatialstudio/host-apps/applications/$id") to "/usr/local/share/spatialstudio/host-apps/applications/$id",
                        guestCatalogFile(local.rootfs, "usr/local/share/applications/$id") to "/usr/local/share/applications/$id",
                        guestCatalogFile(local.rootfs, "usr/share/applications/$id") to "/usr/share/applications/$id",
                    )
                    val selected = candidates.firstOrNull { (file, _) -> file != null && file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()) } ?: return@mapNotNull null
                    val file = checkNotNull(selected.first)
                    val userDesktop = selected.second.startsWith("${local.guestHome}/")
                    if (userDesktop && !file.canonicalFile.toPath().startsWith(local.home.canonicalFile.toPath())) return@mapNotNull null
                    if (file.length() > DesktopEntryParser.MAX_FILE_CHARS) return@mapNotNull null
                    val text = file.readText()
                    val parsed = DesktopEntryParser.parse(id, text, local.locale) ?: return@mapNotNull null
                    if (parsed.hidden || parsed.terminal || !DesktopEntryParser.fileHandlerAllowed(text) || !tryExecAvailable(parsed.tryExec, local)) return@mapNotNull null
                    val group = DesktopEntryParser.firstGroup(text, "Desktop Entry").orEmpty()
                    // User launchers and Exec substitutions that depend on entry identity stay distinct.
                    val identity = if (userDesktop || group["DBusActivatable"].equals("true", true) || Regex("%[ick]").containsMatchIn(group["Exec"].orEmpty())) listOf(id)
                        else listOf(group["Exec"].orEmpty(), parsed.workingDir.orEmpty(), group["DBusActivatable"].orEmpty(),
                            group["StartupWMClass"].orEmpty(), group["TryExec"].orEmpty(), group["StartupNotify"].orEmpty(),
                            group["PrefersNonDefaultGPU"].orEmpty(), parsed.name, parsed.icon) + entry.argv + entry.env.toSortedMap().map { "${it.key}=${it.value}" }
                    InstalledFileApplication(id, entry.name, selected.second, entry.takeIf { (it.source == AppSource.CURATED || policies.inheritsEnvironment(it)) && it.argv.isNotEmpty() }, identity, parsed.noDisplay)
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
        publishStore(compiledStore(
            storeState.value.generation.copy(localDbGeneration = nextGeneration, desktopGeneration = nextGeneration),
        ).copy(
            catalogError = "Linux 环境已变更，应用目录等待刷新",
        ))
        return refresh()
    }

    private fun refreshWithAccess(local: LocalCatalog = localCatalog()): CatalogSnapshot {
        val builtin = (listOf(builtinTerminal(local.guestHome)) + hostBuiltins()).map {
            it.copy(name = CatalogTranslations.text(it.desktopId, "name", local.locale, it.name))
        }
        val packages = scanLocalPackages(local.rootfs)
        selectPolicies(packages.versions.takeIf { File(local.rootfs, "var/lib/pacman/local").isDirectory })
        val curated = loadCurated(local.locale)
        val discovered = scanDesktops(local, packages.desktopOwners).map(policies::applyEnvironment)
        val user = loadUserEntries()
        val byId = LinkedHashMap<String, AppEntry>()
        for (e in discovered + curated + user + builtin) {
            val scanned = byId[e.desktopId]
            if (e.source == AppSource.CURATED && scanned != null &&
                (scanned.source == AppSource.USER || scanned.packageName != e.packageName)) continue
            byId[e.desktopId] = e
        }
        val present = byId.values.filter { !it.hidden && (
            it.source != AppSource.CURATED || curatedDesktopExists(it.desktopId, local)
        ) }
        windowEntries.value = present
        val installed = present.filterNot { it.noDisplay }
        val generation = CatalogGeneration(
            rootfsVersion = local.rootfs.name,
            metadataHash = clientDocument.optString("clientVersion"),
            localDbGeneration = snapshot.generation + 1,
            syncIndexGeneration = 0L,
            desktopGeneration = snapshot.generation + 1,
            locale = local.locale,
            compatibilityVersion = "2",
        )
        val storeSnap = compiledStore(generation, installed, packages.versions, local.locale, curated)
        publishStore(storeSnap)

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
                "host-translation" -> builtinTranslation()
                else -> error("unknown Host application backend")
            }
            require(row.getString("desktopId") == expected.desktopId && row.getString("packageName") == expected.packageName && row.getString("appId") == expected.appId)
            expected.copy(name = row.getString("name"))
        }.also { entries -> require(entries.size <= 3 && entries.map { it.desktopId }.distinct().size == entries.size) }
    }

    /** Build the store from one coherent directory and installation snapshot. */
    private fun compiledStore(
        generation: CatalogGeneration,
        launchers: List<AppEntry>? = null,
        versions: Map<String, String> = emptyMap(),
        localeTag: String = locale(),
        curated: List<AppEntry> = loadCurated(localeTag),
    ): StoreCatalogSnapshot {
        val components = curated.map { entry ->
            val row = clientDocument.getJSONArray("apps").let { rows ->
                (0 until rows.length()).map(rows::getJSONObject).single { it.getString("desktopId") == entry.desktopId }
            }
            StoreComponent(
                componentId = entry.appId, origin = "spatial-directory", metadataVersion = "1", type = "desktop-application",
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
            launchers = launchers ?: hostBuiltins(),
            curated = curated,
            locale = localeTag,
            generation = generation,
            catalogAvailable = true,
            catalogError = null,
            presentations = client.presentations,
            openPolicies = client.storeOpenPolicies,
            installedVersions = versions,
            clientVersion = clientDocument.optString("clientVersion"),
            recommendationOrder = clientDocument.optJSONArray("recommendationOrder")?.let { rows ->
                (0 until rows.length()).map(rows::getString)
            }.orEmpty(),
        )
        fun localize(item: StoreItemSnapshot) = if (item.source == StoreSource.LOCAL) item else item.copy(
            iconPngBase64 = policies.metadata(item.desktopId, item.packageNames)?.optString("iconPngBase64"),
            installationProfile = policies.metadata(item.desktopId, item.packageNames)?.optJSONObject("profile")?.toString(),
            name = CatalogTranslations.text(item.desktopId, "name", localeTag, item.name),
            summary = CatalogTranslations.text(item.desktopId, "summary", localeTag, item.summary),
            description = CatalogTranslations.text(item.desktopId, "description", localeTag, item.description),
            usageInstructions = CatalogTranslations.text(item.desktopId, "usageInstructions", localeTag, item.usageInstructions),
            notice = CatalogTranslations.text(item.desktopId, "notice", localeTag, item.notice),
            launchNotice = item.launchNotice.takeIf(String::isNotBlank)?.let {
                CatalogTranslations.text(item.desktopId, "launchNotice", localeTag, it)
            }.orEmpty(),
        )
        return RegisteredLocalApps.apply(storeSnap.copy(
            discover = storeSnap.discover.map(::localize), installed = storeSnap.installed.map(::localize)),
            RegisteredLocalApps.parse(clientDocument), localeTag)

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
        arr.put(obj)
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(file)
        return refresh().installed.first { it.appId == entry.appId }
    }

    private fun curatedDesktopExists(desktopId: String, local: LocalCatalog): Boolean =
        // APK launch overrides may be present even before their app is installed.
        guestCatalogFile(local.rootfs, "usr/share/applications/$desktopId")?.isFile == true ||
            guestCatalogFile(local.rootfs, "usr/local/share/applications/$desktopId")?.isFile == true ||
            File(local.home, ".local/share/applications/$desktopId").isFile

    private fun packageDescription(desc: File): Pair<String?, String?> {
        var name: String? = null
        var version: String? = null
        var previous = ""
        desc.forEachLine { line ->
            if (previous == "%NAME%" && name == null) name = line
            if (previous == "%VERSION%" && version == null) version = line
            previous = line
        }
        return name to version
    }

    private data class LocalPackages(val versions: Map<String, String>, val desktopOwners: Map<String, String>)

    private fun scanLocalPackages(rootfs: File): LocalPackages {
        val local = File(rootfs, "var/lib/pacman/local")
        val versions = HashMap<String, String>()
        val desktopOwners = HashMap<String, String>()
        for (dir in local.listFiles().orEmpty().asSequence().take(10000)) {
            val desc = File(dir, "desc")
            if (!desc.isFile || desc.length() > 1024 * 1024) continue
            val (name, version) = packageDescription(desc)
            if (name == null || !PACKAGE_NAME.matches(name)) continue
            if (version != null && PACKAGE_VERSION.matches(version)) versions[name] = version

            // A valid name establishes ownership even when the version is absent or invalid.
            if (!dir.isDirectory) continue
            val files = File(dir, "files")
            if (!files.isFile || files.length() > 16 * 1024 * 1024) continue
            files.useLines { paths -> paths.filter { it.endsWith(".desktop") }.forEach { desktopOwners[it] = name } }
        }
        return LocalPackages(versions, desktopOwners)
    }

    private fun tryExecAvailable(tryExec: String?, local: LocalCatalog): Boolean = runCatching {
        tryExec.isNullOrBlank() || if (tryExec.startsWith('/')) {
            val binary = if (tryExec.startsWith("${local.guestHome}/")) {
                val home = local.home.canonicalFile.toPath()
                File(local.home, tryExec.removePrefix("${local.guestHome}/")).canonicalFile
                    .takeIf { it.toPath().startsWith(home) }
            } else guestCatalogFile(local.rootfs, tryExec)
            binary?.let { it.isFile && it.canExecute() } == true
        } else if ('/' !in tryExec) {
            listOf("usr/local/bin", "usr/bin", "bin").any { path ->
                guestCatalogFile(local.rootfs, "$path/$tryExec")?.let { it.isFile && it.canExecute() } == true
            }
        } else false
    }.getOrDefault(false)

    private fun scanDesktops(local: LocalCatalog, owners: Map<String, String>): List<AppEntry> {
        val out = ArrayList<AppEntry>()
        val root = local.rootfs.toPath().toAbsolutePath().normalize()
        for (dir in local.desktopDirectories) {
            val nominal = dir.toPath().toAbsolutePath().normalize()
            val guestRelative = if (nominal.startsWith(root)) root.relativize(nominal).toString() else null
            val resolvedDir = if (guestRelative != null) guestCatalogFile(local.rootfs, guestRelative) ?: continue else dir
            val files = resolvedDir.listFiles { f -> f.name.endsWith(".desktop") } ?: continue
            val source = if (dir.absolutePath.contains("${File.separator}.local${File.separator}")) AppSource.USER else AppSource.DISCOVERED
            for (listed in files.sortedBy { it.name }) {
                val desktopFile = if (guestRelative != null) {
                    guestCatalogFile(local.rootfs, "$guestRelative/${listed.name}") ?: continue
                } else listed
                if (!desktopFile.isFile) continue
                val text = runCatching { desktopFile.readText() }.getOrNull() ?: continue
                val entry = DesktopEntryParser.parse(listed.name, text, local.locale) ?: continue
                val parsed = if (tryExecAvailable(entry.tryExec, local)) entry else entry.copy(noDisplay = true)
                val owner = guestRelative?.let { owners[root.relativize(nominal.resolve(listed.name)).toString()] }
                // Only our import action owns the image. Other installers also write
                // AppImage launchers here and retain their update/remove operations.
                val managed = entry.managedAppImage && source == AppSource.USER &&
                    entry.tryExec == "${local.guestHome}/Applications/${entry.appId}.AppImage" &&
                    entry.argv.singleOrNull() == entry.tryExec && !java.nio.file.Files.isSymbolicLink(desktopFile.toPath())
                out += parsed.copy(source = source, packageName = owner ?: parsed.packageName, managedAppImage = managed)
            }
        }
        return out
    }

    fun resolveDesktopIcon(item: StoreItemSnapshot): File? = item.iconRefs.asSequence()
        .filter { it.kind == IconKind.LOCAL || it.kind == IconKind.STOCK }
        .mapNotNull { DesktopIconResolver.resolve(rootfsDir(), homeDir(), it.fileName, guestHome()) }.firstOrNull()

    private fun loadCurated(localeTag: String): List<AppEntry> = curatedEntries.map { entry ->
        entry.copy(name = CatalogTranslations.text(entry.desktopId, "name", localeTag, entry.name))
    }

    private fun parseCurated(): List<AppEntry> {
        val json = clientDocument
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
            )
        }
        return out
    }

    companion object {
        private val PACKAGE_NAME = Regex("[a-zA-Z0-9@._+-]+")
        private val PACKAGE_VERSION = Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")

        fun builtinFiles(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.files", desktopId = "spatialstudio-files.desktop",
            source = AppSource.BUILTIN, name = "文件管理器", comment = "浏览和管理本地文件",
            icon = "system-file-manager", argv = emptyList(), workingDir = null, env = emptyMap(), terminal = false,
            backend = BackendPolicy.HOST_FILES, validation = ValidationStatus.UNVERIFIED,
            multiInstance = true, backgroundAllowed = false, packageName = "spatialstudio-files",
            categories = listOf("System", "FileManager"), noDisplay = false, hidden = false, tryExec = null,
        )

        fun builtinTranslation(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.translation", desktopId = "spatialstudio-translation.desktop",
            source = AppSource.BUILTIN, name = "翻译", comment = "翻译文字与识别图片中的文字",
            icon = "spatialstudio-translation", argv = emptyList(), workingDir = null, env = emptyMap(), terminal = false,
            backend = BackendPolicy.HOST_TRANSLATION, validation = ValidationStatus.UNVERIFIED,
            multiInstance = true, backgroundAllowed = false, packageName = "spatialstudio-translation",
            categories = listOf("Utility"), noDisplay = false, hidden = false, tryExec = null,
        )

        fun builtinPlayer(): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.player", desktopId = "spatialstudio-player.desktop",
            source = AppSource.BUILTIN, name = "空间工作台播放器", comment = "空间工作台默认播放工具",
            icon = "video-x-generic", argv = emptyList(), workingDir = null, env = emptyMap(), terminal = false,
            backend = BackendPolicy.HOST_MEDIA, validation = ValidationStatus.UNVERIFIED,
            multiInstance = true, backgroundAllowed = false, packageName = "spatialstudio-player",
            categories = listOf("AudioVideo", "Player"), noDisplay = false, hidden = false, tryExec = null,
        )

        fun builtinTerminal(home: String = "/home"): AppEntry = AppEntry(
            appId = "com.zkwz.spatialstudio.terminal",
            desktopId = "spatialdesktop-terminal.desktop",
            source = AppSource.BUILTIN,
            name = "终端",
            comment = "foot Wayland 终端（每次点击新窗口）",
            icon = "utilities-terminal",
            argv = listOf("/usr/bin/foot", "--app-id=com.zkwz.spatialstudio.terminal"),
            workingDir = home,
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
