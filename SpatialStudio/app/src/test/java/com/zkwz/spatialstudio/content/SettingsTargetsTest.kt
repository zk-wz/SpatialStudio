package com.zkwz.spatialstudio.content

import org.junit.Assert.*
import org.junit.Test

class SettingsTargetsTest {
    @Test fun searchFindsActualDestinationsByNameDescriptionAndCategory() {
        assertEquals(listOf(SettingsTarget.ROOTFS), searchSettings("rootfs"))
        assertEquals(listOf(SettingsTarget.SESSION), searchSettings("PROOT  会话"))
        assertEquals(listOf(SettingsTarget.DIAGNOSTICS), searchSettings("诊断 导出"))
        assertEquals(listOf(SettingsTarget.MEDIA), searchSettings("视频"))
        assertEquals(listOf(SettingsTarget.BENCHMARK, SettingsTarget.ADVANCED), searchSettings("高级工具"))
    }
    @Test fun emptyAndUnknownQueriesDoNotInventSettings() {
        assertEquals(SettingsTarget.entries, searchSettings("  "))
        assertTrue(searchSettings("不存在的日志正文").isEmpty())
        assertTrue(searchSettings("环绕").isEmpty())
        assertTrue(searchSettings("rootfs 诊断").isEmpty())
    }
    @Test fun mediaRouteReturnsFromSettingsWithoutInventingCatalogDetail() {
        val media = AppCenterRoute(StorePage.MEDIA)
        assertEquals(media, AppCenterRoute.restore(media.select(StorePage.SETTINGS).save()).back())
        assertEquals(media, media.showDetail("not-a-linux-catalog-entry"))
    }
}
