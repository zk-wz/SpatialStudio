package com.zkwz.spatialstudio.catalog

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestCatalogPathTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun absoluteGuestDesktopLinksAreIndexedWithTheirOriginalPackageOwnership() {
        val root = tmp.newFolder("root")
        val home = tmp.newFolder("home")
        val real = File(root,"usr/lib/office/share/writer.desktop").apply {
            parentFile.mkdirs();writeText("[Desktop Entry]\nType=Application\nName=Writer\nExec=/usr/bin/writer\n")
        }
        val link = File(root,"usr/share/applications/writer.desktop").apply { parentFile.mkdirs() }
        Files.createSymbolicLink(link.toPath(),File("/usr/lib/office/share/writer.desktop").toPath())
        val db = File(root,"var/lib/pacman/local/office-1").apply { mkdirs() }
        File(db,"desc").writeText("%NAME%\noffice\n")
        File(db,"files").writeText("%FILES%\nusr/share/applications/writer.desktop\n")
        assertEquals(real,guestCatalogFile(root,"usr/share/applications/writer.desktop"))
        val store = CatalogStore({root},{home},{File(home,"user.json")},curatedJson={"{\"apps\":[]}"})
        store.refresh()
        assertEquals(setOf("office"),store.store.value.installed.single { it.desktopId == "writer.desktop" }.packageNames)
        assertEquals("writer.desktop",store.store.value.installed.single { it.desktopId == "writer.desktop" }.desktopId)
        real.delete();store.refresh()
        assertTrue(store.store.value.installed.none { it.desktopId == "writer.desktop" })
    }

    @Test fun relativeDirectoryLinksWorkButTraversalLoopsAndHostTargetsFailClosed() {
        val root = tmp.newFolder("root")
        File(root,"usr/real").mkdirs()
        File(root,"usr/real/app.desktop").writeText("data")
        fun link(path:String,target:String) = Files.createSymbolicLink(File(root,path).toPath(),File(target).toPath())
        link("usr/apps","real")
        assertEquals(File(root,"usr/real/app.desktop"),guestCatalogFile(root,"usr/apps/app.desktop"))
        link("escape","../outside")
        assertNull(guestCatalogFile(root,"escape/secret"))
        link("loop-a","loop-b");link("loop-b","loop-a")
        assertNull(guestCatalogFile(root,"loop-a"))
        val outside=tmp.newFile("outside.desktop")
        link("host",outside.absolutePath)
        assertFalse(guestCatalogFile(root,"host")!!.isFile)
    }
}
