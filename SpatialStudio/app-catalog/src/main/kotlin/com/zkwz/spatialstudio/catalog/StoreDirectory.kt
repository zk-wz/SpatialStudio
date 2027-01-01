package com.zkwz.spatialstudio.catalog

/** Display metadata for one entry in a complete download directory. */
data class StoreDirectoryEntry(
    val appId: String,
    val desktopId: String,
    val packageNames: Set<String>,
    val name: String,
    val summary: String,
    val description: String,
    val category: StoreCategory,
    val version: String?,
    val metadata: org.json.JSONObject? = null,
) {
    private val minimumWineVersion = metadata?.optString("minimumWineVersion")?.takeIf(String::isNotEmpty)

    internal fun matches(item: StoreItemSnapshot): Boolean =
        appId == item.appId && desktopId == item.desktopId && packageNames == item.packageNames

    internal fun present(item: StoreItemSnapshot): StoreItemSnapshot = item.copy(
        name = CatalogTranslations.text(desktopId, "name", item.generation.locale, name),
        summary = CatalogTranslations.text(desktopId, "summary", item.generation.locale, summary),
        description = CatalogTranslations.text(desktopId, "description", item.generation.locale, description),
        storeCategory = category, iconPngBase64 = metadata?.optString("iconPngBase64")?.takeIf(String::isNotEmpty),
        installationProfile = if (item.installed) item.installationProfile else metadata?.optJSONObject("profile")?.toString(),
        minimumWineVersion = minimumWineVersion,
        localizedNames = item.localizedNames + name,
        version = if (item.installed) item.version else version,
        updateVersion = version?.takeIf { target ->
            val current = item.installedPackageVersion
            item.installed && current != null && target.isNotBlank() && comparePackageVersions(target, current) > 0
        },
        softwareVersion = item.softwareVersion.takeIf { item.installed || item.version == version },
    )

    internal fun preview(generation: CatalogGeneration): StoreItemSnapshot = StoreItemSnapshot(
        id = "directory:$desktopId", componentId = null, appId = appId, desktopId = desktopId,
        packageNames = packageNames, name = name, summary = summary, description = description,
        storeCategory = category, iconRefs = emptyList(), validation = ValidationStatus.UNVERIFIED,
        backend = BackendPolicy.AUTO, installed = false, launchable = false, installable = true,
        action = StoreAction.INSTALL, disabledReason = null, availabilityReason = null,
        homepage = null, license = null, generation = generation, version = version,
        installationProfile = metadata?.optJSONObject("profile")?.toString(),
        minimumWineVersion = minimumWineVersion,
        source = StoreSource.DOWNLOAD, iconPngBase64 = metadata?.optString("iconPngBase64"),
    )
}

internal data class DownloadDirectory(val entries: List<StoreDirectoryEntry>, val catalogVersion: String?)

internal fun StoreCatalogSnapshot.withDownloadDirectory(
    directory: DownloadDirectory,
    localPackages: Set<String>,
): StoreCatalogSnapshot {
    val bundled = discover.filter { it.source == StoreSource.DOWNLOAD }.associateBy { it.desktopId }
    val local = bundled.filterValues { it.packageNames.any(localPackages::contains) }
    val entries = directory.entries.filterNot { entry ->
        entry.desktopId in local || entry.packageNames.any(localPackages::contains)
    }
    val byDesktop = entries.associateBy { it.desktopId }
    val effectiveInstalled = installed.map { item ->
        val entry = byDesktop[item.desktopId]
        when {
            entry == null -> item
            item.source == StoreSource.DOWNLOAD && entry.matches(item) -> entry.present(item)
            item.source == StoreSource.LOCAL && item.packageNames == entry.packageNames ->
                entry.present(item.copy(appId = entry.appId, source = StoreSource.DOWNLOAD))
            else -> item
        }
    }
    val replacement = entries.map { entry ->
        bundled[entry.desktopId]?.takeIf(entry::matches)?.let(entry::present) ?: entry.preview(generation)
    }
    return copy(
        catalogVersion = directory.catalogVersion ?: catalogVersion,
        discover = discover.filter { it.source != StoreSource.DOWNLOAD } + replacement + local.values,
        installed = effectiveInstalled,
    )
}
