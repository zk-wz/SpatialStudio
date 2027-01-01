package com.zkwz.spatialstudio.catalog

import java.util.Locale

/** Localized AppStream text. Keys are xml:lang values; the empty key is the untagged default. */
data class LocalizedText(val values: Map<String, String>) {
    fun resolve(locale: String): String {
        if (values.isEmpty()) return ""
        val want = LocaleTag.parse(locale)
        val tagged = values.entries.map { LocaleTag.parse(it.key) to it.value }
        tagged.firstOrNull { it.first.normalized == want.normalized && it.first.normalized.isNotEmpty() }
            ?.let { return it.second }
        if (want.language.isNotEmpty() && want.region != null) {
            tagged.firstOrNull { it.first.language == want.language && it.first.region == want.region }
                ?.let { return it.second }
        }
        if (want.language.isNotEmpty()) {
            tagged.firstOrNull {
                it.first.language == want.language &&
                    it.first.region == null &&
                    it.first.script == null &&
                    it.first.normalized.isNotEmpty()
            }?.let { return it.second }
            tagged.firstOrNull { it.first.language == want.language && it.first.normalized.isNotEmpty() }
                ?.let { return it.second }
        }
        values[""]?.let { return it }
        values.entries.firstOrNull { LocaleTag.parse(it.key).isC }?.value?.let { return it }
        return ""
    }

    companion object {
        val EMPTY = LocalizedText(emptyMap())
    }
}

internal data class LocaleTag(
    val normalized: String,
    val language: String,
    val script: String?,
    val region: String?,
    val isC: Boolean,
) {
    companion object {
        fun parse(tag: String): LocaleTag {
            val normalized = tag.trim().replace('_', '-').lowercase(Locale.ROOT)
            if (normalized.isEmpty()) {
                return LocaleTag("", "", null, null, isC = false)
            }
            if (normalized == "c") {
                return LocaleTag("c", "", null, null, isC = true)
            }
            val parts = normalized.split('-').filter { it.isNotEmpty() }
            val language = parts.firstOrNull().orEmpty()
            val script = parts.firstOrNull { it.length == 4 }
            val region = parts.firstOrNull { part ->
                part.length == 2 && part != language
            }
            return LocaleTag(normalized, language, script, region, isC = false)
        }
    }
}

enum class IconKind { CACHED, STOCK, LOCAL }

data class IconRef(
    val kind: IconKind,
    val origin: String,
    val fileName: String,
    val width: Int,
    val height: Int,
)

data class StoreComponent(
    val componentId: String,
    val origin: String,
    val metadataVersion: String,
    val type: String,
    val names: LocalizedText,
    val summaries: LocalizedText,
    val descriptionHtml: LocalizedText,
    val categories: List<String>,
    val keywordsByLang: Map<String, List<String>>,
    val iconRefs: List<IconRef>,
    val packageNames: Set<String>,
    val launchableDesktopIds: Set<String>,
    val homepage: String?,
    val license: String?,
)

enum class StoreCategory {
    ALL, OFFICE, DEVELOPMENT, GRAPHICS, MEDIA, TOOLS, SOCIAL, GAMES, OTHER;

    companion object {
        private val TOKEN_TO_CATEGORY = mapOf(
            "Office" to OFFICE,
            "TextEditor" to OFFICE,
            "Spreadsheet" to OFFICE,
            "WordProcessor" to OFFICE,
            "Presentation" to OFFICE,
            "Development" to DEVELOPMENT,
            "IDE" to DEVELOPMENT,
            "Graphics" to GRAPHICS,
            "2DGraphics" to GRAPHICS,
            "RasterGraphics" to GRAPHICS,
            "Photography" to GRAPHICS,
            "Viewer" to GRAPHICS,
            "AudioVideo" to MEDIA,
            "Audio" to MEDIA,
            "Video" to MEDIA,
            "Player" to MEDIA,
            "Game" to GAMES,
            "Education" to DEVELOPMENT,
            "Science" to DEVELOPMENT,
            "System" to TOOLS,
            "Utility" to TOOLS,
            "FileManager" to TOOLS,
            "TerminalEmulator" to DEVELOPMENT,
            "Settings" to TOOLS,
            "InstantMessaging" to SOCIAL,
            "Chat" to SOCIAL,
            "IRCClient" to SOCIAL,
            "Telephony" to SOCIAL,
        )

        fun map(categories: Collection<String>): StoreCategory {
            if ("TerminalEmulator" in categories || "Development" in categories || "IDE" in categories) return DEVELOPMENT
            if (categories.any { TOKEN_TO_CATEGORY[it] == SOCIAL }) return SOCIAL
            for (category in categories) {
                TOKEN_TO_CATEGORY[category]?.let { return it }
            }
            return TOOLS
        }
    }
}

data class CatalogGeneration(
    val rootfsVersion: String,
    val metadataHash: String,
    val localDbGeneration: Long,
    val syncIndexGeneration: Long,
    val desktopGeneration: Long,
    val locale: String,
    val compatibilityVersion: String,
) {
    companion object {
        val EMPTY = CatalogGeneration(
            rootfsVersion = "",
            metadataHash = "",
            localDbGeneration = 0L,
            syncIndexGeneration = 0L,
            desktopGeneration = 0L,
            locale = "zh_CN",
            compatibilityVersion = "",
        )
    }
}

enum class StoreAction { OPEN, INSTALL, NONE }

/** Supply membership is independent of installation method, category and review status. */
enum class StoreSource { DOWNLOAD, BUILTIN, REGISTERED_LOCAL, LOCAL }

/** APK-owned center action; file associations and window identity remain independent. */
data class StoreOpenPolicy(val desktopId: String, val packageName: String, val openFromCenter: Boolean)

/** Build-time application copy, independent of online availability and launch policy. */
data class StorePresentation(
    val desktopId: String,
    val packageName: String,
    val version: String,
    val summary: String,
    val usageInstructions: String,
    val description: String = "",
    val name: String = "",
    val communityClient: Boolean = false,
    val softwareVersions: Map<String, String> = emptyMap(),
    val notice: String = "",
    val launchNotice: String = "",
    val resourceIntensive: Boolean = false,
    val categories: List<String> = emptyList(),
)

data class StoreItemSnapshot(
    val id: String,
    val componentId: String?,
    val appId: String,
    val desktopId: String,
    val packageNames: Set<String>,
    val name: String,
    val summary: String,
    val description: String,
    val storeCategory: StoreCategory,
    val iconRefs: List<IconRef>,
    val validation: ValidationStatus,
    val backend: BackendPolicy,
    val installed: Boolean,
    val launchable: Boolean,
    val installable: Boolean,
    val action: StoreAction,
    val disabledReason: String?,
    val availabilityReason: String?,
    val homepage: String?,
    val license: String?,
    val generation: CatalogGeneration,
    val localizedNames: Set<String> = emptySet(),
    val keywords: Set<String> = emptySet(),
    val version: String? = null,
    val usageInstructions: String = "",
    val openFromCenter: Boolean = true,
    val source: StoreSource = StoreSource.LOCAL,
    val communityClient: Boolean = false,
    val softwareVersion: String? = null,
    val notice: String = "",
    val launchNotice: String = "",
    val resourceIntensive: Boolean = false,
    val installedPackageVersion: String? = null,
    val updateVersion: String? = null,
    val managedAppImage: Boolean = false,
    val iconPngBase64: String? = null,
    val installationProfile: String? = null,
    val minimumWineVersion: String? = null,
) {
    // Supplied cards survive install/uninstall; unrelated local launchers keep a separate identity.
    val libraryKey: String get() = if (source == StoreSource.LOCAL) id else desktopId
}

data class StoreCatalogSnapshot(
    val generation: CatalogGeneration,
    val discover: List<StoreItemSnapshot>,
    val installed: List<StoreItemSnapshot>,
    val catalogAvailable: Boolean,
    val catalogError: String?,
    val clientVersion: String = "",
    val recommendationOrder: List<String> = emptyList(),
    val catalogVersion: String = clientVersion,
) {
    companion object {
        val EMPTY = StoreCatalogSnapshot(
            generation = CatalogGeneration.EMPTY,
            discover = emptyList(),
            installed = emptyList(),
            catalogAvailable = false,
            catalogError = null,
        )
    }
}

data class AppStreamParseResult(
    val components: List<StoreComponent>,
    val error: String? = null,
    val decodedBytes: Long = 0,
)
