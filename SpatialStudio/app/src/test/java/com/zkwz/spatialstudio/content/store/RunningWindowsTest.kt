package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.*
import org.junit.Assert.*
import org.junit.Test

class RunningWindowsTest {
    @Test
    fun `media identity never comes from matching linux app id`() {
        val linux = record("linux", WindowContentSource.LINUX, title = "Document")
        val media = record("media", WindowContentSource.HOST_MEDIA, title = "Video")
        val items = runningWindowItems(listOf(media, linux), listOf(app("desktop")))
        assertEquals(listOf("linux", "media"), items.map { it.windowId.raw })
        assertEquals(WindowContentSource.LINUX, items[0].contentSource)
        assertEquals(WindowContentSource.HOST_MEDIA, items[1].contentSource)
        assertEquals("Application", items[0].name)
        assertEquals("Linux 应用 · 已打开 · Document", items[0].description)
        assertEquals("Video", items[1].name)
        assertEquals("内置媒体 · 已打开", items[1].description)
    }

    @Test
    fun `lifecycle controls actions without calling an opening container ready`() {
        val records = WindowState.entries.map { record(it.name, WindowContentSource.LINUX, state = it) }
        val items = runningWindowItems(records, emptyList()).associateBy { it.windowId.raw }
        assertFalse(items.containsKey("CLOSED"))
        assertTrue(items.getValue("OPEN").canClose)
        assertFalse(items.getValue("OPENING").canClose)
        assertFalse(items.getValue("CLOSING").canClose)
        assertEquals("Linux 应用 · 正在打开", items.getValue("OPENING").description)
        assertEquals("Linux 应用 · 正在关闭", items.getValue("CLOSING").description)
    }

    @Test
    fun `issued paper is independently managed but its notebook editing panels are not`() {
        val paper = record("paper", WindowContentSource.HOST_NOTE_PAPER, title = "便签")
        val editor = record("editor", WindowContentSource.HOST_WIDGET_MENU)
        val clipboard = record("clipboard", WindowContentSource.HOST_WIDGET_MENU)
        val items = runningWindowItems(listOf(editor, clipboard, paper), emptyList())
        assertEquals(listOf(paper.windowId), items.map { it.windowId })
        assertEquals("便签 · 已打开", items.single().description)
    }

    @Test
    fun `placed objects and saved notes remain separately recallable windows`() {
        val notes = record("notes", WindowContentSource.HOST_WIDGETS)
        val props = record("props", WindowContentSource.HOST_PLACED_PROPS)
        val items = runningWindowItems(listOf(notes, props), emptyList()).associateBy { it.windowId }
        assertEquals("已保存的便签", items.getValue(notes.windowId).name)
        assertEquals("已放置的空间物体", items.getValue(props.windowId).name)
    }

    @Test
    fun `ambiguous app id and missing titles use safe presentation fallbacks`() {
        val linux = record("linux", WindowContentSource.LINUX, title = "Specific window")
        val media = record("media", WindowContentSource.HOST_MEDIA, title = " ")
        val items = runningWindowItems(listOf(linux, media), listOf(app("first"), app("second")))
        assertEquals("Specific window", items[0].name)
        assertEquals("内置媒体", items[1].name)
        assertEquals("Linux 应用", runningWindowItems(listOf(linux.copy(title = null)), emptyList()).single().name)
    }

    private fun record(id: String, source: WindowContentSource, title: String? = null, state: WindowState = WindowState.OPEN) =
        WindowRecord(WindowId(id), source, "container", "tag", "main", state, null, appId = "shared", title = title)

    private fun app(id: String) = StoreItemSnapshot(
        id = id, componentId = null, appId = "shared", desktopId = "$id.desktop",
        packageNames = emptySet(), name = "Application", summary = "", description = "",
        storeCategory = StoreCategory.TOOLS, iconRefs = emptyList(), validation = ValidationStatus.UNVERIFIED,
        backend = BackendPolicy.NATIVE_WAYLAND, installed = true, launchable = true,
        installable = false, action = StoreAction.OPEN, disabledReason = null, availabilityReason = null,
        homepage = null, license = null, generation = CatalogGeneration.EMPTY,
    )
}
