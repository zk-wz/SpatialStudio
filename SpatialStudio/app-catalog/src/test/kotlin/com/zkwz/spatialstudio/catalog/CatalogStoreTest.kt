package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogStoreTest {
    @Test fun `NoDisplay MIME handlers remain eligible but missing binaries and desktop exclusions do not`() {
        val root = tmp.newFolder(); val home = tmp.newFolder()
        File(root, "usr/bin/viewer").apply { parentFile.mkdirs(); writeText("fixture"); setExecutable(true) }
        fun handler(id: String, extra: String) = File(root, "usr/share/applications/$id.desktop").apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=$id\nExec=/usr/bin/viewer %F\nNoDisplay=true\nMimeType=image/png;\n$extra")
        }
        handler("viewer", "TryExec=viewer\n")
        handler("missing", "TryExec=missing\n")
        handler("other-desktop", "OnlyShowIn=GNOME;\n")
        handler("deleted", "Hidden=true\n")
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") }, guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[]}""" })
        assertEquals(listOf("viewer.desktop"), store.fileApplications().map { it.desktopId })
        assertTrue(store.snapshot.installed.none { it.desktopId == "viewer.desktop" })
    }
    @Test fun `file applications require real visible desktops and refresh after uninstall`() {
        val root = tmp.newFolder("file-choices-root"); val home = tmp.newFolder("file-choices-home")
        fun desktop(relative: String, name: String, extra: String = ""): File = File(root, relative).apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=$name\nExec=/usr/bin/editor %F\n$extra")
        }
        val real = desktop("usr/share/applications/editor.desktop", "Editor")
        desktop("usr/share/applications/hidden.desktop", "Hidden", "NoDisplay=true\n")
        desktop("usr/share/applications/terminal.desktop", "Terminal", "Terminal=true\n")
        val user = File(home, ".local/share/applications/user.desktop").apply { parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=User Editor\nExec=/usr/bin/editor %f\n") }
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") }, guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[]}""" })
        val choices = store.fileApplications()
        assertEquals(listOf("editor.desktop", "user.desktop"), choices.map { it.desktopId })
        assertEquals("/home/Tester42/.local/share/applications/user.desktop", choices.last().guestDesktopPath)
        assertEquals("/usr/share/applications/editor.desktop", choices.first().guestDesktopPath)
        real.delete(); user.delete()
        assertTrue(store.fileApplications().isEmpty())
    }

    @Test fun `only identical system file handlers collapse and the exact default survives`() {
        val root = tmp.newFolder(); val home = tmp.newFolder()
        fun handler(id: String, exec: String, mime: String, extra: String = "") = File(root, "usr/share/applications/$id.desktop").apply {
            parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=Viewer\nIcon=viewer\nExec=$exec\nMimeType=$mime;\n$extra")
        }
        handler("a", "viewer %U", "application/pdf")
        handler("b", "viewer %U", "image/png")
        handler("other-profile", "viewer --profile private %U", "application/pdf")
        handler("local-file-argument", "viewer %f", "application/pdf")
        handler("workdir", "viewer %U", "application/pdf", "Path=/home/Tester42/Documents\n")
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") }, guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[]}""" })
        val raw = store.fileApplications()
        assertEquals(5, raw.size)
        val grouped = raw.fileApplicationChoices("b.desktop")
        assertEquals(4, grouped.size)
        assertTrue(grouped.any { it.desktopId == "b.desktop" })
        assertFalse(grouped.any { it.desktopId == "a.desktop" })
        assertTrue(store.fileApplications() === raw)
        handler("new", "another-viewer %U", "application/pdf")
        assertEquals(6, store.fileApplications().size)
        handler("b", "viewer --new-profile %U", "image/png")
        assertEquals(6, store.fileApplications().fileApplicationChoices(null).size)
    }

    @get:Rule
    val tmp = TemporaryFolder()

    @Test fun `built in file manager opens offline and belongs to tools without a guest executable`() {
        val root = tmp.newFolder("files-root")
        val home = tmp.newFolder("files-home")
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[],"builtinApps":[{"appId":"com.zkwz.spatialstudio.files","desktopId":"spatialstudio-files.desktop","packageName":"spatialstudio-files","backend":"host-files","name":"文件管理器"}]}""" })
        store.refresh()
        val card = store.store.value.installed.single { it.desktopId == "spatialstudio-files.desktop" }
        assertEquals(StoreSource.BUILTIN, card.source)
        assertEquals(StoreCategory.TOOLS, card.storeCategory)
        assertEquals(StoreAction.OPEN, card.action)
        assertFalse(card.installable)
        assertEquals(BackendPolicy.HOST_FILES, checkNotNull(store.resolveInstalledLauncher(card)).backend)
    }

    @Test fun `host player is installed and launchable offline without a Linux executable`() {
        val root = tmp.newFolder("host-root")
        val home = tmp.newFolder("host-home")
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[],"builtinApps":[{"appId":"com.zkwz.spatialstudio.player","desktopId":"spatialstudio-player.desktop","packageName":"spatialstudio-player","backend":"host-media","name":"SpatialStudio 播放器"}]}""" })
        store.refresh()
        val card = store.store.value.installed.single { it.desktopId == "spatialstudio-player.desktop" }
        assertEquals(StoreSource.BUILTIN, card.source)
        assertEquals(StoreCategory.MEDIA, card.storeCategory)
        assertEquals(StoreAction.OPEN, card.action)
        assertFalse(card.installable)
        val entry = checkNotNull(store.resolveInstalledLauncher(card))
        assertEquals(BackendPolicy.HOST_MEDIA, entry.backend)
        assertTrue(entry.argv.isEmpty())
    }

    @Test fun `env launch override cannot keep a removed application installed`() {
        val root = tmp.newFolder("env-launch-root")
        val home = tmp.newFolder("env-launch-home")
        File(root, "usr/bin/env").apply { parentFile.mkdirs(); writeText("env") }
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[{"appId":"example","desktopId":"example.desktop","packageName":"example","name":"Example","execOverride":["/usr/bin/env","EXAMPLE_OPTION=1","/usr/bin/example"]}]}""" })
        store.refresh()
        assertFalse(store.store.value.discover.single().installed)
        assertEquals(StoreAction.INSTALL, store.store.value.discover.single().action)
        assertTrue(store.snapshot.installed.none { it.appId == "example" })
        assertTrue(store.windowApplications.value.none { it.appId == "example" })

        val desktop = File(root, "usr/share/applications/example.desktop").apply {
            parentFile.mkdirs()
            writeText("[Desktop Entry]\nType=Application\nName=Example\nExec=/usr/bin/example\n")
        }
        val local = File(root, "var/lib/pacman/local/example-1.0-1").apply { mkdirs() }
        File(local, "desc").writeText("%NAME%\nexample\n\n%VERSION%\n1.0-1\n")
        File(local, "files").writeText("%FILES%\nusr/share/applications/example.desktop\n")
        store.refresh()
        val card = store.store.value.installed.single { it.appId == "example" }
        assertEquals(StoreAction.OPEN, card.action)
        assertEquals("/usr/bin/env", store.resolveInstalledLauncher(card)?.argv?.first())

        assertTrue(desktop.delete())
        assertTrue(local.deleteRecursively())
        org.junit.Assert.assertNull(store.resolveInstalledLauncher(card))
        assertFalse(store.store.value.discover.single().installed)
        assertEquals(StoreAction.INSTALL, store.store.value.discover.single().action)
        assertTrue(store.store.value.installed.none { it.appId == "example" })
        assertTrue(File(root, "usr/bin/env").isFile)
    }

    @Test fun `managed component entries stay hidden offline and user local apps remain discoverable`() {
        val root = tmp.newFolder("entry-policy-root")
        val home = tmp.newFolder("entry-policy-home")
        fun desktop(base: File, relative: String, name: String, extra: String = "") {
            File(base, relative).apply {
                parentFile.mkdirs()
                writeText("[Desktop Entry]\nType=Application\nName=$name\nExec=/usr/bin/viewer\n$extra")
            }
        }
        desktop(root, "usr/share/applications/bssh.desktop", "Avahi Browser")
        desktop(root, "usr/local/share/applications/bssh.desktop", "Avahi Browser", "NoDisplay=true\n")
        desktop(root, "usr/local/share/applications/my-compiled-app.desktop", "My Compiled App")
        val db = File(root, "var/lib/pacman/local/avahi-1").apply { mkdirs() }
        File(db, "desc").writeText("%NAME%\navahi\n\n%VERSION%\n1\n\n%REASON%\n1\n")
        File(db, "files").writeText("%FILES%\nusr/share/applications/bssh.desktop\n")
        val store = CatalogStore({ root }, { home }, { File(tmp.root, "entry-policy-user.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { "{\"apps\":[]}" })
        store.refresh()
        assertTrue(store.store.value.installed.none { it.desktopId == "bssh.desktop" })
        assertEquals("Avahi Browser", store.windowApplications.value.single { it.desktopId == "bssh.desktop" }.name)
        assertTrue(store.store.value.installed.any { it.desktopId == "my-compiled-app.desktop" && it.packageNames.isEmpty() })
        assertTrue(File(root, "usr/share/applications/bssh.desktop").isFile)
        desktop(home, ".local/share/applications/bssh.desktop", "User Browser")
        store.refresh()
        assertEquals("User Browser", store.store.value.installed.single { it.desktopId == "bssh.desktop" }.name)
        File(home, ".local/share/applications/bssh.desktop").delete()
        store.refresh()
        assertTrue(store.store.value.installed.none { it.desktopId == "bssh.desktop" })
    }

    @Test fun `project source offline retains builtin terminal and actual package ownership`() {
        val root = tmp.newFolder("project-root")
        val home = tmp.newFolder("project-home")
        File(root,"usr/bin").mkdirs();File(root,"usr/bin/foot").writeText("bundled")
        val desktop=File(root,"usr/share/applications/viewer.desktop")
        desktop.parentFile.mkdirs();desktop.writeText("[Desktop Entry]\nType=Application\nName=Viewer\nExec=/usr/bin/viewer\n")
        val db=File(root,"var/lib/pacman/local/viewer-1");db.mkdirs()
        File(db,"desc").writeText("%NAME%\nviewer\n\n%VERSION%\n1\n")
        File(db,"files").writeText("%FILES%\nusr/share/applications/viewer.desktop\n")
        val store=CatalogStore({root},{home},{File(tmp.root,"project-user.json")},
            curatedJson={"{\"apps\":[]}"})
        store.refresh()
        assertTrue(store.store.value.discover.isEmpty())
        val terminal=store.store.value.installed.single { it.appId=="com.zkwz.spatialstudio.terminal" }
        assertTrue(terminal.installed);assertTrue(terminal.launchable)
        assertEquals(StoreAction.OPEN,terminal.action);assertEquals(ValidationStatus.VERIFIED,terminal.validation)
        assertEquals(setOf("foot"),terminal.packageNames)
        assertEquals(setOf("viewer"),store.store.value.installed.single { it.desktopId=="viewer.desktop" }.packageNames)
        assertTrue(store.store.value.catalogAvailable)
    }

    @Test fun `rootfs change clears old cards even when refresh cannot acquire access`() {
        val root = tmp.newFolder("replacement-root")
        val home = tmp.newFolder("replacement-home")
        val desktop = File(root, "usr/share/applications/old.desktop")
        desktop.parentFile.mkdirs()
        desktop.writeText("[Desktop Entry]\nType=Application\nName=Old\nExec=/usr/bin/old\n")
        var allowed = true
        var closed = 0
        val store = CatalogStore({ root }, { home }, { File(tmp.root, "replacement-user.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { "{\"apps\":[]}" },
            acquireRootfsUse = { if (allowed) AutoCloseable { closed++ } else null })
        store.refresh()
        assertTrue(store.store.value.installed.any { it.desktopId == "old.desktop" })
        allowed = false
        org.junit.Assert.assertThrows(IllegalStateException::class.java) { store.refreshAfterRootfsChange() }
        assertTrue(store.snapshot.installed.isEmpty())
        assertTrue(store.store.value.installed.isEmpty())
        assertTrue(store.store.value.discover.isEmpty())
        assertTrue(store.store.value.catalogError != null)
        assertEquals(1, closed)
        assertTrue(desktop.delete())
        allowed = true
        store.refreshAfterRootfsChange()
        assertTrue(store.store.value.installed.none { it.desktopId == "old.desktop" })
        assertEquals(2, closed)
    }

    @Test fun `catalog read failure releases rootfs ownership`() {
        var closed = 0
        val store = CatalogStore({ tmp.root }, { tmp.root }, { error("unavailable config location") },
            guestHome = { "/home/Tester42" }, curatedJson = { "{\"apps\":[]}" }, acquireRootfsUse = { AutoCloseable { closed++ } })
        org.junit.Assert.assertThrows(IllegalStateException::class.java) { store.refresh() }
        assertEquals(1, closed)
    }

    @Test
    fun `opening refreshes and rejects deleted desktop without changing to another entry`() {
        val root = tmp.newFolder("resolve-root")
        val desktop = File(root, "usr/share/applications/example.desktop")
        desktop.parentFile.mkdirs()
        desktop.writeText("[Desktop Entry]\nType=Application\nName=Example\nExec=/usr/bin/example\n")
        val home = tmp.newFolder("resolve-home")
        val store = CatalogStore({ root }, { home }, { File(tmp.root, "resolve-user.json") }, guestHome = { "/home/Tester42" }, curatedJson = { "{\"apps\":[]}" })
        store.refresh()
        val card = store.store.value.installed.single { it.desktopId == "example.desktop" }
        assertEquals(listOf("/usr/bin/example"), store.resolveInstalledLauncher(card)?.argv)
        assertTrue(desktop.delete())
        org.junit.Assert.assertNull(store.resolveInstalledLauncher(card))
    }

    @Test fun `APK policy blocks center opening while preserving file and window catalog entry`() {
        val root = tmp.newFolder("center-policy-root")
        val desktop = File(root, "usr/share/applications/example.desktop")
        desktop.parentFile.mkdirs()
        desktop.writeText("[Desktop Entry]\nType=Application\nName=Example\nExec=/usr/bin/example %F\n")
        val desc = File(root, "var/lib/pacman/local/example-1.0-1/desc")
        desc.parentFile.mkdirs()
        desc.writeText("%NAME%\nexample\n\n%VERSION%\n1.0-1\n")
        File(desc.parentFile, "files").writeText("%FILES%\nusr/share/applications/example.desktop\n")
        val home = tmp.newFolder("center-policy-home")
        val store = CatalogStore({ root }, { home }, { File(tmp.root, "center-policy-user.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[{"appId":"example","desktopId":"example.desktop","packageName":"example","name":"Example","execOverride":["/usr/bin/example"]}],"storeOpenPolicies":[{"desktopId":"example.desktop","packageName":"example","openFromCenter":false}]}""" })
        val catalog = store.refresh()
        val card = store.store.value.installed.single { it.desktopId == "example.desktop" }
        assertFalse(card.openFromCenter)
        assertEquals(StoreAction.NONE, card.action)
        org.junit.Assert.assertNull(store.resolveInstalledLauncher(card.copy(launchable = true, action = StoreAction.OPEN)))
        assertEquals(listOf("/usr/bin/example"), catalog.installed.single { it.desktopId == card.desktopId }.argv)
        assertTrue(store.windowApplications.value.any { it.desktopId == card.desktopId })
        val fileHandler = store.fileApplications().single { it.desktopId == card.desktopId }
        assertEquals(listOf("/usr/bin/example", "/home/Tester42/a b;$%.txt"), fileHandler.commandForFile("/home/Tester42/a b;$%.txt"))
        assertEquals(listOf("/usr/bin/example", "/home/Tester42/project"), fileHandler.commandForFile("/home/Tester42/project"))
        val local = fileHandler.copy(launchEntry = null)
        assertEquals(listOf("/usr/bin/gio", "launch", "--", local.guestDesktopPath, "/home/Tester42/a b;$%.txt"), local.commandForFile("/home/Tester42/a b;$%.txt"))
    }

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

    @Test fun `APK entry cannot overwrite a desktop owned by another package`() {
        val root = tmp.newFolder("foreign-owner-root")
        val apps = File(root, "usr/share/applications").apply { mkdirs() }
        File(apps, "example.desktop").writeText("[Desktop Entry]\nType=Application\nName=User editor\nExec=/usr/bin/local-editor\nCategories=Office;\n")
        val local = File(root, "var/lib/pacman/local/local-editor-1.0-1").apply { mkdirs() }
        File(local, "desc").writeText("%NAME%\nlocal-editor\n\n%VERSION%\n1.0-1\n")
        File(local, "files").writeText("%FILES%\nusr/share/applications/example.desktop\n")
        val home = tmp.newFolder("foreign-owner-home")
        val store = CatalogStore({ root }, { home }, { File(home, "catalog.json") },
            guestHome = { "/home/Tester42" }, curatedJson = { """{"apps":[{"appId":"example","desktopId":"example.desktop","packageName":"example","name":"Official editor","execOverride":["/usr/bin/example"]}]}""" })
        val snapshot = store.refresh()
        val card = store.store.value.installed.single { it.desktopId == "example.desktop" }
        assertEquals("User editor", card.name)
        assertEquals(StoreSource.LOCAL, card.source)
        assertEquals(StoreCategory.OTHER, card.storeCategory)
        assertEquals(listOf("/usr/bin/local-editor"), snapshot.installed.single { it.desktopId == card.desktopId }.argv)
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
            guestHome = { "/home/Tester42" }, curatedJson = { """{"schemaVersion":1,"apps":[]}""" },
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
            guestHome = { "/home/Tester42" }, curatedJson = {
                """{"schemaVersion":2,"apps":[],"inputCapabilities":[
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
            guestHome = { "/home/Tester42" }, curatedJson = {
                """{"schemaVersion":2,"apps":[],"inputCapabilities":[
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
            guestHome = { "/home/Tester42" }, curatedJson = {
                """{"schemaVersion":2,"apps":[],"inputCapabilities":[
                  {"appId":"unknown-contract","backBehavior":"magic"},
                  {"appId":"","backBehavior":"history-alt-left"}
                ]}"""
            },
        )

        assertEquals(BackBehavior.PICO_SYSTEM, store.backBehaviorForAppId("unknown-contract"))
    }
}
