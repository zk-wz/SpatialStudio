package com.zkwz.spatialstudio.catalog

import org.junit.Assert.*
import org.junit.Test

class StoreLibraryTest {
    private val terminal = StoreMerger.merge(emptyList(), emptySet(), listOf(CatalogStore.builtinTerminal()), emptyList(),
        "zh_CN", CatalogGeneration.EMPTY).installed.single()

    @Test fun offlineAllIncludesLocalAppsAfterRecommendedBuiltins() {
        val player = CatalogStore.builtinPlayer()
        val local = player.copy(source = AppSource.DISCOVERED, desktopId = "local-player.desktop", packageName = "local-player")
        val snapshot = StoreMerger.merge(emptyList(), emptySet(), listOf(player, CatalogStore.builtinTerminal(), local),
            emptyList(), "zh_CN", CatalogGeneration.EMPTY, catalogAvailable = false,
            recommendationOrder = listOf(player.desktopId, terminal.desktopId))
        val all = StoreLibrary.filter(snapshot, "", StoreCategory.ALL)
        assertEquals(listOf(player.desktopId, terminal.desktopId, local.desktopId), all.map { it.desktopId })
        assertEquals(listOf(StoreSource.BUILTIN, StoreSource.BUILTIN, StoreSource.LOCAL), all.map { it.source })
        assertTrue(all.all { it.action == StoreAction.OPEN })
        assertEquals(listOf(player.desktopId), StoreLibrary.filter(snapshot, "", StoreCategory.MEDIA).map { it.desktopId })
        assertEquals(listOf(local.desktopId), StoreLibrary.filter(snapshot, "", StoreCategory.OTHER).map { it.desktopId })
    }

    @Test fun allSearchIncludesLocalAppsWithoutChangingTheirCategory() {
        val remote = terminal.copy(id = "as:writer", desktopId = "writer.desktop", name = "Writer", installed = false,
            action = StoreAction.INSTALL, launchable = false, installable = true, source = StoreSource.DOWNLOAD,
            storeCategory = StoreCategory.OFFICE)
        val installed = remote.copy(id = "launcher:writer", installed = true, action = StoreAction.OPEN,
            launchable = true, installable = false)
        val local = terminal.copy(id = "launcher:local", desktopId = "local.desktop", name = "Local",
            source = StoreSource.LOCAL, storeCategory = StoreCategory.OTHER)
        val snapshot = StoreCatalogSnapshot.EMPTY.copy(discover = listOf(remote), installed = listOf(local, terminal, installed),
            recommendationOrder = listOf("writer.desktop", terminal.desktopId))
        val items = StoreLibrary.items(snapshot)
        assertEquals(listOf(installed.id, terminal.id, local.id), items.map { it.id })
        assertEquals(StoreAction.OPEN, items.first().action)
        assertEquals(StoreCategory.DEVELOPMENT, items[1].storeCategory)
        assertEquals(items, StoreLibrary.items(snapshot.copy(catalogAvailable = false)))
        assertEquals(listOf(installed, terminal, local), StoreLibrary.filter(snapshot, "", StoreCategory.ALL))
        assertEquals(listOf(local), StoreLibrary.filter(snapshot, "", StoreCategory.OTHER))
        assertEquals(listOf(terminal), StoreLibrary.filter(snapshot, "", StoreCategory.DEVELOPMENT))
        assertEquals(listOf(local), StoreLibrary.filter(snapshot, "Local", StoreCategory.ALL))
        assertEquals(listOf(local), StoreLibrary.filter(snapshot.copy(catalogAvailable = false), "Local", StoreCategory.OTHER))
        assertEquals(listOf(installed), StoreLibrary.filter(snapshot, "Writer", StoreCategory.ALL))
    }

    @Test fun localDesktopCollisionDoesNotReplaceTheDownloadableCard() {
        val supplied = terminal.copy(desktopId = "editor.desktop", id = "as:editor", packageNames = setOf("editor"),
            installed = false, source = StoreSource.DOWNLOAD, storeCategory = StoreCategory.OFFICE)
        val local = supplied.copy(id = "launcher:editor.desktop", name = "Local Editor", packageNames = setOf("other"),
            installed = true, source = StoreSource.LOCAL, storeCategory = StoreCategory.OTHER)
        val snapshot = StoreCatalogSnapshot.EMPTY.copy(discover = listOf(supplied), installed = listOf(local))
        assertEquals(setOf(supplied, local), StoreLibrary.filter(snapshot, "", StoreCategory.ALL).toSet())
        assertEquals(listOf(local), StoreLibrary.filter(snapshot, "", StoreCategory.OTHER))
        val library = StoreLibrary.items(snapshot)
        assertEquals(listOf(local), StoreLibrary.filter(library, "editor", StoreCategory.ALL, installedOnly = true))
        assertEquals(listOf(local), StoreLibrary.filter(library, "editor", StoreCategory.OTHER, installedOnly = true))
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
