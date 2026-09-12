package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalizedTextTest {
    @Test
    fun `resolves full locale then language then untagged then C`() {
        val text = LocalizedText(
            mapOf(
                "" to "Default",
                "C" to "POSIX",
                "zh-Hans-CN" to "简体",
                "zh-TW" to "臺灣",
                "en" to "English",
            ),
        )
        assertEquals("简体", text.resolve("zh_CN"))
        assertEquals("简体", text.resolve("zh-CN"))
        assertEquals("臺灣", text.resolve("zh_TW"))
        assertEquals("English", text.resolve("en_US"))
        assertEquals("Default", text.resolve("fr_FR"))
        assertEquals("Acme", LocalizedText(mapOf("" to "Acme")).resolve("zh_CN"))
        assertEquals("POSIX", LocalizedText(mapOf("C" to "POSIX")).resolve("zh_CN"))
        assertEquals("", LocalizedText(mapOf("ar" to "عربي")).resolve("zh_CN"))
    }
}
