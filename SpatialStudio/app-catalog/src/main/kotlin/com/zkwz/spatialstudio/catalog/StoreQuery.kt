package com.zkwz.spatialstudio.catalog

import java.util.Locale

/**
 * Local store search over names, localized/English names, summaries, keywords
 * and exact package names. Long descriptions are never searched.
 */
object StoreQuery {
    fun filter(items: List<StoreItemSnapshot>, query: String): List<StoreItemSnapshot> {
        val normalized = normalize(query)
        if (normalized.isEmpty()) {
            return items.sortedWith(nameIdOrder)
        }
        return items.mapNotNull { item ->
            val rank = rank(item, normalized) ?: return@mapNotNull null
            Ranked(item, rank)
        }.sortedWith(
            compareBy<Ranked> { it.rank }
                .thenComparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.item.name, b.item.name) }
                .thenBy { it.item.id },
        ).map { it.item }
    }

    private fun rank(item: StoreItemSnapshot, query: String): Int? {
        val names = (item.localizedNames + item.name).map(::normalize).filter { it.isNotEmpty() }
        val packages = item.packageNames.map(::normalize)
        if (names.any { it == query } || packages.any { it == query }) return RANK_EXACT
        if (names.any { it.startsWith(query) }) return RANK_PREFIX
        if (names.any { it.contains(query) }) return RANK_CONTAINS
        val keywords = item.keywords.map(::normalize)
        if (keywords.any { it == query || it.contains(query) }) return RANK_KEYWORD
        if (normalize(item.summary).contains(query)) return RANK_SUMMARY
        return null
    }

    internal fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace(WS, " ").trim()

    private val WS = Regex("\\s+")
    private const val RANK_EXACT = 0
    private const val RANK_PREFIX = 1
    private const val RANK_CONTAINS = 2
    private const val RANK_KEYWORD = 3
    private const val RANK_SUMMARY = 4
    private val nameIdOrder = Comparator<StoreItemSnapshot> { a, b ->
        val byName = String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
        if (byName != 0) byName else a.id.compareTo(b.id)
    }

    private data class Ranked(val item: StoreItemSnapshot, val rank: Int)
}
