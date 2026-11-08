package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class WindowMetadataTest {
    private val a = WindowId("a")
    private val b = WindowId("b")
    private val title = WindowMetadataKey("test.title", String::class.java)

    @Test fun staleUnknownAndUnregisteredBatchesCannotPartiallyCommit() {
        val live = mutableSetOf(a)
        val store = WindowMetadataStore(live::contains).also { it.register(title) }
        assertTrue(store.commit(0, listOf(WindowMetadataMutation.Put(a, title, "first"))))
        assertFalse(store.commit(0, listOf(WindowMetadataMutation.Put(a, title, "stale"))))
        assertFalse(store.commit(1, listOf(WindowMetadataMutation.Put(a, title, "second"), WindowMetadataMutation.Put(b, title, "unknown"))))
        val other = WindowMetadataKey("other", String::class.java)
        assertFalse(store.commit(1, listOf(WindowMetadataMutation.Put(a, title, "second"), WindowMetadataMutation.Remove(a, other))))
        live.remove(a)
        assertFalse(store.commit(1, listOf(WindowMetadataMutation.Put(a, title, "closed"))))
        assertEquals("first", store.get(a, title))
        assertEquals(1L, store.revision)
    }

    @Test fun legalNoOpsDoNotPublishAndRealCloseRemovesAllDomainData() {
        val store = WindowMetadataStore { it == a }.also { it.register(title) }
        assertTrue(store.commit(0, listOf(WindowMetadataMutation.Put(a, title, "same"))))
        assertTrue(store.commit(1, listOf(WindowMetadataMutation.Put(a, title, "same"))))
        assertTrue(store.commit(1, listOf(WindowMetadataMutation.Remove(a, title), WindowMetadataMutation.Put(a, title, "same"))))
        assertEquals(1L, store.revision)
        store.removeWindow(a)
        assertNull(store.get(a, title))
        assertEquals(2L, store.revision)
        store.removeWindow(a)
        assertEquals(2L, store.revision)
    }

    @Test fun presentationAndUserIntentCommitAsOneTransactionAndRealCloseClearsBoth() {
        val live = mutableSetOf(a)
        val store = WindowMetadataStore(live::contains).also(ShellMetadata::register)
        val memory = ShellPresentationMemory(
            com.pico.spatial.core.math.Vector3(0f, 1f, -2f),
            com.pico.spatial.core.math.EulerAngles(0f, 45f, 0f), 900f,
            ShellStageReference(com.pico.spatial.core.math.Vector3(2f, 0f, 0f), com.pico.spatial.core.math.Quat()))
        assertTrue(store.commit(0, listOf(
            WindowMetadataMutation.Put(a, ShellMetadata.presentation, memory),
            WindowMetadataMutation.Put(a, ShellMetadata.windowOptions, ShellWindowOptions(minimized = true)))))
        assertEquals(memory, store.get(a, ShellMetadata.presentation))
        assertTrue(store.get(a, ShellMetadata.windowOptions)!!.minimized)
        // A batch that cannot type-check one key leaves the previous presentation untouched.
        assertFalse(store.commit(1, listOf(
            WindowMetadataMutation.Put(a, ShellMetadata.windowOptions, ShellWindowOptions()),
            WindowMetadataMutation.Put(a, WindowMetadataKey(ShellMetadata.freeLayout.name, String::class.java), "not-a-layout"))))
        assertEquals(memory, store.get(a, ShellMetadata.presentation))
        assertTrue(store.get(a, ShellMetadata.windowOptions)!!.minimized)
        store.removeWindow(a)
        assertNull(store.get(a, ShellMetadata.presentation))
        assertNull(store.get(a, ShellMetadata.windowOptions))
    }

    @Test fun sameNameSameTypeIsReusableButDifferentTypesFail() {
        val store = WindowMetadataStore { true }.also { it.register(title) }
        val same = WindowMetadataKey("test.title", String::class.java)
        store.register(same)
        assertTrue(store.commit(0, listOf(WindowMetadataMutation.Put(a, same, "retained"))))
        assertEquals("retained", store.get(a, title))
        try {
            store.register(WindowMetadataKey("test.title", java.lang.Long::class.java))
            fail("type conflict accepted")
        } catch (_: IllegalArgumentException) { }
        assertEquals("retained", store.get(a, title))
    }
}
