package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.*
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationAppShortcutsTest {
    @Test fun newInstallsAppendAndUninstalledEntriesDisappearWithoutChangingSurvivors() {
        assertEquals(listOf("b.desktop", "a.desktop", "d.desktop"),
            reconcileShortcutOrder(listOf("b.desktop", "c.desktop", "a.desktop"),
                listOf("a.desktop", "b.desktop", "d.desktop")))
    }

    @Test fun reorderedEntriesRemainInTheirSavedOrder() {
        assertEquals(listOf("c.desktop", "a.desktop", "b.desktop"),
            reconcileShortcutOrder(listOf("c.desktop", "a.desktop", "b.desktop"),
                listOf("a.desktop", "b.desktop", "c.desktop")))
    }

    @Test fun catalogIncludesAllInstalledSourcesAndPreservesOpenPolicy() {
        val open = item("open", StoreSource.DOWNLOAD, installed = true)
        val fileOnly = item("file-only", StoreSource.DOWNLOAD, installed = true).copy(
            launchable = false, action = StoreAction.NONE, openFromCenter = false)
        val unavailable = item("uninstalled", StoreSource.DOWNLOAD, installed = false)
        val builtin = item("builtin", StoreSource.BUILTIN, installed = true)
        val local = item("local", StoreSource.LOCAL, installed = true)
        val registered = item("registered", StoreSource.REGISTERED_LOCAL, installed = true)
        val snapshot = StoreCatalogSnapshot.EMPTY.copy(discover = listOf(unavailable, open),
            installed = listOf(open, builtin, local, registered, fileOnly))
        val shortcuts = navigationShortcutItems(snapshot).associateBy(StoreItemSnapshot::libraryKey)
        assertEquals(mapOf(open.desktopId to open, fileOnly.desktopId to fileOnly, builtin.desktopId to builtin,
            local.id to local, registered.desktopId to registered), shortcuts)
    }

    @Test fun localCardWithSameDesktopIdDoesNotReplaceSuppliedCard() {
        val supplied = item("supplied", StoreSource.DOWNLOAD, installed = true)
        val local = item("local", StoreSource.LOCAL, installed = true).copy(desktopId = supplied.desktopId)
        val snapshot = StoreCatalogSnapshot.EMPTY.copy(discover = listOf(supplied), installed = listOf(supplied, local))
        assertEquals(mapOf(supplied.desktopId to supplied, local.id to local),
            navigationShortcutItems(snapshot).associateBy(StoreItemSnapshot::libraryKey))
    }

    @Test fun heldIdentityRemainsStableWhenAPlacementAnimationHasNotCaughtUp() {
        val order = listOf("a", "b", "c", "d")
        val moved = moveShortcutToSlot(order, "a", 2)
        assertEquals(listOf("b", "c", "a", "d"), moved)
        assertEquals(moved, moveShortcutToSlot(moved, "a", 2))
        assertEquals(listOf("a", "b", "c", "d"), moveShortcutToSlot(moved, "a", 0))
    }

    private fun item(id: String, source: StoreSource, installed: Boolean) = StoreItemSnapshot(
        id = id, componentId = null, appId = id, desktopId = "$id.desktop",
        packageNames = setOf(id), name = id, summary = "", description = "",
        storeCategory = StoreCategory.TOOLS, iconRefs = emptyList(), validation = ValidationStatus.UNVERIFIED,
        backend = BackendPolicy.NATIVE_WAYLAND, installed = installed, launchable = installed,
        installable = !installed, action = if (installed) StoreAction.OPEN else StoreAction.INSTALL,
        disabledReason = null, availabilityReason = null, homepage = null, license = null,
        generation = CatalogGeneration.EMPTY, source = source,
    )
}
