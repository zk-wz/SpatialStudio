package com.zkwz.spatialstudio.catalog

import org.junit.Assert.*
import org.junit.Test

class ApplicationDataPolicyTest {
    private val policy = ApplicationDataPolicy("fixture", setOf("1-1", "1-2"), setOf("fixture.desktop", "fixture-extra.desktop"),
        listOf(".config/fixture"), listOf("usr/bin/fixture"))
    private val item = StoreItemSnapshot("fixture", null, "fixture", "fixture.desktop", setOf("fixture"),
        "Fixture", "", "", StoreCategory.TOOLS, emptyList(), ValidationStatus.UNVERIFIED,
        BackendPolicy.NATIVE_WAYLAND, true, true, false, StoreAction.OPEN, null, null, null, null,
        CatalogGeneration.EMPTY, version = "1-1", source = StoreSource.DOWNLOAD)

    @Test fun capabilityRequiresActualExactPackageVersionAndDesktopIdentity() {
        assertTrue(policy.matches(item))
        assertTrue(policy.matches(item.copy(version = "1-2")))
        assertTrue(policy.matches(item.copy(desktopId = "fixture-extra.desktop")))
        assertFalse(policy.matches(item.copy(installed = false)))
        assertFalse(policy.matches(item.copy(version = "2-1")))
        assertFalse(policy.matches(item.copy(packageNames = setOf("other"))))
        assertFalse(policy.matches(item.copy(desktopId = "other.desktop")))
        assertFalse(policy.matches(item.copy(source = StoreSource.LOCAL)))
    }

    @Test fun sharedDatabasesAndPathTraversalCannotBeDeclared() {
        for (path in listOf("/tmp/fixture", "../fixture", ".config/../fixture", ".config/*", ".config/dconf/user",
            ".local/share/keyrings", ".local/share/keyrings/fixture", ".cache/thumbnails/normal", ".config/xfce4/xfconf", ".local/share/recently-used.xbel")) {
            assertTrue(path, runCatching { policy.copy(homePaths = listOf(path)) }.isFailure)
        }
    }
}
