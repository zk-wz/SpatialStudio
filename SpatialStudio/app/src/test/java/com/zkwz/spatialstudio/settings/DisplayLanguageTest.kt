package com.zkwz.spatialstudio.settings

import java.util.Locale
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DisplayLanguageTest {
    @Test fun chineseVariantsUseChineseOtherLanguagesUseEnglish() {
        for (tag in listOf("zh", "zh-CN", "zh-TW", "zh-HK", "zh-Hant", "zh-Hans-SG"))
            assertEquals(tag, DisplayLanguage.CHINESE, DisplayLanguage.forSystem(Locale.forLanguageTag(tag)))
        for (tag in listOf("en-US", "ja-JP", "de-DE", "fr", "und"))
            assertEquals(tag, DisplayLanguage.ENGLISH, DisplayLanguage.forSystem(Locale.forLanguageTag(tag)))
    }

    @Test fun languagePersistsWithFontAndUnknownFieldsAndFailurePreservesPreference() = runTest {
        var contents: String? = """{"schemaVersion":1,"future":true}"""
        var fail = false
        val storage = object : SettingsStorage {
            override fun read() = contents
            override fun write(value: String) { if (fail) error("write"); contents = value }
        }
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertNull(repo.preferences().displayLanguage)
        assertTrue(repo.saveDisplayLanguage(DisplayLanguage.ENGLISH).await())
        assertTrue(JSONObject(contents!!).getBoolean("future"))
        assertEquals(DisplayLanguage.ENGLISH, SettingsCodec.decode(contents).values.displayLanguage)
        fail = true
        assertFalse(repo.saveDisplayLanguage(DisplayLanguage.CHINESE).await())
        assertEquals(DisplayLanguage.ENGLISH, repo.preferences().displayLanguage)
        fail = false
        assertTrue(repo.saveDisplayLanguage(null).await())
        assertFalse(JSONObject(contents!!).has("app.language"))
    }

    @Test fun unknownLanguageFallsBackToSystemWithoutChangingStoredDocument() {
        val text = """{"schemaVersion":1,"app.language":"future"}"""
        val decoded = SettingsCodec.decode(text)
        assertNull(decoded.values.displayLanguage)
        assertEquals("future", decoded.document.getString("app.language"))
    }
}
