package com.zkwz.spatialstudio.catalog

import org.junit.Assert.*
import org.junit.Test

class StoreLibraryTest {
    private val terminal = StoreMerger.merge(emptyList(), emptySet(), listOf(CatalogStore.builtinTerminal()), emptyList(),
        "zh_CN", CatalogGeneration.EMPTY).installed.single()

    @Test fun recommendedOrderIncludesBuiltinAndUnknownInstalledAppsWithoutDuplicates() {
        val remote = terminal.copy(id = "as:writer", desktopId = "writer.desktop", name = "Writer", installed = false,
            action = StoreAction.INSTALL, launchable = false, installable = true)
        val installed = remote.copy(id = "launcher:writer", installed = true, action = StoreAction.OPEN,
            launchable = true, installable = false)
        val local = terminal.copy(id = "launcher:local", desktopId = "local.desktop", name = "Local")
        val snapshot = StoreCatalogSnapshot.EMPTY.copy(discover = listOf(remote), installed = listOf(local, terminal, installed),
            recommendationOrder = listOf("writer.desktop", terminal.desktopId))
        val items = StoreLibrary.items(snapshot)
        assertEquals(listOf(installed.id, terminal.id, local.id), items.map { it.id })
        assertEquals(StoreAction.OPEN, items.first().action)
        assertEquals(StoreCategory.DEVELOPMENT, items[1].storeCategory)
        assertEquals(items, StoreLibrary.items(snapshot.copy(catalogAvailable = false)))
        assertEquals(items, StoreLibrary.filter(snapshot, "", StoreCategory.ALL))
        assertEquals(listOf(installed), StoreLibrary.filter(snapshot, "Writer", StoreCategory.ALL))
    }

    @Test fun samePackageSuiteEntriesRemainDistinctAndAllAppsHaveAVisibleCategory() {
        val writer = terminal.copy(id = "writer", desktopId = "writer.desktop", packageNames = setOf("office"))
        val calc = writer.copy(id = "calc", desktopId = "calc.desktop")
        val items = StoreLibrary.items(StoreCatalogSnapshot.EMPTY.copy(installed = listOf(writer, calc)))
        assertEquals(2, items.size)
        assertEquals(StoreCategory.DEVELOPMENT, StoreCategory.map(listOf("System", "TerminalEmulator")))
        assertEquals(StoreCategory.TOOLS, StoreCategory.map(emptyList()))
        assertTrue(items.all { it.storeCategory != StoreCategory.ALL })
    }
    @Test fun socialCategoriesDoNotCaptureWebBrowsersAndEveryCategoryHasAConcreteFallback() {
        for (social in listOf("InstantMessaging", "Chat", "IRCClient", "Telephony")) {
            assertEquals(StoreCategory.SOCIAL, StoreCategory.map(listOf("Network", social)))
        }
        assertEquals(StoreCategory.TOOLS, StoreCategory.map(listOf("Network", "WebBrowser")))
        for (tokens in listOf(emptyList(), listOf("Unknown"), listOf("Office"), listOf("Graphics"),
                listOf("AudioVideo"), listOf("Development"), listOf("Network", "InstantMessaging"))) {
            assertNotEquals(StoreCategory.ALL, StoreCategory.map(tokens))
        }
    }
}
