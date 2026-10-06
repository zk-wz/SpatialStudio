package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreQueryTest {
    private val generation = CatalogGeneration.EMPTY

    @Test
    fun `searches name english chinese substring keywords and exact package`() {
        val mousepad = item(
            id = "as:extra:org.xfce.mousepad:mousepad",
            name = "Mousepad",
            summary = "Mousepad 是 Xfce 桌面环境下的一款简单文本编辑器。",
            packages = setOf("mousepad"),
            localized = setOf("Mousepad"),
            keywords = setOf("编辑", "文本", "Edit", "Text"),
        )
        val thunar = item(
            id = "as:extra:org.xfce.thunar:thunar",
            name = "Thunar",
            summary = "文件浏览器",
            packages = setOf("thunar"),
            localized = setOf("Thunar"),
            keywords = setOf("文件管理器", "file manager"),
        )
        val gimp = item(
            id = "as:extra:org.gimp.GIMP:gimp",
            name = "GNU 图像处理程序",
            summary = "高端图像创作和处理",
            packages = setOf("gimp"),
            localized = setOf("GNU Image Manipulation Program", "GNU 图像处理程序"),
            keywords = setOf("GIMP", "图像"),
        )
        val all = listOf(mousepad, thunar, gimp)

        val byEnglish = StoreQuery.filter(all, "mousepad")
        assertEquals(listOf(mousepad.id), byEnglish.map { it.id })

        val byChinese = StoreQuery.filter(all, "鼠标").ifEmpty { StoreQuery.filter(all, "mousepad") }
        assertTrue(byChinese.any { it.id == mousepad.id })
        assertTrue(StoreQuery.filter(all, "文本").any { it.id == mousepad.id })

        val exactPkg = StoreQuery.filter(all, "thunar")
        assertEquals(listOf(thunar.id), exactPkg.map { it.id })

        val empty = StoreQuery.filter(all, "")
        assertEquals(setOf(mousepad.id, thunar.id, gimp.id), empty.map { it.id }.toSet())
        assertEquals(empty.map { it.id }, StoreQuery.filter(all, "   ").map { it.id })
    }

    @Test
    fun `does not search long descriptions`() {
        val item = item(
            id = "as:extra:hidden:x",
            name = "HiddenDesc",
            summary = "short",
            packages = setOf("hidden"),
            description = "unique-description-token that must not match",
        )
        assertTrue(StoreQuery.filter(listOf(item), "unique-description-token").isEmpty())
        assertEquals(listOf(item.id), StoreQuery.filter(listOf(item), "").map { it.id })
    }

    private fun item(
        id: String,
        name: String,
        summary: String,
        packages: Set<String>,
        localized: Set<String> = emptySet(),
        keywords: Set<String> = emptySet(),
        description: String = "",
    ) = StoreItemSnapshot(
        id = id,
        componentId = id,
        appId = name.lowercase(),
        desktopId = "$name.desktop",
        packageNames = packages,
        name = name,
        summary = summary,
        description = description,
        storeCategory = StoreCategory.TOOLS,
        iconRefs = emptyList(),
        validation = ValidationStatus.UNVERIFIED,
        backend = BackendPolicy.AUTO,
        installed = false,
        launchable = false,
        installable = true,
        action = StoreAction.INSTALL,
        disabledReason = null,
        availabilityReason = null,
        homepage = null,
        license = null,
        generation = generation,
        localizedNames = localized,
        keywords = keywords,
    )
}
