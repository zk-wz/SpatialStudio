package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `bundled capabilities cover file manager and browser without host special cases`() {
        val root = tmp.newFolder("rootfs-bundled-back")
        val home = tmp.newFolder("home-bundled-back")
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            userConfigFile = { File(tmp.root, "user-bundled-back.json") },
        )

        assertEquals(BackBehavior.HISTORY_ALT_LEFT, store.backBehaviorForAppId("thunar"))
        assertEquals(BackBehavior.HISTORY_BROWSER_BACK, store.backBehaviorForAppId("chromium"))
        assertEquals(BackBehavior.PICO_SYSTEM, store.backBehaviorForAppId("unlisted-app"))
    }

    @Test
    fun `builtin terminal always present after refresh`() {
        val root = tmp.newFolder("rootfs")
        val home = tmp.newFolder("home")
        File(root, "usr/bin").mkdirs()
        File(root, "usr/bin/foot").writeText("x")
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            userConfigFile = { File(tmp.root, "user.json") },
        )
        val snap = store.refresh()
        assertTrue(snap.installed.any { it.appId == "com.zkwz.spatialstudio.terminal" })
        assertTrue(snap.discover.isNotEmpty())
    }

    @Test
    fun `user desktop overrides system by id`() {
        val root = tmp.newFolder("rootfs2")
        File(root, "usr/share/applications").mkdirs()
        File(root, "usr/share/applications/imv.desktop").writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=SystemImv
            Exec=/usr/bin/imv
            """.trimIndent(),
        )
        val home = tmp.newFolder("home2")
        File(home, ".local/share/applications").mkdirs()
        File(home, ".local/share/applications/imv.desktop").writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=UserImv
            Exec=/usr/bin/imv
            """.trimIndent(),
        )
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            userConfigFile = { File(tmp.root, "user2.json") },
            curatedJson = { """{"schemaVersion":1,"apps":[]}""" },
        )
        val snap = store.refresh()
        assertEquals("UserImv", snap.installed.first { it.desktopId == "imv.desktop" }.name)
    }

    @Test
    fun `shared input capabilities resolve before first refresh without curating the app`() {
        val root = tmp.newFolder("rootfs-back")
        val home = tmp.newFolder("home-back")
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            userConfigFile = { File(tmp.root, "user-back.json") },
            curatedJson = { """{"schemaVersion":2,"apps":[]}""" },
            inputCapabilitiesJson = {
                """{"schemaVersion":1,"apps":[
                  {"appId":"files","backBehavior":"history-alt-left"}
                ]}"""
            },
        )

        assertEquals(BackBehavior.HISTORY_ALT_LEFT, store.backBehaviorForAppId("files"))
        assertEquals(BackBehavior.PICO_SYSTEM, store.backBehaviorForAppId("unknown"))
        assertTrue(store.refresh().discover.none { it.appId == "files" })
    }

    @Test
    fun `explicit desktop declaration overrides shared input capability`() {
        val root = tmp.newFolder("rootfs-back-override")
        val home = tmp.newFolder("home-back-override")
        File(root, "usr/share/applications").mkdirs()
        File(root, "usr/share/applications/browser.desktop").writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=Browser
            Exec=/usr/bin/browser
            X-SpatialDesktop-BackBehavior=pico-system
            """.trimIndent(),
        )
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            userConfigFile = { File(tmp.root, "user-back-override.json") },
            curatedJson = { """{"schemaVersion":2,"apps":[]}""" },
            inputCapabilitiesJson = {
                """{"schemaVersion":1,"apps":[
                  {"appId":"browser","backBehavior":"history-alt-left"}
                ]}"""
            },
        )

        store.refresh()
        assertEquals(BackBehavior.PICO_SYSTEM, store.backBehaviorForAppId("browser"))
    }

    @Test
    fun `invalid shared input capabilities fail closed`() {
        val store = CatalogStore(
            rootfsDir = { tmp.newFolder("rootfs-back-invalid") },
            homeDir = { tmp.newFolder("home-back-invalid") },
            userConfigFile = { File(tmp.root, "user-back-invalid.json") },
            curatedJson = { """{"schemaVersion":2,"apps":[]}""" },
            inputCapabilitiesJson = {
                """{"schemaVersion":1,"apps":[
                  {"appId":"unknown-contract","backBehavior":"magic"},
                  {"appId":"","backBehavior":"history-alt-left"}
                ]}"""
            },
        )

        assertEquals(BackBehavior.PICO_SYSTEM, store.backBehaviorForAppId("unknown-contract"))
    }
}
