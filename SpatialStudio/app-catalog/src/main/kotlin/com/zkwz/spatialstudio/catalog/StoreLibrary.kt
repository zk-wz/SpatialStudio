package com.zkwz.spatialstudio.catalog

/** One card per desktop entry; installed actions win by exact desktop identity. */
object StoreLibrary {
    fun filter(snapshot: StoreCatalogSnapshot, query: String, category: StoreCategory): List<StoreItemSnapshot> {
        val all = items(snapshot)
        val searched = if (query.isBlank()) all else StoreQuery.filter(all, query)
        return searched.filter {
            if (category == StoreCategory.ALL) it.source == StoreSource.DOWNLOAD else it.storeCategory == category
        }
    }

    fun items(snapshot: StoreCatalogSnapshot): List<StoreItemSnapshot> {
        val byDesktop = LinkedHashMap<String, StoreItemSnapshot>()
        for (item in snapshot.discover) byDesktop[item.desktopId] = item
        for (item in snapshot.installed) {
            val supplied = byDesktop[item.desktopId]
            // An unrelated local entry with the same desktop ID cannot replace a supplied card.
            if (supplied != null && item.source == StoreSource.LOCAL) {
                byDesktop[item.id] = item
            } else byDesktop[item.desktopId] = item
        }
        val ranks = snapshot.recommendationOrder.withIndex().associate { it.value to it.index }
        return byDesktop.values.sortedWith(compareBy<StoreItemSnapshot> {
            if (it.source == StoreSource.LOCAL) Int.MAX_VALUE else ranks[it.desktopId] ?: Int.MAX_VALUE
        }
            .thenBy { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.desktopId })
    }
}
