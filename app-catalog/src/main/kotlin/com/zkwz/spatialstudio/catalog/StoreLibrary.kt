package com.zkwz.spatialstudio.catalog

/** Installed actions replace the matching offer, never an unrelated card. */
object StoreLibrary {
    fun filter(snapshot: StoreCatalogSnapshot, query: String, category: StoreCategory): List<StoreItemSnapshot> =
        filter(items(snapshot), query, category)

    fun filter(library: List<StoreItemSnapshot>, query: String, category: StoreCategory,
        installedOnly: Boolean = false): List<StoreItemSnapshot> {
        val candidates = if (category == StoreCategory.ALL && !installedOnly) library else library.filter {
            (category == StoreCategory.ALL || it.storeCategory == category) && (!installedOnly || it.installed)
        }
        return if (query.isBlank()) candidates else StoreQuery.filter(candidates, query)
    }

    fun items(snapshot: StoreCatalogSnapshot): List<StoreItemSnapshot> {
        val cards = snapshot.discover.associateByTo(LinkedHashMap(), StoreItemSnapshot::libraryKey)
        snapshot.installed.associateByTo(cards, StoreItemSnapshot::libraryKey)
        val ranks = snapshot.recommendationOrder.withIndex().associate { it.value to it.index }
        return cards.values.sortedWith(compareBy<StoreItemSnapshot> {
            if (it.source == StoreSource.LOCAL) Int.MAX_VALUE else ranks[it.desktopId] ?: Int.MAX_VALUE
        }
            .thenBy { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.desktopId })
    }
}
