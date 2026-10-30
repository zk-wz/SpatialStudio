package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopIntegrationTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun policy() = JSONObject().put("schemaVersion", 1).put("environments", JSONArray().put(JSONObject()
        .put("desktopId", "browser.desktop").put("packageName", "browser").put("version", "1-1")
        .put("environment", JSONObject().put("APP_MODE", "compatible"))))
        .put("handlers", JSONArray().put(JSONObject().put("desktopId", "viewer.desktop").put("mimePrefixes", JSONArray(listOf("image/")))))
    private fun root(): File = temporary.newFolder().also { root ->
        File(root, "var/lib/pacman/local/browser-1-1/desc").apply { parentFile.mkdirs(); writeText("%NAME%\nbrowser\n\n%VERSION%\n1-1\n") }
        File(root, "usr/share/applications/browser.desktop").apply { parentFile.mkdirs(); writeText("[Desktop Entry]\nType=Application\nName=Browser\nName[zh_CN]=浏览器\nExec=/usr/lib/browser/browser %u\nDBusActivatable=true\nMimeType=image/jpeg;text/html;\nActions=private;\n[Desktop Action private]\nName=Private\nExec=/usr/lib/browser/browser --private-window %u\n") }
    }
    private fun directory(root: File) = File(root, HostApplications.DATA_DIRECTORY.removePrefix("/") + "/applications")

    @Test fun `APK folder default migrates to host files while user and unrelated defaults remain`() {
        val root = root()
        HostApplications.ensureInstalled(root)
        val system = File(root, "etc/xdg/mimeapps.list").apply { parentFile.mkdirs(); writeText("# SpatialStudio-managed desktop integration v1\n[Default Applications]\ninode/directory=thunar.desktop;\nimage/png=custom.desktop;\n") }
        val user = File(root, "home/user/.config/mimeapps.list").apply { parentFile.mkdirs(); writeText("[Default Applications]\ninode/directory=custom.desktop;\n") }
        val config = policy().put("handlers", JSONArray().put(JSONObject().put("desktopId", "spatialstudio-files.desktop").put("mimePrefixes", JSONArray(listOf("inode/directory")))))
        DesktopIntegration.ensure(root, config.toString())
        assertTrue(system.readText().contains("inode/directory=spatialstudio-files.desktop;"))
        assertTrue(system.readText().contains("image/png=custom.desktop;"))
        assertTrue(user.readText().contains("inode/directory=custom.desktop;"))
        assertTrue(File(directory(root), "spatialstudio-files.desktop").isFile)
        system.writeText("[Default Applications]\ninode/directory=thunar.desktop;\n")
        DesktopIntegration.ensure(root, config.toString())
        assertTrue(system.readText().contains("inode/directory=thunar.desktop;"))
    }

    @Test fun `all desktop actions inherit approved environment while field codes and translations survive`() {
        val root = root(); val original = File(root, "usr/share/applications/browser.desktop").readText()
        DesktopIntegration.ensure(root, policy().toString())
        val target = File(directory(root), "browser.desktop")
        val text = target.readText()
        assertTrue(text.contains("Exec=${DesktopIntegration.LAUNCHERS}/browser.desktop /usr/lib/browser/browser %u"))
        assertTrue(text.contains("Exec=${DesktopIntegration.LAUNCHERS}/browser.desktop /usr/lib/browser/browser --private-window %u"))
        assertTrue(File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop").canExecute())
        assertTrue(text.contains("DBusActivatable=false")); assertTrue(text.contains("Name[zh_CN]=浏览器"))
        assertEquals(original, File(root, "usr/share/applications/browser.desktop").readText())
        DesktopIntegration.ensure(root, policy().toString())
        assertEquals(text, target.readText())
    }

    @Test fun `defaults use actual declared types and disappear when viewer is uninstalled`() {
        val root = root()
        val viewer = File(root, "usr/share/applications/viewer.desktop").apply {
            writeText("[Desktop Entry]\nType=Application\nExec=/usr/bin/viewer %F\nMimeType=image/jpeg;image/png;video/webm;\n")
        }
        val user = File(root, "home/user/.config/mimeapps.list").apply { parentFile.mkdirs(); writeText("[Default Applications]\nimage/jpeg=custom.desktop;\n") }
        DesktopIntegration.ensure(root, policy().toString())
        val defaults = File(root, "etc/xdg/mimeapps.list")
        assertTrue(defaults.readText().contains("image/jpeg=viewer.desktop;"))
        assertTrue(defaults.readText().contains("image/png=viewer.desktop;"))
        assertFalse(defaults.readText().contains("video/webm="))
        assertTrue(user.readText().contains("image/jpeg=custom.desktop;"))
        viewer.delete(); DesktopIntegration.ensure(root, policy().toString())
        // Standard consumers skip a desktop ID once the corresponding application is absent.
        assertFalse(File(root, "usr/share/applications/viewer.desktop").exists())
    }

    @Test fun `source removal or unsupported version retires only owned overlay`() {
        val root = root(); DesktopIntegration.ensure(root, policy().toString())
        File(root, "var/lib/pacman/local/browser-1-1/desc").delete()
        DesktopIntegration.ensure(root, policy().toString())
        assertFalse(File(directory(root), "browser.desktop").exists())
        assertFalse(File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop").exists())
        assertFalse(File(directory(root), "mimeinfo.cache").readText().contains("browser.desktop"))
    }

    @Test fun `generic xdg whitespace parsing preserves target environment and literal URI`() {
        val root = root()
        val probe = File(root, "probe.sh").apply { writeText("printf '%s\\n' \"\$APP_MODE\" \"\$@\"\n") }
        File(root, "usr/share/applications/browser.desktop").writeText(
            "[Desktop Entry]\nType=Application\nExec=/bin/sh ${probe.absolutePath} %u\n")
        val value = "spaces ' quotes \" slash \\ percent %u dollar \$HOME tick `uname`"
        val config = policy().apply {
            getJSONArray("environments").getJSONObject(0).getJSONObject("environment").put("APP_MODE", value)
        }
        DesktopIntegration.ensure(root, config.toString())
        val exec = File(directory(root), "browser.desktop").readLines().single { it.startsWith("Exec=") }
            .removePrefix("Exec=").removeSuffix(" %u")
            .replace(DesktopIntegration.LAUNCHERS, File(root, DesktopIntegration.LAUNCHERS).absolutePath)
        val uri = "https://example.org/a?literal=%u&quote='\"&dollar=\$HOME"
        // xdg-utils 1.2.1 search_desktop_file uses unquoted splitting rather
        // than Desktop Entry unquoting. Exercise that behavior with real exec.
        val process = ProcessBuilder("/bin/sh", "-c",
            "command=\$1\ntarget=\$2\nset -f\nset -- \$command\nexec \"\$@\" \"\$target\"", "test", exec, uri)
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor())
        assertEquals("$value\n$uri\n", output)
    }

    @Test fun `environment launcher returns real failure and refuses empty invocation without dumping environment`() {
        val root = root(); DesktopIntegration.ensure(root, policy().toString())
        val launcher = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        val failed = ProcessBuilder(launcher.absolutePath, "/bin/sh", "-c", "exit 17").start()
        assertEquals(17, failed.waitFor())
        val empty = ProcessBuilder(launcher.absolutePath).redirectErrorStream(true).start()
        assertEquals("", empty.inputStream.bufferedReader().readText())
        assertEquals(64, empty.waitFor())
    }

    @Test fun `obsolete launchers are retired and redirected or foreign launchers are refused`() {
        val root = root(); DesktopIntegration.ensure(root, policy().toString())
        val launcher = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        val unrelated = File(launcher.parentFile, "custom.desktop").apply { writeText("user owned") }
        DesktopIntegration.ensure(root, policy().put("environments", JSONArray()).toString())
        assertFalse(launcher.exists())
        assertEquals("user owned", unrelated.readText())
        val other = temporary.newFile()
        Files.createSymbolicLink(launcher.toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { DesktopIntegration.ensure(root, policy().toString()) }
        launcher.delete(); launcher.writeText("user owned")
        assertThrows(IllegalArgumentException::class.java) { DesktopIntegration.ensure(root, policy().toString()) }
        assertEquals("user owned", launcher.readText())
    }

    @Test fun `existing system default and unrelated sections survive missing defaults initialization`() {
        val root = root()
        File(root, "usr/share/applications/viewer.desktop").writeText("[Desktop Entry]\nType=Application\nExec=/usr/bin/viewer %F\nMimeType=image/jpeg;image/png;\n")
        val system = File(root, "etc/xdg/mimeapps.list").apply {
            parentFile!!.mkdirs()
            writeText("[Default Applications]\nimage/jpeg=custom.desktop;\n[Added Associations]\ntext/plain=editor.desktop;\n")
        }
        DesktopIntegration.ensure(root, policy().toString())
        val result = system.readText()
        assertTrue(result.contains("image/jpeg=custom.desktop;\n"))
        assertTrue(result.contains("image/png=viewer.desktop;\n"))
        assertTrue(result.contains("[Added Associations]\ntext/plain=editor.desktop;"))
        DesktopIntegration.ensure(root, policy().toString())
        assertEquals(result, system.readText())
    }

    @Test fun `redirected source or destination and foreign override are refused`() {
        val root = root(); val other = temporary.newFile()
        val source = File(root, "usr/share/applications/browser.desktop")
        source.delete(); Files.createSymbolicLink(source.toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { DesktopIntegration.ensure(root, policy().toString()) }
        source.delete(); source.writeText("[Desktop Entry]\nExec=/bin/browser %u\n")
        directory(root).mkdirs(); val target = File(directory(root), "browser.desktop").apply { writeText("user customization") }
        assertThrows(IllegalArgumentException::class.java) { DesktopIntegration.ensure(root, policy().toString()) }
        assertEquals("user customization", target.readText())
    }

    @Test fun `malformed system configuration is preserved and rejected instead of publishing unusable defaults`() {
        val root = root()
        val system = File(root, "etc/xdg/mimeapps.list").apply { parentFile!!.mkdirs(); writeText("read failed\n") }
        assertThrows(IllegalArgumentException::class.java) { DesktopIntegration.ensure(root, policy().toString()) }
        assertEquals("read failed\n", system.readText())
    }
}
