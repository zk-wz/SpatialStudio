package com.zkwz.spatialstudio.catalog

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogTranslationsTest {
    @get:Rule val temporary = TemporaryFolder(File("../../tmp/catalog-language-tests").apply { mkdirs() })

    @Test fun localeRefreshChangesBuiltinNameWithoutChangingLaunchIdentity() {
        val root = temporary.newFolder()
        val home = temporary.newFolder()
        var locale = "zh_CN"
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") },
            curatedJson = { """{"apps":[],"presentations":[]}""" }, locale = { locale })
        store.refresh()
        val chinese = store.store.value.installed.single()
        assertEquals("终端", chinese.name)
        locale = "en_US"
        store.refresh()
        val english = store.store.value.installed.single()
        assertEquals("Terminal", english.name)
        assertEquals(chinese.desktopId, english.desktopId)
        assertEquals(chinese.action, english.action)
        assertEquals("en_US", store.store.value.generation.locale)
        locale = "zh_TW"
        store.refresh()
        assertEquals("终端", store.store.value.installed.single().name)
    }

    @Test fun offlineDownloadsAndUnknownAppsKeepSuppliedCopy() {
        assertEquals("启动等待时间较长", CatalogTranslations.text(
            "spatialstudio-pvz-fusion.desktop", "launchNotice", "en-US", "启动等待时间较长"))
        assertEquals("", CatalogTranslations.text("custom.desktop", "launchNotice", "en-US", ""))
        assertEquals("自装应用", CatalogTranslations.text("custom.desktop", "name", "en_US", "自装应用"))
        assertEquals("中文说明", CatalogTranslations.text("imv.desktop", "summary", "zh_CN", "中文说明"))
        assertEquals("中文说明", CatalogTranslations.text("imv.desktop", "summary", "en-GB", "中文说明"))
    }
}
