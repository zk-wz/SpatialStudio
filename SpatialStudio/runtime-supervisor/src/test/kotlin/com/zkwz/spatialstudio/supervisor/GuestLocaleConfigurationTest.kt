package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestLocaleConfigurationTest {
    @get:Rule val temporary = TemporaryFolder(File("../../tmp/localization-unit-tests").apply { mkdirs() })

    @Test fun preservesChineseRegionAndResolvesScriptOnlyLanguages() {
        val sources = setOf("zh_CN", "zh_TW", "zh_HK", "en_US", "ja_JP", "fr_FR", "sr_RS", "sr_RS@latin")
        for ((tag, expected) in listOf("zh-Hant" to "zh_TW", "zh-Hans" to "zh_CN",
            "zh-HK" to "zh_HK", "en" to "en_US", "ja-JP" to "ja_JP", "fr" to "fr_FR", "zh-Hant-US" to "zh_TW", "sr-Latn-RS" to "sr_RS@latin")) {
            assertEquals(expected, GuestLocaleConfiguration.sourceName(Locale.forLanguageTag(tag), sources))
        }
        assertEquals("zh_TW:zh", GuestLocaleConfiguration.languagePriority(Locale.forLanguageTag("zh-Hant")))
        assertNull(GuestLocaleConfiguration.sourceName(Locale.forLanguageTag("xx"), sources))
    }

    @Test fun compilesOnceThenReadsNewSystemLanguageForEachLaunch() = runTest {
        val root = temporary.newFolder()
        val sources = File(root, "usr/share/i18n/locales").apply { mkdirs() }
        for (name in listOf("zh_TW", "en_US")) File(sources, name).writeText("")
        var system = Locale.forLanguageTag("zh-Hant")
        val commands = mutableListOf<List<String>>()
        val config = GuestLocaleConfiguration({ root }, { system }, { argv ->
            commands += argv
            for (category in listOf("LC_CTYPE", "LC_TIME", "LC_MESSAGES/SYS_LC_MESSAGES")) {
                File(root, argv.last().removePrefix("/") + "/$category").apply { parentFile.mkdirs(); writeText("data") }
            }
            true
        })
        assertEquals("zh_TW.UTF-8", config.environment()["LANG"])
        assertEquals("zh_TW:zh", config.environment()["LANGUAGE"])
        config.environment()
        assertEquals(1, commands.size)
        system = Locale.US
        assertEquals("en_US.UTF-8", config.environment()["LANG"])
        assertEquals(2, commands.size)
        assertTrue(commands.all { it.take(2) == listOf("/usr/bin/localedef", "--no-archive") })
    }

    @Test fun failedCompilationDoesNotPublishACompletedLocale() = runTest {
        val root = temporary.newFolder()
        File(root, "usr/share/i18n/locales").mkdirs()
        File(root, "usr/share/i18n/locales/zh_CN").writeText("")
        var fallbacks = 0
        val config = GuestLocaleConfiguration({ root }, { Locale.CHINA }, { false }, { fallbacks++ })
        val env = config.environment()
        assertEquals("C.UTF-8", env["LANG"])
        assertEquals("zh_CN:zh", env["LANGUAGE"])
        assertFalse(File(root, "usr/lib/locale/zh_CN.utf8").exists())
        assertEquals(1, fallbacks)
    }
}
