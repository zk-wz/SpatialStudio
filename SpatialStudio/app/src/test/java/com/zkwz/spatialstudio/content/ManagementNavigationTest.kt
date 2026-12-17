package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.catalog.*
import org.junit.Assert.*
import org.junit.Test

class ManagementNavigationTest {
    @Test fun startsOnHomeAndOnlyAppsOwnDetails() {
        assertEquals(ManagementTab.HOME, ManagementRoute().tab)
        for (tab in ManagementTab.entries) {
            val route = ManagementRoute(tab).showDetail("editor.desktop")
            assertEquals(if (tab == ManagementTab.APPS) "editor.desktop" else null, route.detailDesktopId)
        }
    }
    @Test fun switchingTabsClearsDetailAndBackStaysInApps() {
        val detail = ManagementRoute(ManagementTab.APPS).showDetail("editor.desktop")
        assertEquals(ManagementRoute(ManagementTab.APPS), detail.back())
        assertEquals(ManagementRoute(ManagementTab.SETTINGS), detail.select(ManagementTab.SETTINGS))
    }
    @Test fun restoresTabsAndApplicationDetailWithoutLoadingAnything() {
        for (tab in ManagementTab.entries) {
            val route = ManagementRoute(tab).showDetail("editor.desktop")
            assertEquals(route, ManagementRoute.restore(route.save()))
        }
    }
    @Test fun sharedNavigationHasFourTabsAndRetiredWidgetsRestoreHome() {
        assertEquals(listOf(ManagementTab.HOME, ManagementTab.APPS, ManagementTab.WINDOWS, ManagementTab.SETTINGS),
            ManagementTab.entries.toList())
        assertEquals(ManagementRoute(), ManagementRoute.restore(listOf("3", "WIDGETS", "")))
    }
    @Test fun restoresTheRetiredUpdatesTabIntoAppCenter() {
        assertEquals(ManagementRoute(ManagementTab.APPS), ManagementRoute.restore(listOf("3", "UPDATES", "")))
    }
    @Test fun invalidStateFallsBackToHome() {
        for (value in listOf(null, listOf("3", "HOME", "launcher:x"), listOf("3", "APPS", " "),
            listOf("3", "WIDGETS", ""), listOf("3", "UNKNOWN", ""), listOf("1", "DISCOVER", "", "0"))) {
            assertEquals(ManagementRoute(), ManagementRoute.restore(value))
        }
    }
    @Test fun advancedIsOnlyAnAboutChildAndBackReturnsToAbout() {
        val settings = SettingsNavigator()
        settings.select(SettingsSection.KEYBOARD)
        settings.openAdvanced()
        assertEquals(SettingsRoute(SettingsSection.VERSION, advanced = true), settings.route)
        assertTrue(settings.back())
        assertEquals(SettingsRoute(SettingsSection.VERSION), settings.route)
        assertFalse(settings.back())
        assertFalse(ManagementTab.entries.any { it.name == "ADVANCED" })
    }

    @Test fun gestureShortcutRequestsInputTopAgainEvenWhenAlreadySelected() {
        val navigator=SettingsNavigator(SettingsRoute(SettingsSection.VERSION,advanced=true))
        navigator.openGestures()
        assertEquals(SettingsRoute(SettingsSection.KEYBOARD),navigator.route)
        assertEquals(1,navigator.gestureEntryRevision)
        navigator.openGestures()
        assertEquals(SettingsRoute(SettingsSection.KEYBOARD),navigator.route)
        assertEquals(2,navigator.gestureEntryRevision)
    }

    @Test fun selectingASettingsCategoryLeavesTheAdvancedChild() {
        val settings = SettingsNavigator(SettingsRoute(SettingsSection.VERSION, advanced = true))
        settings.select(SettingsSection.FILES)
        assertEquals(SettingsRoute(SettingsSection.FILES), settings.route)
    }

    @Test fun uninstallChangesSnapshotIdentityButKeepsDetailRouteAndInstallAction() {
        val installed = StoreMerger.merge(emptyList(), emptySet(), listOf(CatalogStore.builtinTerminal()), emptyList(),
            "zh_CN", CatalogGeneration.EMPTY).installed.single().copy(desktopId = "editor.desktop", id = "launcher:editor")
        val route = ManagementRoute(ManagementTab.APPS).showDetail(installed.desktopId)
        val uninstalled = installed.copy(id = "as:editor", installed = false, launchable = false, installable = true, action = StoreAction.INSTALL)
        assertEquals(installed, resolveManagementDetail(route.detailDesktopId, listOf(installed), null))
        assertEquals(uninstalled, resolveManagementDetail(route.detailDesktopId, listOf(uninstalled), installed))
        assertEquals(route, ManagementRoute.restore(route.save()))
    }
    @Test fun localDetailNeverSwitchesToAnOfferWithTheSameDesktopId() {
        val local = StoreMerger.merge(emptyList(), emptySet(), listOf(CatalogStore.builtinTerminal().copy(
            source = AppSource.USER, desktopId = "editor.desktop")), emptyList(), "en_US", CatalogGeneration.EMPTY)
            .installed.single()
        val offer = local.copy(id = "as:editor", source = StoreSource.DOWNLOAD, installed = false,
            launchable = false, installable = true, action = StoreAction.INSTALL)
        val library = StoreLibrary.items(StoreCatalogSnapshot.EMPTY.copy(discover = listOf(offer), installed = listOf(local)))
        assertEquals(offer, resolveManagementDetail("editor.desktop", library, null))
        assertEquals(local, resolveManagementDetail("launcher:editor.desktop", library, null))
        val removed = resolveManagementDetail(local.libraryKey, listOf(offer), local)!!
        assertEquals(StoreAction.NONE, removed.action)
        assertEquals(StoreSource.LOCAL, removed.source)
    }

    @Test fun missingDirectoryKeepsDescriptionWithNoStaleLaunchOrRemoveAction() {
        val installed = StoreMerger.merge(emptyList(), emptySet(), listOf(CatalogStore.builtinTerminal()), emptyList(),
            "zh_CN", CatalogGeneration.EMPTY).installed.single().copy(description = "本地简介")
        val cached = resolveManagementDetail(installed.desktopId, emptyList(), installed)!!
        assertEquals("本地简介", cached.description)
        assertEquals(StoreAction.NONE, cached.action)
        assertFalse(cached.installed)
        assertFalse(cached.launchable)
        assertFalse(cached.installable)
        assertNull(resolveManagementDetail("unrelated.desktop", emptyList(), installed))
    }

}
