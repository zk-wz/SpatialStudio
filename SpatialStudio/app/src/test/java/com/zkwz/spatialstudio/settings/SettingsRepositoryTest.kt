package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.supervisor.GuestFontSize
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @Test fun legacy150PercentMediumBecomesLargeButNewMediumRemains125() {
        val old = """{"schemaVersion":1,"home.startPage":"INSTALLED","store.defaultCategory":"ALL","linux.fontSize":"MEDIUM"}"""
        assertEquals(GuestFontSize.LARGE, SettingsCodec.decode(old).values.linuxFontSize)
        val saved = SettingsCodec.encode(AppPreferences(linuxFontSize = GuestFontSize.MEDIUM), JSONObject(old))
        assertEquals(GuestFontSize.MEDIUM, SettingsCodec.decode(saved).values.linuxFontSize)
        assertEquals(2, JSONObject(saved).getInt("linux.uiScaleRevision"))
    }
    @Test fun restartWaitsForQueuedFontSaveAndRefusesFailedSave() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        runCurrent()
        val save = repo.saveLinuxFontSize(GuestFontSize.MEDIUM)
        assertTrue(repo.fontSaving.value)
        assertFalse(repo.saveLinuxFontSize(GuestFontSize.LARGE).await())
        val restartReady = backgroundScope.async { repo.awaitFontSave() }
        runCurrent()
        assertTrue(save.await())
        assertTrue(restartReady.await())
        assertEquals(125, repo.preferences().linuxFontSize.percent)
        storage.failWrite = true
        assertFalse(repo.saveLinuxFontSize(GuestFontSize.LARGE).await())
        assertFalse(repo.awaitFontSave())
        assertEquals(GuestFontSize.MEDIUM, repo.preferences().linuxFontSize)
    }
    @Test fun removedExtraLargeMapsToLargeWithoutOverwritingUntilSave() = runTest {
        val original = """{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","linux.fontSize":"EXTRA_LARGE","future":{"keep":true}}"""
        val storage = MemoryStorage(original)
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        assertEquals(AppPreferences(HomeStartPage.DISCOVER, StoreCategory.OFFICE, GuestFontSize.LARGE), repo.preferences())
        assertNull(repo.snapshot.value.message)
        assertTrue(issues.isEmpty())
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
        assertTrue(repo.setStartPage(HomeStartPage.INSTALLED))
        val saved = JSONObject(storage.text!!)
        assertEquals("LARGE", saved.getString("linux.fontSize"))
        assertEquals("OFFICE", saved.getString("store.defaultCategory"))
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertEquals(GuestFontSize.LARGE, SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().linuxFontSize)
    }
    @Test fun oldSchemaDefaultsToOriginalFontAndAllSizesSurviveReopen() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","future":true}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(GuestFontSize.SMALL, repo.preferences().linuxFontSize)
        assertNull(repo.snapshot.value.message)
        for (size in GuestFontSize.entries) {
            assertTrue(repo.setLinuxFontSize(size))
            val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            assertEquals(AppPreferences(HomeStartPage.DISCOVER, StoreCategory.OFFICE, size), reopened.preferences())
            assertTrue(JSONObject(storage.text!!).getBoolean("future"))
        }
    }

    @Test fun invalidFontFallsBackIndependentlyAndWriteFailureDoesNotPublishSize() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","linux.fontSize":"UNKNOWN"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(AppPreferences(HomeStartPage.DISCOVER, StoreCategory.OFFICE), repo.preferences())
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(before, storage.text)
        assertEquals(GuestFontSize.SMALL, repo.snapshot.value.values.linuxFontSize)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertTrue(repo.setDefaultCategory(StoreCategory.MEDIA))
        assertEquals(GuestFontSize.LARGE, SettingsCodec.decode(storage.text).values.linuxFontSize)
    }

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
