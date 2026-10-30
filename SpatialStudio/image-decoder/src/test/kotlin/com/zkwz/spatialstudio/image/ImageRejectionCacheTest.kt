package com.zkwz.spatialstudio.image

import org.junit.Assert.*
import org.junit.Test

class ImageRejectionCacheTest {
    private fun key(bytes: String = "image", kind: Int = 1, width: Int = 0, height: Int = 0) =
        ImageRejectionCache.Key(bytes, kind, width, height)

    @Test fun exactContentAndOutputParametersAreRequired() {
        val cache = ImageRejectionCache()
        cache.record(key(), -15)
        assertEquals(-15, cache.find(key())?.code)
        assertNull(cache.find(key("changed")))
        assertNull(cache.find(key(kind = 2)))
        assertNull(cache.find(key(width = 32, height = 32)))
        assertEquals(1L, cache.snapshot().single().hits)
    }

    @Test fun transientBudgetAndUnknownFailuresAreRetried() {
        val cache = ImageRejectionCache()
        for (code in listOf(-1, -11, -12, -13, -17, -18, -19, 0, 1)) {
            cache.record(key(), code)
            assertNull(cache.find(key()))
        }
        for (code in listOf(-14, -15, -16)) {
            cache.record(key(), code)
            assertEquals(code, cache.find(key())?.code)
        }
    }

    @Test fun leastRecentlyUsedRejectionsAreEvictedAndSnapshotsAreIndependent() {
        val cache = ImageRejectionCache(2)
        cache.record(key("a"), -14)
        cache.record(key("b"), -15)
        val snapshot = cache.snapshot()
        cache.find(key("a"))
        cache.record(key("c"), -16)
        assertNull(cache.find(key("b")))
        assertEquals(-14, cache.find(key("a"))?.code)
        assertEquals(-16, cache.find(key("c"))?.code)
        assertEquals(0L, snapshot.first().hits)
        cache.clear()
        assertTrue(cache.snapshot().isEmpty())
    }
}
