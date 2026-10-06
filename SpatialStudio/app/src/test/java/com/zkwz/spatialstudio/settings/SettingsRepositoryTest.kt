package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.supervisor.GuestFontSize
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @Test fun keyboardPreferenceDefaultsSafelyAndPersistsWithOtherSettings() = runTest {
        for (stored in listOf("", ",\"linux.softKeyboardOnClick\":\"false\"", ",\"linux.softKeyboardOnClick\":0")) {
            assertFalse(SettingsCodec.decode("{\"schemaVersion\":1$stored}").values.linuxSoftKeyboardOnClick)
        }
        assertTrue(SettingsCodec.decode("""{"schemaVersion":1,"linux.softKeyboardOnClick":true}""").values.linuxSoftKeyboardOnClick)
        val storage = MemoryStorage("""{"schemaVersion":1,"future":{"keep":true},"app.language":"en"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val save = repo.saveLinuxSoftKeyboardOnClick(false)
        assertTrue(repo.keyboardSaving.value)
        assertFalse(repo.saveLinuxSoftKeyboardOnClick(true).await())
        assertTrue(save.await())
        assertFalse(repo.keyboardSaving.value)
        assertFalse(repo.preferences().linuxSoftKeyboardOnClick)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(reopened.preferences().linuxSoftKeyboardOnClick)
        assertEquals(DisplayLanguage.ENGLISH, reopened.preferences().displayLanguage)
        assertTrue(JSONObject(storage.text!!).getJSONObject("future").getBoolean("keep"))
        storage.failWrite = true
        assertFalse(repo.saveLinuxSoftKeyboardOnClick(true).await())
        assertFalse(repo.snapshot.value.values.linuxSoftKeyboardOnClick)
        assertFalse(SettingsCodec.decode(storage.text).values.linuxSoftKeyboardOnClick)
    }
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
        assertEquals(AppPreferences(GuestFontSize.LARGE), repo.preferences())
        assertNull(repo.snapshot.value.message)
        assertTrue(issues.isEmpty())
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        val saved = JSONObject(storage.text!!)
        assertEquals("LARGE", saved.getString("linux.fontSize"))
        assertFalse(saved.has("store.defaultCategory"))
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertEquals(GuestFontSize.LARGE, SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().linuxFontSize)
    }
    @Test fun savedSettingsDefaultToMediumAndAllSizesSurviveReopen() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","future":true}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(GuestFontSize.MEDIUM, repo.preferences().linuxFontSize)
        assertNull(repo.snapshot.value.message)
        for (size in GuestFontSize.entries) {
            assertTrue(repo.setLinuxFontSize(size))
            val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            assertEquals(AppPreferences(size), reopened.preferences())
            assertTrue(JSONObject(storage.text!!).getBoolean("future"))
        }
    }

    @Test fun invalidFontFallsBackIndependentlyAndWriteFailureDoesNotPublishSize() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","linux.fontSize":"UNKNOWN"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(AppPreferences(GuestFontSize.MEDIUM), repo.preferences())
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(before, storage.text)
        assertEquals(GuestFontSize.MEDIUM, repo.snapshot.value.values.linuxFontSize)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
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
    @Test fun unknownFieldsSurviveSizeSaveAndNavigationPreferencesAreNotWritten() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","future":{"keep":true}}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val saved = JSONObject(storage.text!!)
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertFalse(saved.has("home.startPage"))
        assertFalse(saved.has("store.defaultCategory"))
    }
    @Test fun saveFailureKeepsOldPublishedAndDurableValuesAndCanRetry() = runTest {
        val storage = MemoryStorage()
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(before, storage.text)
        assertEquals(AppPreferences(GuestFontSize.SMALL), repo.snapshot.value.values)
        assertFalse(repo.snapshot.value.message!!.contains("private"))
        assertEquals(listOf("save_failed"), issues)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(AppPreferences(GuestFontSize.LARGE), reopened.snapshot.value.values)
    }
    @Test fun concurrentSavesAreSerializedAndPersistPublishedValue() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        repeat(40) { launch { repo.setLinuxFontSize(if (it % 2 == 0) GuestFontSize.SMALL else GuestFontSize.LARGE) } }
        advanceUntilIdle()
        assertEquals(40, storage.writes)
        assertEquals(repo.snapshot.value.values, SettingsCodec.decode(storage.text).values)
    }
    @Test fun futureSchemaIsPreservedReadOnly() = runTest {
        val original = """{"schemaVersion":2,"home.startPage":"DISCOVER","unknown":"private"}"""
        val storage = MemoryStorage(original)
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertFalse(repo.snapshot.value.writable)
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
    }
    @Test fun readFailureDoesNotEnableOverwritingUnreadableFile() = runTest {
        val storage = MemoryStorage().apply { failRead = true }
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(0, storage.writes)
        storage.failRead = false
        repo.reload()
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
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
}
