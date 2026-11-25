package com.zkwz.spatialstudio.catalog

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopIconResolverTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `user icon wins over system icon with bounded guest absolute links`() {
        val root = tmp.newFolder("root"); val home = tmp.newFolder("home")
        fun icon(base: File, path: String) = File(base,path).apply { parentFile.mkdirs(); writeBytes(byteArrayOf(1)) }
        val system = icon(root,"usr/share/icons/hicolor/512x512/apps/viewer.png")
        val user = icon(home,".local/share/icons/hicolor/256x256/apps/viewer.png")
        assertEquals(user.canonicalFile,DesktopIconResolver.resolve(root,home,"viewer"))
        assertEquals(user.canonicalFile,DesktopIconResolver.resolve(root,home,"/home/Tester42/.local/share/icons/hicolor/256x256/apps/viewer.png", "/home/Tester42"))
        val alias = File(root,"usr/share/pixmaps/alias.png"); alias.parentFile.mkdirs()
        Files.createSymbolicLink(alias.toPath(),java.nio.file.Path.of("/usr/share/icons/hicolor/512x512/apps/viewer.png"))
        assertEquals(system,DesktopIconResolver.resolve(root,home,"/usr/share/pixmaps/alias.png"))
        assertNull(DesktopIconResolver.resolve(root,home,"../escape.png"))
        Files.createSymbolicLink(File(home,".icons").toPath(),tmp.newFolder("outside").toPath())
        assertNull(DesktopIconResolver.resolve(root,home,"/home/Tester42/.icons/escape.png", "/home/Tester42"))
    }

    @Test fun `offline local desktop retains icon and missing TryExec stays hidden`() {
        val root = tmp.newFolder("offline-root"); val home = tmp.newFolder("offline-home")
        val apps = File(home,".local/share/applications").apply { mkdirs() }
        File(home,".local/bin/custom").apply { parentFile.mkdirs(); writeText("executable"); setExecutable(true) }
        File(apps,"custom.desktop").writeText("[Desktop Entry]\nType=Application\nName=Custom\nExec=custom\nIcon=custom\nTryExec=/home/Tester42/.local/bin/custom\n")
        File(apps,"missing.desktop").writeText("[Desktop Entry]\nType=Application\nName=Missing\nExec=missing\nTryExec=missing\n")
        File(home,".local/share/icons/hicolor/512x512/apps/custom.png").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(1)) }
        val store = CatalogStore({root},{home},{File(tmp.root,"user.json")},guestHome={"/home/Tester42"},curatedJson={"{\"apps\":[]}"})
        store.refresh()
        assertFalse(store.store.value.installed.any { it.desktopId == "missing.desktop" })
        val item = store.store.value.installed.single { it.desktopId == "custom.desktop" }
        assertEquals(IconKind.STOCK,item.iconRefs.single().kind)
        assertNotNull(store.resolveDesktopIcon(item))
    }
}
