package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.catalog.StoreCategory
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    private class MemoryStorage(var text: String? = null) : SettingsStorage {
        var failRead = false
        var failWrite = false
        var writes = 0
        override fun read(): String? { if (failRead) error("private contents"); return text }
        override fun write(contents: String) {
            if (failWrite) error("private contents")
            text = contents; writes++
        }
    }
    @Test fun absentSettingsUseDefaultsWithoutWritingOrTouchingOtherData() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.snapshot.value.ready)
        runCurrent()
        assertEquals(AppPreferences(), repo.snapshot.value.values)
        assertTrue(repo.snapshot.value.writable)
        assertNull(storage.text)
        assertEquals(0, storage.writes)
    }
    @Test fun badFieldDoesNotResetValidFieldAndUnknownFieldsSurviveSave() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":42,"store.defaultCategory":"OFFICE","future":{"keep":true}}""")
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        runCurrent()
        assertEquals(AppPreferences(defaultCategory = StoreCategory.OFFICE), repo.snapshot.value.values)
        assertEquals(listOf("field_fallback"), issues)
        assertTrue(repo.setStartPage(HomeStartPage.DISCOVER))
        val saved = JSONObject(storage.text!!)
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertEquals("OFFICE", saved.getString("store.defaultCategory"))
    }
    @Test fun saveFailureKeepsOldPublishedAndDurableValuesAndCanRetry() = runTest {
        val storage = MemoryStorage()
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        assertTrue(repo.setStartPage(HomeStartPage.DISCOVER))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setDefaultCategory(StoreCategory.MEDIA))
        assertEquals(before, storage.text)
        assertEquals(AppPreferences(HomeStartPage.DISCOVER), repo.snapshot.value.values)
        assertFalse(repo.snapshot.value.message!!.contains("private"))
        assertEquals(listOf("save_failed"), issues)
        storage.failWrite = false
        assertTrue(repo.setDefaultCategory(StoreCategory.MEDIA))
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(AppPreferences(HomeStartPage.DISCOVER, StoreCategory.MEDIA), reopened.snapshot.value.values)
    }
    @Test fun concurrentFieldUpdatesWaitForLoadAndDoNotLoseOtherFields() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        repeat(40) {
            launch { repo.setStartPage(HomeStartPage.DISCOVER) }
            launch { repo.setDefaultCategory(StoreCategory.OFFICE) }
        }
        advanceUntilIdle()
        assertEquals(AppPreferences(HomeStartPage.DISCOVER, StoreCategory.OFFICE), repo.snapshot.value.values)
        assertEquals(80, storage.writes)
        assertEquals(repo.snapshot.value.values, SettingsCodec.decode(storage.text).values)
    }
    @Test fun futureSchemaIsPreservedReadOnly() = runTest {
        val original = """{"schemaVersion":2,"home.startPage":"DISCOVER","unknown":"private"}"""
        val storage = MemoryStorage(original)
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setStartPage(HomeStartPage.INSTALLED))
        assertFalse(repo.snapshot.value.writable)
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
    }
    @Test fun readFailureDoesNotEnableOverwritingUnreadableFile() = runTest {
        val storage = MemoryStorage().apply { failRead = true }
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setDefaultCategory(StoreCategory.MEDIA))
        assertEquals(0, storage.writes)
        storage.failRead = false
        repo.reload()
        assertTrue(repo.setDefaultCategory(StoreCategory.MEDIA))
    }
    @Test fun malformedAndOversizedDocumentsHaveBoundedFallbackWithoutImplicitWrite() = runTest {
        for (text in listOf("{broken", "{} trailing", "[{}]", "{".repeat(10000), "x".repeat(SettingsCodec.MAX_BYTES + 1))) {
            val storage = MemoryStorage(text)
            val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            runCurrent()
            assertEquals(AppPreferences(), repo.snapshot.value.values)
            assertEquals(text, storage.text)
            assertEquals(0, storage.writes)
            assertTrue(repo.snapshot.value.ready)
        }
    }
    @Test fun restoringOneCategoryDefaultPreservesOtherPreference() = runTest {
        val repo = SettingsRepository(MemoryStorage(), this, StandardTestDispatcher(testScheduler))
        repo.setStartPage(HomeStartPage.DISCOVER)
        repo.setDefaultCategory(StoreCategory.MEDIA)
        repo.setDefaultCategory(StoreCategory.ALL)
        assertEquals(AppPreferences(HomeStartPage.DISCOVER), repo.snapshot.value.values)
        repo.setDefaultCategory(StoreCategory.OFFICE)
        repo.setStartPage(HomeStartPage.INSTALLED)
        assertEquals(AppPreferences(defaultCategory = StoreCategory.OFFICE), repo.snapshot.value.values)
    }
}
