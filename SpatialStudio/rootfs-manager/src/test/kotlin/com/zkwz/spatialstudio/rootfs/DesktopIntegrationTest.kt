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

    private fun ensure(root: File, policy: String) =
        DesktopIntegration.ensure(root, policy, mapOf("PATH" to "/usr/local/bin:/usr/bin:/bin"))

    @Test fun `APK folder default migrates to host files while user and unrelated defaults remain`() {
        val root = root()
        HostApplications.ensureInstalled(root)
        val system = File(root, "etc/xdg/mimeapps.list").apply { parentFile.mkdirs(); writeText("# SpatialStudio-managed desktop integration v1\n[Default Applications]\ninode/directory=thunar.desktop;\nimage/png=custom.desktop;\n") }
        val user = File(root, "home/user/.config/mimeapps.list").apply { parentFile.mkdirs(); writeText("[Default Applications]\ninode/directory=custom.desktop;\n") }
        val config = policy().put("handlers", JSONArray().put(JSONObject().put("desktopId", "spatialstudio-files.desktop").put("mimePrefixes", JSONArray(listOf("inode/directory")))))
        ensure(root, config.toString())
        assertTrue(system.readText().contains("inode/directory=spatialstudio-files.desktop;"))
        assertTrue(system.readText().contains("image/png=custom.desktop;"))
        assertTrue(user.readText().contains("inode/directory=custom.desktop;"))
        assertTrue(File(directory(root), "spatialstudio-files.desktop").isFile)
        system.writeText("[Default Applications]\ninode/directory=thunar.desktop;\n")
        ensure(root, config.toString())
        assertTrue(system.readText().contains("inode/directory=thunar.desktop;"))
    }

    @Test fun `all desktop actions inherit approved environment while field codes and translations survive`() {
        val root = root(); val original = File(root, "usr/share/applications/browser.desktop").readText()
        ensure(root, policy().toString())
        val target = File(directory(root), "browser.desktop")
        val text = target.readText()
        assertTrue(text.contains("Exec=${DesktopIntegration.LAUNCHERS}/browser.desktop /usr/lib/browser/browser %u"))
        assertTrue(text.contains("Exec=${DesktopIntegration.LAUNCHERS}/browser.desktop /usr/lib/browser/browser --private-window %u"))
        assertTrue(File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop").canExecute())
        assertTrue(text.contains("DBusActivatable=false")); assertTrue(text.contains("Name[zh_CN]=浏览器"))
        assertEquals(original, File(root, "usr/share/applications/browser.desktop").readText())
        ensure(root, policy().toString())
        assertEquals(text, target.readText())
    }

    @Test fun `defaults use actual declared types and disappear when viewer is uninstalled`() {
        val root = root()
        val viewer = File(root, "usr/share/applications/viewer.desktop").apply {
            writeText("[Desktop Entry]\nType=Application\nExec=/usr/bin/viewer %F\nMimeType=image/jpeg;image/png;video/webm;\n")
        }
        val user = File(root, "home/user/.config/mimeapps.list").apply { parentFile.mkdirs(); writeText("[Default Applications]\nimage/jpeg=custom.desktop;\n") }
        ensure(root, policy().toString())
        val defaults = File(root, "etc/xdg/mimeapps.list")
        assertTrue(defaults.readText().contains("image/jpeg=viewer.desktop;"))
        assertTrue(defaults.readText().contains("image/png=viewer.desktop;"))
        assertFalse(defaults.readText().contains("video/webm="))
        assertTrue(user.readText().contains("image/jpeg=custom.desktop;"))
        viewer.delete(); ensure(root, policy().toString())
        // Standard consumers skip a desktop ID once the corresponding application is absent.
        assertFalse(File(root, "usr/share/applications/viewer.desktop").exists())
    }

    @Test fun `source removal or unsupported version retires only owned overlay`() {
        val root = root(); ensure(root, policy().toString())
        File(root, "var/lib/pacman/local/browser-1-1/desc").delete()
        ensure(root, policy().toString())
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
        ensure(root, config.toString())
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

    @Test fun `managed handoff drops caller libraries and plugins and keeps target settings`() {
        val root = root()
        val config = policy()
        val launcher = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        val session = mapOf("PATH" to "/audio/bin:/usr/bin", "LD_LIBRARY_PATH" to "/audio/client-lib",
            "QT_QPA_PLATFORM" to "wayland", "WAYLAND_DISPLAY" to "wayland-0")
        fun launch(): Map<String, String> {
            val builder = ProcessBuilder(launcher.absolutePath, "/usr/bin/env")
            builder.environment().apply {
                clear()
                putAll(mapOf("PATH" to "/opt/caller", "LD_LIBRARY_PATH" to "/opt/caller/lib",
                    "LD_PRELOAD" to "libm.so.6", "DISPLAY" to ":7", "XAUTHORITY" to "/opt/caller/auth",
                    "GTK_PATH" to "/opt/caller/gtk", "QT_PLUGIN_PATH" to "/opt/caller/plugins",
                    "QT_QPA_PLATFORM_PLUGIN_PATH" to "/opt/caller/qpa", "QT_QPA_PLATFORM" to "xcb",
                    "XDG_ACTIVATION_TOKEN" to "token"))
            }
            val process = builder.start()
            val result = process.inputStream.bufferedReader().readLines().associate {
                it.substringBefore('=') to it.substringAfter('=')
            }
            assertEquals(0, process.waitFor())
            return result
        }
        DesktopIntegration.ensure(root, config.toString(), session)
        val handoff = launch()
        for ((name, value) in session) assertEquals(value, handoff[name])
        assertEquals("token", handoff["XDG_ACTIVATION_TOKEN"])
        assertEquals("compatible", handoff["APP_MODE"])
        for (name in listOf("LD_PRELOAD", "QT_PLUGIN_PATH", "QT_QPA_PLATFORM_PLUGIN_PATH", "GTK_PATH",
            "DISPLAY", "XAUTHORITY")) assertFalse(name in handoff)

        config.getJSONArray("environments").getJSONObject(0).getJSONObject("environment")
            .put("LD_PRELOAD", "libc.so.6").put("QT_QPA_PLATFORM", "target")
        ensure(root, config.toString())
        val updated = launch()
        assertEquals("libc.so.6", updated["LD_PRELOAD"])
        assertEquals("target", updated["QT_QPA_PLATFORM"])
        assertFalse("LD_LIBRARY_PATH" in updated)
    }

    @Test fun `xdg open restores the session before resolving a personal default and preserves arguments`() {
        val root = root()
        val opener = File(root, "${DesktopIntegration.OPEN_DIRECTORY}/xdg-open")
        val data = root.resolve("personal data")
        val personal = data.resolve("applications/userapp-example.desktop")
        personal.parentFile!!.mkdirs()
        val entry = "[Desktop Entry]\nType=Application\nExec=/usr/lib/browser/browser %u\n"
        personal.writeText(entry)
        val session = mapOf("PATH" to "/usr/bin:/bin", "LD_LIBRARY_PATH" to "/run/audio")
        DesktopIntegration.ensure(root, policy().toString(), session)
        assertTrue(opener.canExecute())
        assertEquals(entry, personal.readText())
        // Substitute a recorder for the system resolver in the temporary root.
        val resolver = root.resolve("resolver")
        resolver.writeText("#!/bin/sh\nprintf '%s\\n' \"\$XDG_DATA_HOME\" \"\$LD_LIBRARY_PATH\" \"\$LD_PRELOAD\" " +
            "\"\$APP_MODE\" \"\$XDG_ACTIVATION_TOKEN\" \"\$@\"\nexit 23\n")
        resolver.setExecutable(true)
        val script = opener.readText()
        assertTrue(script.contains("'/usr/bin/xdg-open'"))
        opener.writeText(script.replace("/usr/bin/xdg-open", resolver.absolutePath))
        val uri = "https://example.org/?a=1&b='\$value'%20x"
        val file = "/tmp/file with spaces"
        val process = ProcessBuilder(opener.absolutePath, uri, file).apply {
            environment().clear()
            environment().putAll(mapOf("XDG_DATA_HOME" to data.path, "XDG_ACTIVATION_TOKEN" to "token",
                "LD_LIBRARY_PATH" to "/opt/caller", "LD_PRELOAD" to "libc.so.6"))
        }.start()
        assertEquals(listOf(data.path, "/run/audio", "", "", "token", uri, file),
            process.inputStream.bufferedReader().readLines())
        assertEquals(23, process.waitFor())
    }

    @Test fun `plain handlers use the shared launcher without replacing bus activation or local overrides`() {
        val root = root()
        val config = policy()
        val entry = config.getJSONArray("environments").getJSONObject(0)
        entry.remove("environment")
        config.put("environments", JSONArray()).put("associations", JSONArray().put(entry))
        val target = File(directory(root), "browser.desktop")
        val script = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        ensure(root, config.toString())
        assertTrue(target.readText().contains("DBusActivatable=true"))
        assertTrue(script.readText().contains("unset LD_LIBRARY_PATH LD_PRELOAD"))
        val local = root.resolve("usr/local/share/applications/browser.desktop")
        local.parentFile.mkdirs()
        local.writeText("local")
        ensure(root, config.toString())
        assertFalse(target.exists())
        assertFalse(script.exists())
        assertEquals("local", local.readText())
    }

    @Test fun `environment launcher returns real failure and refuses empty invocation without dumping environment`() {
        val root = root(); ensure(root, policy().toString())
        val launcher = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        val failed = ProcessBuilder(launcher.absolutePath, "/bin/sh", "-c", "exit 17").start()
        assertEquals(17, failed.waitFor())
        val empty = ProcessBuilder(launcher.absolutePath).redirectErrorStream(true).start()
        assertEquals("", empty.inputStream.bufferedReader().readText())
        assertEquals(64, empty.waitFor())
    }

    @Test fun `obsolete launchers are retired and redirected or foreign launchers are refused`() {
        val root = root(); ensure(root, policy().toString())
        val launcher = File(root, "${DesktopIntegration.LAUNCHERS}/browser.desktop")
        val unrelated = File(launcher.parentFile, "custom.desktop").apply { writeText("user owned") }
        ensure(root, policy().put("environments", JSONArray()).toString())
        assertFalse(launcher.exists())
        assertEquals("user owned", unrelated.readText())
        val other = temporary.newFile()
        Files.createSymbolicLink(launcher.toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { ensure(root, policy().toString()) }
        launcher.delete(); launcher.writeText("user owned")
        assertThrows(IllegalArgumentException::class.java) { ensure(root, policy().toString()) }
        assertEquals("user owned", launcher.readText())
    }

    @Test fun `existing system default and unrelated sections survive missing defaults initialization`() {
        val root = root()
        File(root, "usr/share/applications/viewer.desktop").writeText("[Desktop Entry]\nType=Application\nExec=/usr/bin/viewer %F\nMimeType=image/jpeg;image/png;\n")
        val system = File(root, "etc/xdg/mimeapps.list").apply {
            parentFile!!.mkdirs()
            writeText("[Default Applications]\nimage/jpeg=custom.desktop;\n[Added Associations]\ntext/plain=editor.desktop;\n")
        }
        ensure(root, policy().toString())
        val result = system.readText()
        assertTrue(result.contains("image/jpeg=custom.desktop;\n"))
        assertTrue(result.contains("image/png=viewer.desktop;\n"))
        assertTrue(result.contains("[Added Associations]\ntext/plain=editor.desktop;"))
        ensure(root, policy().toString())
        assertEquals(result, system.readText())
    }

    @Test fun `redirected source or destination and foreign override are refused`() {
        val root = root(); val other = temporary.newFile()
        val source = File(root, "usr/share/applications/browser.desktop")
        source.delete(); Files.createSymbolicLink(source.toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { ensure(root, policy().toString()) }
        source.delete(); source.writeText("[Desktop Entry]\nExec=/bin/browser %u\n")
        directory(root).mkdirs(); val target = File(directory(root), "browser.desktop").apply { writeText("user customization") }
        assertThrows(IllegalArgumentException::class.java) { ensure(root, policy().toString()) }
        assertEquals("user customization", target.readText())
    }

    @Test fun `malformed system configuration is preserved and rejected instead of publishing unusable defaults`() {
        val root = root()
        val system = File(root, "etc/xdg/mimeapps.list").apply { parentFile!!.mkdirs(); writeText("read failed\n") }
        assertThrows(IllegalArgumentException::class.java) { ensure(root, policy().toString()) }
        assertEquals("read failed\n", system.readText())
    }
}
