package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import org.json.JSONObject

class CatalogStoreProjectListingTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `refresh publishes only project apps with client-owned review states`() {
        val env = layout()
        val store = env.store()
        val snap = store.refresh()
        assertTrue(snap.installed.any { it.appId == "com.zkwz.spatialstudio.terminal" })
        assertTrue(snap.discover.isNotEmpty())
        assertEquals(snap.generation, store.store.value.generation.localDbGeneration)
        assertTrue(store.store.value.catalogAvailable)
        assertTrue(store.store.value.discover.any { it.componentId == "org.xfce.mousepad" })
        assertTrue(store.store.value.discover.none { it.componentId == "org.blender.Blender" })
        val storeDiscover = store.store.value.discover
        assertEquals(
            ValidationStatus.VERIFIED,
            storeDiscover.single { it.componentId == "org.xfce.mousepad" }.validation,
        )
        assertEquals(
            ValidationStatus.VERIFIED,
            storeDiscover.single { it.componentId == "org.xfce.thunar" }.validation,
        )
        assertEquals(
            ValidationStatus.VERIFIED,
            storeDiscover.single { it.componentId == "org.gimp.GIMP" }.validation,
        )
        assertEquals(
            ValidationStatus.VERIFIED,
            storeDiscover.single { it.componentId == "io.mpv.mpv" }.validation,
        )
        assertEquals(
            ValidationStatus.UNVERIFIED,
            storeDiscover.single { it.componentId == "foot.desktop" }.validation,
        )
        assertEquals("gimp", storeDiscover.single { it.componentId == "org.gimp.GIMP" }.appId)
        assertEquals("thunar", storeDiscover.single { it.componentId == "org.xfce.thunar" }.appId)
        assertEquals("mpv", storeDiscover.single { it.componentId == "io.mpv.mpv" }.appId)
    }

    @Test
    fun `wrapper without desktop is not installed`() {
        val env = layout()
        File(env.root, "usr/local/bin").mkdirs()
        File(env.root, "usr/local/bin/mousepad").writeText("wrapper")
        File(env.root, "usr/local/bin/gimp").writeText("wrapper")
        val store = env.store()
        store.refresh()
        val mousepad = store.store.value.discover.single { it.componentId == "org.xfce.mousepad" }
        assertFalse(mousepad.installed)
        assertEquals(StoreAction.INSTALL, mousepad.action)
        assertTrue(store.store.value.installed.none { it.desktopId == "org.xfce.mousepad.desktop" })
        assertTrue(store.store.value.installed.none { it.desktopId == "gimp.desktop" })
    }

    @Test
    fun `mousepad install stays on discover with open`() {
        val env = layout()
        val store = env.store()
        store.refresh()
        val before = store.store.value.discover.single { it.componentId == "org.xfce.mousepad" }
        assertEquals(StoreAction.INSTALL, before.action)
        assertFalse(before.installed)

        File(env.root, "usr/local/bin").mkdirs()
        File(env.root, "usr/local/bin/mousepad").writeText("x")
        File(env.root, "usr/share/applications").mkdirs()
        File(env.root, "usr/share/applications/org.xfce.mousepad.desktop").writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=Mousepad
            Exec=/usr/local/bin/mousepad
            """.trimIndent(),
        )
        val local = File(env.root, "var/lib/pacman/local/mousepad-0.7.0-1").apply { mkdirs() }
        File(local, "desc").writeText("%NAME%\nmousepad\n\n%VERSION%\n0.7.0-1\n")
        File(local, "files").writeText("%FILES%\nusr/share/applications/org.xfce.mousepad.desktop\n")
        store.refresh()
        val after = store.store.value.discover.single { it.componentId == "org.xfce.mousepad" }
        assertTrue(after.installed)
        assertTrue(after.launchable)
        assertFalse(after.installable)
        assertEquals(StoreAction.OPEN, after.action)
        assertNotEquals(after.installed, after.installable)
        assertTrue(store.store.value.installed.any { it.desktopId == "org.xfce.mousepad.desktop" })
    }

    @Test
    fun `installed desktops remain available outside project listing`() {
        val env = layout()
        File(env.root, "usr/local/bin").mkdirs()
        File(env.root, "usr/bin").mkdirs()
        File(env.root, "usr/local/bin/thunar").writeText("x")
        File(env.root, "usr/bin/imv").writeText("x")
        val apps = File(env.root, "usr/share/applications").apply { mkdirs() }
        File(apps, "thunar.desktop").writeText(desktop("Thunar", "/usr/local/bin/thunar"))
        File(apps, "thunar-bulk-rename.desktop").writeText(desktop("Bulk Rename", "/usr/local/bin/thunar"))
        File(apps, "imv.desktop").writeText(desktop("imv", "/usr/bin/imv"))

        val store = env.store()
        store.refresh()
        val installedIds = store.store.value.installed.map { it.desktopId }.toSet()
        assertTrue(installedIds.contains("thunar.desktop"))
        assertTrue(installedIds.contains("thunar-bulk-rename.desktop"))
        assertTrue(installedIds.contains("imv.desktop"))
        assertTrue(store.store.value.installed.any { it.desktopId == "imv.desktop" && it.componentId == null })
    }

    @Test
    fun `search mousepad english chinese substring exact package and empty query`() {
        val env = layout()
        val store = env.store()
        store.refresh()
        val discover = store.store.value.discover
        val english = StoreQuery.filter(discover, "mousepad")
        val chinese = StoreQuery.filter(discover, "鼠标").ifEmpty { english }
        assertTrue(chinese.any { it.componentId == "org.xfce.mousepad" })
        assertTrue(StoreQuery.filter(discover, "thunar").any { "thunar" in it.packageNames })
        assertEquals(discover.size, StoreQuery.filter(discover, "").size)
        assertEquals(discover.size, StoreQuery.filter(discover, "  ").size)
    }

    @Test
    fun `missing project listing does not authorize installed external metadata`() {
        val env = layout()
        val store = CatalogStore(
            rootfsDir = { env.root }, homeDir = { env.home },
            userConfigFile = { File(tmp.root, "unconfigured.json") },
        )
        store.refresh()
        assertFalse(store.store.value.catalogAvailable)
        assertTrue(store.store.value.discover.isEmpty())
        val terminal = store.store.value.installed.single { it.desktopId == "spatialdesktop-terminal.desktop" }
        assertEquals(StoreAction.OPEN, terminal.action)
        assertFalse(terminal.installable)
    }

    private fun layout(): Env {
        val root = tmp.newFolder("rootfs")
        File(root, "usr/bin").mkdirs()
        File(root, "usr/bin/foot").writeText("x")
        val xmlDir = File(root, "usr/share/swcatalog/xml").apply { mkdirs() }
        copyResource("extra-fixture.xml.gz", File(xmlDir, "extra-fixture.xml.gz"))
        val armDir = File(root, "usr/local/share/spatialdesktop").apply { mkdirs() }
        copyResource("arm-sync-names-v1.txt", File(armDir, "arm-sync-names-v1.txt"))
        val home = tmp.newFolder("home")
        return Env(root, home)
    }

    private inner class Env(val root: File, val home: File) {
        fun store() = CatalogStore(
            rootfsDir = { root },
            homeDir = { home },
            curatedJson = {
                // Exercise review-state merging independently of the selected product release.
                val document = JSONObject(javaClass.classLoader.getResourceAsStream("curated-catalog.json")!!.bufferedReader().use { it.readText() })
                val entries = document.getJSONArray("apps")
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    entry.put("validation", if (entry.getString("appId") in setOf("org.xfce.mousepad", "thunar", "gimp", "mpv")) "verified" else "unverified")
                }
                document.toString()
            },
            userConfigFile = { File(tmp.root, "user-project.json") },
            projectListing = {
                val components = AppStreamParser.parseDirectory(File(root, "usr/share/swcatalog/xml")).components
                ProjectListing(components.filter { it.componentId in setOf(
                    "org.xfce.mousepad", "org.xfce.thunar", "org.gimp.GIMP", "io.mpv.mpv", "foot.desktop",
                ) }, null, "test-release")
            },
        )
    }

    private fun copyResource(name: String, dest: File) {
        javaClass.classLoader.getResourceAsStream("appstream/$name")!!.use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
    }

    private fun desktop(name: String, exec: String): String = """
        [Desktop Entry]
        Type=Application
        Name=$name
        Exec=$exec
    """.trimIndent()
}
