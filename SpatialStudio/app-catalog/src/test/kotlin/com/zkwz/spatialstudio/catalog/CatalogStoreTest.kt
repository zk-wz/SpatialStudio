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
    fun `builtin terminal always present after refresh`() {
        val root = tmp.newFolder("rootfs")
        File(root, "usr/bin").mkdirs()
        File(root, "usr/bin/foot").writeText("x")
        val store = CatalogStore(
            rootfsDir = { root },
            homeDir = { tmp.newFolder("home") },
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
}
