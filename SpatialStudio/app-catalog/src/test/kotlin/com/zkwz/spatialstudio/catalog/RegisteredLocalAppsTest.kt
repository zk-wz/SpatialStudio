package com.zkwz.spatialstudio.catalog

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RegisteredLocalAppsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun document() = JSONObject("""{"apps":[],"localLaunchers":[{"desktopId":"local-game.desktop","names":{"":"游戏","en":"Game"},"summaries":{"":"简介"},"categories":["Game"],"version":"4.1"}]}""")

    @Test fun `registration needs actual payload and stale open is rejected after its removal`() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        val payload = File(home, "games/game.exe").apply { parentFile.mkdirs(); writeText("test fixture"); setExecutable(true) }
        File(home, ".local/share/applications/local-game.desktop").apply {
            parentFile.mkdirs()
            writeText("[Desktop Entry]\nType=Application\nName=Local\nExec=/usr/bin/python3 /home/Tester42/open.py\nTryExec=/home/Tester42/games/game.exe\nCategories=Game;\n")
        }
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") }, guestHome = { "/home/Tester42" }, curatedJson = { document().toString() }, locale = { "en" })
        assertEquals(StoreAction.NONE, store.store.value.discover.single().action)
        store.refresh()
        val card = StoreLibrary.filter(store.store.value, "", StoreCategory.GAMES).single()
        assertEquals("Game", card.name)
        assertEquals(StoreSource.REGISTERED_LOCAL, card.source)
        assertEquals(StoreAction.OPEN, card.action)
        assertFalse(card.installable)
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.ALL).contains(card))
        assertTrue(StoreLibrary.filter(store.store.value, "", StoreCategory.OTHER).isEmpty())
        assertNotEquals(AppSource.BUILTIN, store.resolveInstalledLauncher(card)!!.source)
        assertTrue(payload.delete())
        assertNull(store.resolveInstalledLauncher(card))
        val absent = StoreLibrary.filter(store.store.value, "", StoreCategory.GAMES).single()
        assertFalse(absent.installed)
        assertEquals(StoreAction.NONE, absent.action)
        assertFalse(absent.installable)
    }

    @Test fun `registration never overrides a packaged desktop identity`() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        File(root, "usr/share/applications/local-game.desktop").apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=Packaged\nExec=/usr/bin/game\n")
        }
        val db = File(root, "var/lib/pacman/local/real-game-1").apply { mkdirs() }
        File(db, "desc").writeText("%NAME%\nreal-game\n\n%VERSION%\n1\n")
        File(db, "files").writeText("%FILES%\nusr/share/applications/local-game.desktop\n")
        val store = CatalogStore({ root }, { home }, { File(home, "user.json") }, guestHome = { "/home/Tester42" }, curatedJson = { document().toString() })
        store.refresh()
        val packaged = store.store.value.installed.single { it.desktopId == "local-game.desktop" }
        assertEquals(StoreSource.LOCAL, packaged.source)
        assertEquals(setOf("real-game"), packaged.packageNames)
        assertEquals("Packaged", packaged.name)
    }

    @Test fun `metadata cannot inject execution or installation instructions`() {
        val doc = document()
        doc.getJSONArray("localLaunchers").getJSONObject(0).put("execOverride", "/bin/false")
        assertThrows(IllegalArgumentException::class.java) { RegisteredLocalApps.parse(doc) }
    }
}
