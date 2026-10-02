package com.zkwz.spatialstudio.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppCenterNavigationTest {
    @Test fun settingsReturnsToTheOriginalDetailAfterRestoration() {
        val original = AppCenterRoute().select(StorePage.INSTALLED).showDetail("desktop:editor")
        val settings = original.select(StorePage.SETTINGS)
        assertEquals(StorePage.SETTINGS, settings.page)
        assertEquals(original, AppCenterRoute.restore(settings.save()).back())
        assertNull(original.back().detailId)
    }

    @Test fun openingSettingsTwiceDoesNotReplaceTheReturnRoute() {
        val original = AppCenterRoute().select(StorePage.RUNNING)
        assertEquals(original, original.select(StorePage.SETTINGS).select(StorePage.SETTINGS).back())
    }

    @Test fun selectingATabLeavesSettingsAndDropsOnlyTheOldDetail() {
        val route = AppCenterRoute().showDetail("component:editor").select(StorePage.SETTINGS)
        assertEquals(AppCenterRoute(StorePage.UPDATES), route.select(StorePage.UPDATES))
        assertEquals(AppCenterRoute(StorePage.UPDATES), route.select(StorePage.UPDATES).back())
    }

    @Test fun lateDetailClicksCannotReplaceSettingsOrNonCatalogRoutes() {
        val settings = AppCenterRoute().select(StorePage.SETTINGS)
        assertEquals(settings, settings.showDetail("late"))
        val running = AppCenterRoute(StorePage.RUNNING)
        assertEquals(running, running.showDetail("not-a-catalog-page"))
        assertEquals(AppCenterRoute(), AppCenterRoute().showDetail(" "))
    }

    @Test fun malformedOrFutureSavedRoutesFallBackWithoutCrashing() {
        for (bad in listOf(null, "bad", listOf("2", "DISCOVER", "", "0"),
            listOf("1", "UNKNOWN", "", "0"), listOf("1", "SETTINGS", "", "0"),
            listOf("1", "RUNNING", "stale-detail", "0"), listOf("1", "DISCOVER", 4, "0"),
            listOf("1", "DISCOVER", "", "true"))) {
            assertEquals(AppCenterRoute(), AppCenterRoute.restore(bad))
        }
    }

    @Test fun legacyPageAndEveryCurrentPageCanBeRestored() {
        for (page in StorePage.entries) {
            val route = AppCenterRoute().select(page)
            assertEquals(route, AppCenterRoute.restore(page))
            assertEquals(route, AppCenterRoute.restore(route.save()))
        }
    }
}
