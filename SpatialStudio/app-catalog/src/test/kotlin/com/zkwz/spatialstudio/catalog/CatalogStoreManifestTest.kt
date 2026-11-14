package com.zkwz.spatialstudio.catalog

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogStoreManifestTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun document() = JSONObject(javaClass.classLoader.getResourceAsStream("curated-catalog.json")!!
        .bufferedReader().use { it.readText() })

    @Test fun `all compiled applications appear without a repository or installed environment`() {
        val doc = document()
        val root = File(tmp.root, "not-installed")
        val home = tmp.newFolder("home")
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") }, curatedJson = { doc.toString() })
        val initial = store.store.value
        store.refresh()
        assertEquals(initial.discover, store.store.value.discover.map { it.copy(generation = initial.generation) })
        val declared = doc.getJSONArray("apps").let { rows ->
            (0 until rows.length()).map { rows.getJSONObject(it).getString("desktopId") }.toSet()
        }
        assertEquals(declared, store.store.value.discover.filter { it.source == StoreSource.DOWNLOAD }.map { it.desktopId }.toSet())
        assertTrue(store.store.value.discover.all { !it.installed && it.action == if (it.source == StoreSource.REGISTERED_LOCAL) StoreAction.NONE else StoreAction.INSTALL })
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.ALL).map { it.desktopId }.containsAll(declared))
        val postman = store.store.value.discover.single { it.desktopId == "postman.desktop" }
        assertEquals("https://www.postman.com/", postman.homepage)
        assertEquals("LicenseRef-Postman", postman.license)
        assertEquals(StoreCategory.DEVELOPMENT, postman.storeCategory)
        assertTrue(postman.description.isNotBlank())
    }

    @Test fun `uninstall retains the same official card and restores install while local apps stay dynamic`() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") })
        fun desktop(id: String) = File(root, "usr/share/applications/$id").apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=Example\nExec=/usr/bin/example\n")
        }
        val postman = desktop("postman.desktop")
        val db = File(root, "var/lib/pacman/local/postman-12.32.1-1").apply { mkdirs() }
        File(db, "desc").writeText("%NAME%\npostman\n\n%VERSION%\n12.32.1-1\n")
        File(db, "files").writeText("%FILES%\nusr/share/applications/postman.desktop\n")
        val local = desktop("user-example.desktop")
        store.refresh()
        val stale = StoreLibrary.items(store.store.value).single { it.desktopId == postman.name }
        assertEquals(StoreAction.OPEN, stale.action)
        assertEquals(listOf(local.name), StoreLibrary.filter(store.store.value, "", StoreCategory.OTHER).map { it.desktopId })
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.ALL).none { it.desktopId == local.name })
        assertTrue(postman.delete()); assertTrue(db.deleteRecursively())
        store.refresh()
        val uninstalled = StoreLibrary.items(store.store.value).single { it.desktopId == postman.name }
        assertEquals(StoreAction.INSTALL, uninstalled.action)
        assertEquals(StoreSource.DOWNLOAD, uninstalled.source)
        assertEquals(stale.description, uninstalled.description)
        assertNull(store.resolveInstalledLauncher(stale))
        assertTrue(local.delete()); store.refresh()
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.OTHER).isEmpty())
        assertTrue(store.store.value.discover.any { it.desktopId == postman.name })
    }

    @Test fun `rootfs replacement preserves compiled cards while discarding stale installed state`() {
        var access = true
        val root = tmp.newFolder("maintenance")
        val store = CatalogStore({ root }, { root }, { File(root, "user.json") },
            acquireRootfsUse = { if (access) AutoCloseable {} else null })
        store.refresh()
        val declared = store.store.value.discover.map { it.desktopId }
        access = false
        assertThrows(IllegalStateException::class.java) { store.refreshAfterRootfsChange() }
        assertEquals(declared, store.store.value.discover.map { it.desktopId })
        assertTrue(store.store.value.discover.all { !it.installed && it.action == if (it.source == StoreSource.REGISTERED_LOCAL) StoreAction.NONE else StoreAction.INSTALL })
        assertTrue(store.store.value.installed.none { it.source != StoreSource.BUILTIN })
    }

    @Test fun `guest AppStream metadata never adds downloadable entries`() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        File(root, "usr/share/swcatalog/xml/extra.xml").apply {
            parentFile.mkdirs()
            writeText("<components><component type=\"desktop-application\"><id>external.desktop</id><name>External</name><pkgname>external</pkgname></component></components>")
        }
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") }, curatedJson = { "{\"apps\":[]}" })
        store.refresh()
        assertTrue(store.store.value.discover.isEmpty())
    }
}
