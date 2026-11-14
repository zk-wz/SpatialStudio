package com.zkwz.spatialstudio.catalog

import org.json.JSONObject

/** APK membership for an existing local desktop; never a package or an executable override. */
internal data class RegisteredLocalApp(
    val desktopId: String,
    val names: LocalizedText,
    val summaries: LocalizedText,
    val categories: List<String>,
    val version: String,
)

internal object RegisteredLocalApps {
    fun parse(document: JSONObject): List<RegisteredLocalApp> {
        val rows = document.optJSONArray("localLaunchers") ?: return emptyList()
        require(rows.length() <= 16)
        val seen = HashSet<String>()
        fun text(row: JSONObject, key: String): LocalizedText {
            val objectValue = row.getJSONObject(key)
            require(objectValue.length() in 1..16)
            val map = objectValue.keys().asSequence().associateWith { language ->
                val value = objectValue.get(language)
                require(value is String && value.length in 1..500 && value.none { it < ' ' })
                value
            }
            require(map.containsKey(""))
            return LocalizedText(map)
        }
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            require(row.keys().asSequence().toSet() == setOf("desktopId", "names", "summaries", "categories", "version"))
            val desktop = row.getString("desktopId")
            require(desktop.matches(Regex("[A-Za-z0-9._-]+\\.desktop")) && seen.add(desktop))
            val categories = row.getJSONArray("categories")
            require(categories.length() in 1..16)
            val version = row.getString("version")
            require(version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,99}")))
            RegisteredLocalApp(desktop, text(row, "names"), text(row, "summaries"),
                (0 until categories.length()).map { categories.getString(it) }, version)
        }
    }

    fun apply(snapshot: StoreCatalogSnapshot, definitions: List<RegisteredLocalApp>, locale: String): StoreCatalogSnapshot {
        if (definitions.isEmpty()) return snapshot
        val installed = snapshot.installed.toMutableList()
        val missing = ArrayList<StoreItemSnapshot>()
        for (definition in definitions) {
            // A packaged or supplied entry cannot acquire local-shortcut identity by collision.
            val matches = installed.withIndex().filter { it.value.desktopId == definition.desktopId }
            val found = matches.singleOrNull()?.takeIf {
                it.value.source == StoreSource.LOCAL && it.value.packageNames.isEmpty()
            }
            val name = definition.names.resolve(locale)
            val summary = definition.summaries.resolve(locale)
            if (found != null) {
                installed[found.index] = found.value.copy(
                    source = StoreSource.REGISTERED_LOCAL, name = name, summary = summary,
                    storeCategory = StoreCategory.map(definition.categories), installable = false,
                    version = definition.version, softwareVersion = definition.version,
                )
            } else {
                missing += StoreItemSnapshot(
                    id = "local-launcher:${definition.desktopId}", componentId = null,
                    appId = definition.desktopId.removeSuffix(".desktop"), desktopId = definition.desktopId,
                    packageNames = emptySet(), name = name, summary = summary, description = "",
                    storeCategory = StoreCategory.map(definition.categories), iconRefs = emptyList(),
                    validation = ValidationStatus.UNVERIFIED, backend = BackendPolicy.AUTO,
                    installed = false, launchable = false, installable = false, action = StoreAction.NONE,
                    disabledReason = null, availabilityReason = "local-entry-missing", homepage = null,
                    license = null, generation = snapshot.generation, version = definition.version,
                    softwareVersion = definition.version, source = StoreSource.REGISTERED_LOCAL,
                )
            }
        }
        return snapshot.copy(installed = installed, discover = snapshot.discover + missing)
    }
}
