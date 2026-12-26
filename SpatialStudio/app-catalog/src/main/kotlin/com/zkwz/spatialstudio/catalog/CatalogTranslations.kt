package com.zkwz.spatialstudio.catalog

import org.json.JSONObject

/** Host and confirmed directory copy, keyed by stable desktop identity and language tag. */
internal object CatalogTranslations {
    @Volatile var directory = JSONObject()
    private val document = JSONObject(checkNotNull(javaClass.getResourceAsStream("/catalog-translations.json"))
        .bufferedReader().use { it.readText() })

    fun text(desktopId: String, field: String, locale: String, fallback: String): String {
        val language = locale.substringBefore('_').substringBefore('-')
        return directory.optJSONObject(locale)?.optJSONObject(desktopId)?.optString(field, null)
            ?: directory.optJSONObject(language)?.optJSONObject(desktopId)?.optString(field, null)
            ?: document.optJSONObject(locale)?.optJSONObject(desktopId)?.optString(field, null)
            ?: document.optJSONObject(language)?.optJSONObject(desktopId)?.optString(field, null)
            ?: fallback
    }
}

/** Render retained transaction metadata with the current management language. */
fun catalogDisplayText(desktopId: String, field: String, locale: String, fallback: String): String =
    CatalogTranslations.text(desktopId, field, locale, fallback)
