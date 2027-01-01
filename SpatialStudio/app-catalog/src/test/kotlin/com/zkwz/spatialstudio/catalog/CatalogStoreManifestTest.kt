package com.zkwz.spatialstudio.catalog

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogStoreManifestTest {
    @get:Rule val tmp = TemporaryFolder()

    private val previousTranslations = CatalogTranslations.directory
    @After fun restoreTranslations() { CatalogTranslations.directory = previousTranslations }

    private fun postmanOffer() = StoreDirectoryEntry(
        "postman", "postman.desktop", setOf("postman"), "Postman", "接口调试", "创建和调试网络请求",
        StoreCategory.DEVELOPMENT, "12.32.1-1", JSONObject("""
            {
                "appId":"postman", "desktopId":"postman.desktop", "packageName":"postman", "version":"12.32.1-1",
                "name":"Postman", "summary":"接口调试", "usageInstructions":"创建请求", "launchNotice":"请稍候",
                "translations":{"en":{"summary":"API client","launchNotice":"Please wait"}},
                "launch":{"name":"Postman", "execOverride":["/usr/bin/postman"], "categories":["Development"],
                          "homepage":"https://www.postman.com/", "license":"LicenseRef-Postman"}
            }
        """),
    )

    @Test fun `offline store shows host apps and only offers downloads after directory confirmation`() {
        val root = File(tmp.root, "not-installed")
        val home = tmp.newFolder("home")
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") })
        assertTrue(store.store.value.discover.none { it.source == StoreSource.DOWNLOAD })
        store.refresh()
        val offline = StoreLibrary.items(store.store.value)
        assertTrue(offline.any { it.desktopId == "spatialstudio-files.desktop" && it.source == StoreSource.BUILTIN })
        assertTrue(offline.none { it.source == StoreSource.DOWNLOAD })

        store.replaceDownloadDirectory(listOf(postmanOffer()), "1.3.0")
        val postman = StoreLibrary.items(store.store.value).single { it.source == StoreSource.DOWNLOAD }
        assertEquals("postman.desktop", postman.desktopId)
        assertEquals(StoreAction.INSTALL, postman.action)
        assertFalse(postman.installed)
        assertEquals("https://www.postman.com/", postman.homepage)
        assertEquals("LicenseRef-Postman", postman.license)
        assertEquals(StoreCategory.DEVELOPMENT, postman.storeCategory)
        assertTrue(postman.description.isNotBlank())
        store.replaceDownloadDirectory(emptyList(), null)
        assertTrue(StoreLibrary.items(store.store.value).none { it.source == StoreSource.DOWNLOAD })
    }

    @Test fun `download translations follow the confirmed directory and fall back after removal`() {
        val root = tmp.newFolder()
        val store = CatalogStore({ root }, { root }, { File(root, "user.json") }, locale = { "en-US" })
        val offer = postmanOffer()
        fun notice(locale: String) = catalogDisplayText(offer.desktopId, "launchNotice", locale, "请稍候")
        assertEquals("请稍候", notice("en-US"))
        store.replaceDownloadDirectory(listOf(offer), "1.3.0")
        val item = store.store.value.discover.single { it.desktopId == offer.desktopId }
        assertEquals("API client", item.summary)
        assertEquals("Please wait", item.launchNotice)
        assertEquals("请稍候", notice("zh-CN"))
        store.replaceDownloadDirectory(emptyList(), null)
        assertEquals("请稍候", notice("en-US"))
    }

    @Test fun `uninstall retains the same official card and restores install while local apps stay dynamic`() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        var handlers = listOf<String>()
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") },
            desktopEnvironments = { _, rows ->
                handlers = (0 until rows.length()).map { rows.getJSONObject(it).getString("desktopId") }
            })
        fun desktop(id: String) = File(root, "usr/share/applications/$id").apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=Example\nExec=/usr/bin/example\n")
        }
        val postman = desktop("postman.desktop")
        val db = File(root, "var/lib/pacman/local/postman-12.32.1-1").apply { mkdirs() }
        File(db, "desc").writeText("%NAME%\npostman\n\n%VERSION%\n12.32.1-1\n")
        File(db, "files").writeText("%FILES%\nusr/share/applications/postman.desktop\n")
        val local = desktop("user-example.desktop")
        store.replaceDownloadDirectory(listOf(postmanOffer()), "1.3.0")
        val stale = StoreLibrary.items(store.store.value).single { it.desktopId == postman.name }
        assertEquals(listOf(postman.name), handlers)
        assertEquals(StoreAction.OPEN, stale.action)
        assertEquals(listOf(local.name), StoreLibrary.filter(store.store.value, "", StoreCategory.OTHER).map { it.desktopId })
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.ALL).any { it.desktopId == local.name })
        assertTrue(postman.delete()); assertTrue(db.deleteRecursively())
        store.refresh()
        val uninstalled = StoreLibrary.items(store.store.value).single { it.desktopId == postman.name }
        assertTrue(handlers.isEmpty())
        assertEquals(StoreAction.INSTALL, uninstalled.action)
        assertEquals(StoreSource.DOWNLOAD, uninstalled.source)
        assertEquals(stale.description, uninstalled.description)
        assertNull(store.resolveInstalledLauncher(stale))
        assertTrue(local.delete()); store.refresh()
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.OTHER).isEmpty())
        assertTrue(store.store.value.discover.any { it.desktopId == postman.name })
    }

    @Test fun `rootfs replacement preserves confirmed cards while discarding stale installed state`() {
        var access = true
        val root = tmp.newFolder("maintenance")
        val store = CatalogStore({ root }, { root }, { File(root, "user.json") },
            acquireRootfsUse = { if (access) AutoCloseable {} else null })
        val offer = postmanOffer()
        store.replaceDownloadDirectory(listOf(offer), "1.3.0")
        val declared = store.store.value.discover.map { it.desktopId }
        assertTrue(offer.desktopId in declared)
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
