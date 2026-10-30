package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class DragScrollPreferencesTest {
    @Test fun featureIsProvidedButFreshApplicationsUsePointerMode() {
        val preferences = DragScrollPreferences()
        assertTrue(preferences.provided)
        assertFalse(preferences.initialMode("org.example.app"))
        assertFalse(preferences.rememberApplications)
    }
    @Test fun rememberedAppChoiceOverridesDefaultOnlyWhenRememberingIsEnabled() {
        val preferences = DragScrollPreferences(defaultEnabled = true,
            applicationModes = mapOf("org.example.app" to false, "org.example.other" to true))
        assertTrue(preferences.initialMode("org.example.app"))
        val remembered = preferences.copy(rememberApplications = true)
        assertFalse(remembered.initialMode("org.example.app"))
        assertTrue(remembered.initialMode("org.example.other"))
        assertTrue(remembered.initialMode("org.example.fresh"))
        assertFalse(remembered.copy(provided = false).initialMode("org.example.other"))
    }
    @Test fun missingOrUnsafeIdentityCannotSelectAnApplicationRecord() {
        for (id in listOf(null, "", "../app", "/home/app", "a\nb", " ", "a".repeat(257))) {
            assertFalse(DragScrollPreferences.validAppId(id))
            assertFalse(DragScrollPreferences(rememberApplications = true).initialMode(id))
        }
        for (id in listOf("org.xfce.mousepad", "firefox", "app.desktop", "org.test-a_1+2")) {
            assertTrue(DragScrollPreferences.validAppId(id))
        }
    }
    @Test fun collapsedHandleAndAllEnabledButtonsFitInOneCompactPanel() {
        for (count in 1..3) {
            val geometry = sidePanelGeometry(count)
            assertEquals(64, geometry.width)
            assertEquals(40, geometry.handleHeight)
            assertEquals(24, geometry.handleWidth)
            assertEquals(geometry.height, geometry.handleTop * 2 + geometry.handleHeight)
            assertTrue(geometry.height >= count * 48 + 16)
        }
    }
}
