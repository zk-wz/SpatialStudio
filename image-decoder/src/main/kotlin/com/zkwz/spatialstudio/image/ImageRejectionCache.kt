package com.zkwz.spatialstudio.image

/** Only immutable, content-addressed parser refusals are memoized; never transport/budget failures. */
internal class ImageRejectionCache(private val capacity: Int = 32) {
    data class Key(val sha256: String, val kind: Int, val width: Int, val height: Int)
    data class Entry(val key: Key, val code: Int, var hits: Long = 0)
    private val entries = LinkedHashMap<Key, Entry>(capacity, 0.75f, true)

    init { require(capacity in 1..32) }

    fun find(key: Key): Entry? = entries[key]?.also { it.hits++ }

    fun record(key: Key, code: Int) {
        // Invalid image, unsupported features and forbidden external resources
        // are deterministic for these exact bytes and output parameters.
        if (code !in setOf(-14, -15, -16)) return
        entries[key] = Entry(key, code)
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }

    fun snapshot(): List<Entry> = entries.values.map { it.copy() }
    fun clear() = entries.clear()
}
