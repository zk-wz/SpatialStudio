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

    @Test fun threeUsableRecordsStillRecommendAndInstalledEntryWins() {
        val recent = listOf(editorRecent, RecentApp("uninstalled.desktop", 11L))
        val files = listOf(recentFile(1), recentFile(2))
        val work = selectHomeWork(store, emptyList(), recent, files, recommendationSeed = 7)
        assertFalse(work.continuing)
        val actions = work.items.map { (it as HomeWorkItem.App).entry }.associate { it.desktopId to it.action }
        assertEquals(mapOf(editor.desktopId to StoreAction.OPEN, viewer.desktopId to StoreAction.INSTALL,
            browser.desktopId to StoreAction.INSTALL, mail.desktopId to StoreAction.INSTALL), actions)
        assertEquals(work, selectHomeWork(store.copy(discover = discovery.reversed()), emptyList(), recent, files, 7))
    }

    @Test fun fourthUsableRecordSwitchesToOrderedRecentWork() {
        val work = selectHomeWork(store, emptyList(), listOf(editorRecent), (1..3).map(::recentFile), 7)
        assertTrue(work.continuing)
        assertEquals(listOf(HomeWorkItem.App(editor), HomeWorkItem.File(recentFile(3)),
            HomeWorkItem.File(recentFile(2)), HomeWorkItem.File(recentFile(1))), work.items)
    }

    @Test fun continuingKeepsRecentCandidatesBeyondFourCards() {
        val files = (1..6).map(::recentFile)
        val work = selectHomeWork(store, emptyList(), emptyList(), files, 7)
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
        assertEquals(listOf(HomeWorkItem.App(viewer)), selectHomeWork(sparse, emptyList(), emptyList(), emptyList(), 7).items)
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
