package com.zkwz.spatialstudio.translation

import org.junit.Assert.*
import org.junit.Test

class TranslationPolicyTest {
    @Test fun languageCodesDirectionsAndProviderPromptsUseTheSelectedLanguage() {
        assertEquals(TranslationLanguage.entries.size, TranslationLanguage.entries.map { it.code }.toSet().size)
        assertEquals(TranslationLanguage.AUTO, TranslationLanguage.fromCode("unknown"))
        assertEquals(TranslationLanguage.JAPANESE, TranslationPolicy.detectLanguage("今日は晴れです"))
        assertEquals(TranslationLanguage.KOREAN, TranslationPolicy.detectLanguage("안녕하세요"))
        assertEquals("zh-Hant", TranslationService.bingLanguage(TranslationLanguage.TRADITIONAL_CHINESE))
        assertEquals("auto-detect", TranslationService.bingLanguage(TranslationLanguage.AUTO))
        val direction = TranslationPolicy.direction("Hello", TranslationLanguage.AUTO, TranslationLanguage.FRENCH)
        assertEquals(TranslationLanguage.FRENCH, direction.target)
        assertTrue(TranslationService.deepseekInstruction(direction).contains("French"))
        assertEquals(TranslationLanguage.ENGLISH,
            TranslationPolicy.direction("你好", TranslationLanguage.TRADITIONAL_CHINESE, TranslationLanguage.AUTO).target)
        assertEquals(TranslationLanguage.CHINESE, TranslationPolicy.direction("こんにちは", TranslationLanguage.AUTO, TranslationLanguage.AUTO).target)
    }
    @Test fun automaticChineseEnglishDirection() {
        assertEquals(TranslationLanguage.CHINESE, direction("Hello, world!").target)
        assertEquals(TranslationLanguage.ENGLISH, direction("你好，世界").target)
        assertEquals(TranslationLanguage.ENGLISH, direction("这是 PICO OS 6").target)
        assertEquals(TranslationLanguage.ENGLISH, direction("𠀀").target)
    }
    @Test fun explicitLanguageOverridesDetection() {
        assertEquals(TranslationDirection(TranslationLanguage.ENGLISH, TranslationLanguage.CHINESE),
            TranslationPolicy.direction("你好", TranslationLanguage.ENGLISH, TranslationLanguage.AUTO))
        assertEquals(TranslationLanguage.ENGLISH, TranslationPolicy.direction("Hello", TranslationLanguage.AUTO, TranslationLanguage.ENGLISH).target)
    }
    @Test fun defaultChordsAndConflictsIncludeScreenshot() {
        val value = TranslationPreferences()
        assertEquals(listOf("8:4", "9:4", "10:4", "11:4"), TranslationAction.entries.map(value::binding))
        assertFalse(value.hasConflicts(listOf("131:0", "133:0", "133:1")))
        assertTrue(value.withBinding(TranslationAction.INPUT, "8:4").hasConflicts())
        assertTrue(value.hasConflicts(listOf("8:4")))
        assertFalse(value.copy(bindings = TranslationAction.entries.associateWith { null }).hasConflicts())
    }
    @Test fun responsesKeepAllSegmentsAndRejectWrongShapes() {
        assertEquals("第一句。第二句。", TranslationService.googleText("[[[\"第一句。\",\"First.\"],[\"第二句。\",\"Second.\"]],null,\"en\"]"))
        assertEquals("你好", TranslationService.bingText("[{\"translations\":[{\"text\":\"你好\",\"to\":\"zh-Hans\"}]}]"))
        assertEquals("Hello", TranslationService.deepseekText("{\"choices\":[{\"message\":{\"content\":\" Hello \"}}]}"))
        assertThrows(Exception::class.java) { TranslationService.deepseekText("{\"error\":{\"message\":\"Denied\"}}") }
    }
    @Test fun bingSessionExtractionRequiresAllSessionFields() {
        val value = TranslationService.bingSession("IG:\"session\" data-iid=\"translator.123\" var params_AbusePreventionHelper = [123,\"token\",3600];")
        assertEquals("123", value.key)
        assertEquals("translator.123", value.iid)
        assertThrows(TranslationException::class.java) { TranslationService.bingSession("unavailable") }
    }
    private fun direction(text: String) = TranslationPolicy.direction(text, TranslationLanguage.AUTO, TranslationLanguage.AUTO)
}
