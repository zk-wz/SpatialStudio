package com.zkwz.spatialstudio.catalog

/** One card per desktop entry; installed actions win by exact desktop identity. */
object StoreLibrary {
    fun filter(snapshot: StoreCatalogSnapshot, query: String, category: StoreCategory): List<StoreItemSnapshot> {
        val all = items(snapshot)
        val searched = if (query.isBlank()) all else StoreQuery.filter(all, query)
        return searched.filter { category == StoreCategory.ALL || it.storeCategory == category }
    }

    fun items(snapshot: StoreCatalogSnapshot): List<StoreItemSnapshot> {
        val byDesktop = LinkedHashMap<String, StoreItemSnapshot>()
        for (item in snapshot.discover + snapshot.installed) byDesktop[item.desktopId] = item
        val ranks = snapshot.recommendationOrder.withIndex().associate { it.value to it.index }
        return byDesktop.values.sortedWith(compareBy<StoreItemSnapshot> { ranks[it.desktopId] ?: Int.MAX_VALUE }
            .thenBy { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.desktopId })
    }
}
