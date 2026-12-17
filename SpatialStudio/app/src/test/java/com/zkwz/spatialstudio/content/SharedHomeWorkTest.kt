package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.catalog.BackendPolicy
import com.zkwz.spatialstudio.catalog.CatalogGeneration
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreSource
import com.zkwz.spatialstudio.catalog.ValidationStatus
import com.zkwz.spatialstudio.content.onboarding.RecentApp
import com.zkwz.spatialstudio.content.onboarding.RecentFile
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WindowState
import org.junit.Assert.*
import org.junit.Test

class SharedHomeWorkTest {
    private val editor = application("editor", installed = true)
    private val viewer = application("viewer")
    private val browser = application("browser")
    private val mail = application("mail")
    private val installed = listOf(editor, application("terminal", installed = true, source = StoreSource.BUILTIN))
    private val discovery = listOf(viewer, application("editor"), browser, mail,
        application("unavailable").copy(installable = false, action = StoreAction.NONE))
    private val store = StoreCatalogSnapshot.EMPTY.copy(installed = installed, discover = discovery)
    private val editorRecent = RecentApp(editor.desktopId, 10L)
    private val catalog = HomeWorkCatalog(store, recommendationSeed = 7)
    private val window = WindowRecord(WindowId("editor"), WindowContentSource.LINUX, "linux", "tag", "main",
        WindowState.OPEN, null, appId = editor.desktopId, title = "Document")

    @Test fun threeUsableRecordsStillRecommendAndInstalledEntryWins() {
        val recent = listOf(editorRecent, RecentApp("uninstalled.desktop", 11L))
        val files = listOf(recentFile(1), recentFile(2))
        val work = catalog.history(recent, files)
        assertFalse(work.continuing)
        val actions = work.items.map { (it as HomeWorkItem.App).entry }.associate { it.desktopId to it.action }
        assertEquals(mapOf(editor.desktopId to StoreAction.OPEN, viewer.desktopId to StoreAction.INSTALL,
            browser.desktopId to StoreAction.INSTALL, mail.desktopId to StoreAction.INSTALL), actions)
        assertSame(work, catalog.history(emptyList(), emptyList()))
        assertEquals(work, HomeWorkCatalog(store.copy(discover = discovery.reversed()), 7).history(recent, files))
    }

    @Test fun fourthUsableRecordSwitchesToOrderedRecentWork() {
        val work = catalog.history(listOf(editorRecent), (1..3).map(::recentFile))
        assertTrue(work.continuing)
        assertEquals(listOf(HomeWorkItem.App(editor), HomeWorkItem.File(recentFile(3)),
            HomeWorkItem.File(recentFile(2)), HomeWorkItem.File(recentFile(1))), work.items)
    }

    @Test fun activeWindowsReplaceOnlyMatchingHistoryAndPreserveRegistrationAndTieOrder() {
        val history = catalog.history(listOf(editorRecent.copy(openedAt = 2L)), (1..3).map(::recentFile))
        val other = window.copy(windowId = WindowId("other"), appId = null, title = null, applicationName = "Other")
        val work = catalog.withWindows(history, listOf(window, other, window.copy(state = WindowState.CLOSING),
            window.copy(contentSource = WindowContentSource.HOST_IMAGE)))
        assertEquals(listOf(HomeWorkItem.Window(other.windowId, "Other", null),
            HomeWorkItem.Window(window.windowId, "Document", editor), HomeWorkItem.File(recentFile(3)),
            HomeWorkItem.File(recentFile(2)), HomeWorkItem.File(recentFile(1))), work.items)
        assertEquals(listOf(HomeWorkItem.File(recentFile(3)), HomeWorkItem.App(editor),
            HomeWorkItem.File(recentFile(2)), HomeWorkItem.File(recentFile(1))), catalog.withWindows(history, emptyList()).items)
    }

    @Test fun focusAndEndpointChangesDoNotInvalidateListsButMembershipLabelsAndActionsDo() {
        val other = window.copy(windowId = WindowId("other"))
        val before = listOf(window, other)
        assertTrue(sameManagementWindows(before, listOf(window.copy(visibility = 2),
            other.copy(visibility = 0, generation = 2, contentReady = true))))
        assertFalse(sameManagementWindows(before, before.asReversed()))
        assertFalse(sameManagementWindows(before, listOf(window)))
        for (changed in listOf(window.copy(parkedInFull = true), window.copy(title = "New"),
            window.copy(applicationName = "Editor"), window.copy(appId = null), window.copy(state = WindowState.CLOSING),
            window.copy(contentSource = WindowContentSource.HOST_MEDIA))) {
            assertFalse(sameManagementWindows(before, listOf(changed, other)))
        }
    }

    @Test fun continuingKeepsRecentCandidatesBeyondFourCards() {
        val files = (1..6).map(::recentFile)
        val work = catalog.history(emptyList(), files)
        assertTrue(work.continuing)
        assertEquals(files.asReversed().map { HomeWorkItem.File(it) }, work.items)
    }

    @Test fun rowIncludesExactFitAndLeavesTheTrailingMarginWhenOnePixelShort() {
        val widths = listOf(90, 160, 76, 84)
        assertEquals(listOf(90, 160, 76), fitted(widths, rowWidth = 350))
        assertEquals(listOf(90, 160), fitted(widths, rowWidth = 349))
        assertEquals(widths, fitted(widths, rowWidth = 500))
    }

    @Test fun rowDoesNotSkipAnEarlierCardOrMeasureTheRestOfTheCatalog() {
        val widths = listOf(80, 185, 75)
        val measured = mutableListOf<Int>()
        val visible = buildList {
            forEachFittingHomeCard(widths.size, 180, 12, measure = { index ->
                measured.add(index)
                widths[index]
            }, widthOf = { it }, include = { add(it) })
        }
        assertEquals(listOf(80), visible)
        assertEquals(listOf(0, 1), measured)
    }

    private fun fitted(widths: List<Int>, rowWidth: Int): List<Int> = buildList {
        forEachFittingHomeCard(widths.size, rowWidth, 12, widths::get, { it }, { add(it) })
    }

    @Test fun sparseCatalogNeverPadsWithUnavailableOrLocalApps() {
        val sparse = store.copy(discover = listOf(viewer, application("foreign", installed = true, source = StoreSource.LOCAL)),
            installed = emptyList())
        assertEquals(listOf(HomeWorkItem.App(viewer)), HomeWorkCatalog(sparse, 7).history(emptyList(), emptyList()).items)
    }

    private fun recentFile(index: Int) = RecentFile("/home/test/$index.txt", "$index.txt", "test", index.toLong())

    private fun application(id: String, installed: Boolean = false, source: StoreSource = StoreSource.DOWNLOAD) = StoreItemSnapshot(
        id = id, componentId = null, appId = id, desktopId = "$id.desktop", packageNames = setOf(id),
        name = id, summary = "", description = "", storeCategory = StoreCategory.TOOLS, iconRefs = emptyList(),
        validation = ValidationStatus.UNVERIFIED, backend = BackendPolicy.NATIVE_WAYLAND, installed = installed,
        launchable = installed, installable = !installed, action = if (installed) StoreAction.OPEN else StoreAction.INSTALL,
        disabledReason = null, availabilityReason = null, homepage = null, license = null,
        generation = CatalogGeneration.EMPTY, source = source,
    )
}
