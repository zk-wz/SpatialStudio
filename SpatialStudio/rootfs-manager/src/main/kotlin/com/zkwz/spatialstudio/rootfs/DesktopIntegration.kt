package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.json.JSONObject

/** Standard XDG metadata derived from the same APK-owned launch environment as the application centre. */
object DesktopIntegration {
    private const val HEADER = "# SpatialStudio-managed desktop integration v1\n"
    private const val SCRIPT_HEADER = "#!/bin/sh\n$HEADER"
    const val OPEN_DIRECTORY = "${HostApplications.DATA_DIRECTORY}/bin"
    internal const val LAUNCHERS = "${HostApplications.DATA_DIRECTORY}/launchers"
    private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,159}\\.desktop")
    private val MIME = Regex("[a-z0-9][a-z0-9.+-]*/[a-z0-9.+-]+")

    @Synchronized fun ensure(root: File, policy: String, session: Map<String, String>) {
        require(policy.length <= 256 * 1024)
        val config = JSONObject(policy)
        require(config.getInt("schemaVersion") == 1)
        val destination = safe(root, HostApplications.DATA_DIRECTORY.removePrefix("/") + "/applications")
        destination.mkdirs()
        val launchers = safe(root, LAUNCHERS.removePrefix("/"))
        launchers.mkdirs()
        // A personal default can bypass every managed desktop entry. Start
        // xdg-utils in the session environment and let it resolve the user's choice.
        val opener = safe(root, "${OPEN_DIRECTORY.removePrefix("/")}/xdg-open")
        opener.parentFile!!.mkdirs()
        publish(opener, launcherScript(session, "/usr/bin/xdg-open"), executable = true)
        val environments = config.getJSONArray("environments")
        require(environments.length() <= 32)
        val associations = config.optJSONArray("associations") ?: org.json.JSONArray()
        val managed = HashSet<String>()
        for (index in 0 until environments.length() + associations.length()) {
            val explicit = index < environments.length()
            val row = if (explicit) environments.getJSONObject(index)
                else associations.getJSONObject(index - environments.length())
            val desktop = row.getString("desktopId").also { require(ID.matches(it)) }
            require(managed.add(desktop))
            val name = row.getString("packageName")
            val version = row.getString("version")
            require(name.matches(Regex("[a-z0-9][a-z0-9@._+-]{0,127}")))
            require(version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,99}")))
            val source = safe(root, "usr/share/applications/$desktop")
            val record = safe(root, "var/lib/pacman/local/$name-$version/desc")
            val installed = record.isFile && record.length() <= 128 * 1024 &&
                record.readText().let { "%NAME%\n$name\n" in it && "%VERSION%\n$version\n" in it }
            val target = safe(root, HostApplications.DATA_DIRECTORY.removePrefix("/") + "/applications/$desktop")
            val launcher = safe(root, "${LAUNCHERS.removePrefix("/")}/$desktop")
            if (!installed || !source.isFile) {
                removeManaged(target)
                removeManaged(launcher)
                continue
            }
            val original = text(source)
            val settings = session.toMutableMap()
            if (explicit) {
                val environment = row.getJSONObject("environment")
                require(environment.length() in 1..32)
                for (key in environment.keys()) settings[key] = environment.getString(key)
            } else {
                // Don't shadow local replacements or turn ordinary launchers into handlers.
                val entry = fields(original)
                if (entry["MimeType"].isNullOrBlank() || entry["Exec"].isNullOrBlank() ||
                    Files.exists(root.resolve("usr/local/share/applications/$desktop").toPath(), NOFOLLOW_LINKS)) {
                    removeManaged(target)
                    removeManaged(launcher)
                    continue
                }
            }
            // xdg-utils 1.2.1's generic Exec parser splits on whitespace without
            // unquoting. Keep approved environment values out of desktop argv:
            // GIO and even absolute-path xdg-open callers use this same launcher.
            publish(launcher, launcherScript(settings), executable = true)
            val prefix = "$LAUNCHERS/$desktop "
            var section = ""
            val transformed = original.lineSequence().map { line ->
                if (line.startsWith('[')) section = line
                when {
                    (section == "[Desktop Entry]" || section.startsWith("[Desktop Action ")) && line.startsWith("Exec=") ->
                        "Exec=" + prefix + line.removePrefix("Exec=")
                    explicit && section == "[Desktop Entry]" && line.startsWith("DBusActivatable=") -> "DBusActivatable=false"
                    else -> line
                }
            }.joinToString("\n")
            publish(target, HEADER + transformed)
        }
        // Retire only our own obsolete overrides, never user or package entries.
        for (file in destination.listFiles().orEmpty()) {
            if (ID.matches(file.name) && file.name !in managed && isManaged(file)) file.delete()
        }
        for (file in launchers.listFiles().orEmpty()) {
            if (ID.matches(file.name) && file.name !in managed && isManaged(file)) file.delete()
        }
        val defaults = linkedMapOf<String, String>()
        val handlers = config.getJSONArray("handlers")
        require(handlers.length() <= 16)
        for (index in 0 until handlers.length()) {
            val handler = handlers.getJSONObject(index)
            val desktop = handler.getString("desktopId").also { require(ID.matches(it)) }
            val source = listOf(destination.resolve(desktop), safe(root, "usr/local/share/applications/$desktop"),
                safe(root, "usr/share/applications/$desktop")).firstOrNull { it.isFile } ?: continue
            val fields = fields(text(source))
            if (fields["Hidden"] == "true" || fields["Type"] != "Application" || fields["Exec"].isNullOrBlank()) continue
            val prefixes = handler.getJSONArray("mimePrefixes")
            val choices = (0 until prefixes.length()).map(prefixes::getString)
            for (mime in fields["MimeType"].orEmpty().split(';').filter { MIME.matches(it) }) {
                if (choices.any { if (it.endsWith('/')) mime.startsWith(it) else mime == it }) defaults[mime] = desktop
            }
        }
        // Use the standard config location shared by GIO and xdg-utils. Older
        // xdg-mime implementations ignore defaults in XDG data directories.
        val system = safe(root, "etc/xdg/mimeapps.list")
        system.parentFile?.mkdirs()
        val stored = if (system.exists()) text(system) else ""
        // Migrate the old APK-installed folder default only. User MIME configuration keeps priority.
        val previous = if (stored.startsWith(HEADER) && defaults["inode/directory"] == "spatialstudio-files.desktop")
            stored.replace(Regex("(?m)^inode/directory=thunar\\.desktop;?$"), "inode/directory=spatialstudio-files.desktop;") else stored
        if (previous != stored) publish(system, previous, generated = true)
        val existing = linkedMapOf<String, String>()
        var active = false
        var sectionSeen = false
        for (line in previous.lineSequence()) {
            if (line.startsWith('[')) {
                require(line.endsWith(']'))
                sectionSeen = true
                active = line == "[Default Applications]"
            } else if (line.isNotBlank() && !line.trimStart().startsWith('#')) {
                require(sectionSeen && '=' in line) { "invalid system MIME configuration" }
                if (active) existing[line.substringBefore('=')] = line.substringAfter('=')
            }
        }
        val additions = defaults.filterKeys { it !in existing }.entries.sortedBy { it.key }
            .joinToString("") { (mime, desktop) -> "$mime=$desktop;\n" }
        if (additions.isNotEmpty()) {
            var inserted = false
            val updated = if ("[Default Applications]" in previous.lineSequence()) {
                previous.lineSequence().joinToString("\n") { line ->
                    if (!inserted && line == "[Default Applications]") {
                        inserted = true; "$line\n${additions.trimEnd()}"
                    } else line
                }
            } else previous.trimEnd() + "\n[Default Applications]\n" + additions
            publish(system, if (previous.isEmpty()) HEADER + updated.trimStart() else updated, generated = true)
        }
        removeManaged(destination.resolve("mimeapps.list"))
        refreshCache(destination)
    }

    private fun launcherScript(settings: Map<String, String>, command: String? = null): String {
        val assignments = settings.toSortedMap().map { (key, value) ->
            require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")))
            shellQuote("$key=$value")
        }
        return buildString {
            append(SCRIPT_HEADER)
            if (command == null) append("[ \"\$#\" -gt 0 ] || exit 64\n")
            // Use a shell builtin before loading env itself. Only the destination gets its own preloads.
            append("unset LD_LIBRARY_PATH LD_PRELOAD QT_PLUGIN_PATH QT_QPA_PLATFORM_PLUGIN_PATH GTK_PATH DISPLAY XAUTHORITY\n")
            append("exec /usr/bin/env -- ").append(assignments.joinToString(" "))
            if (command != null) append(' ').append(shellQuote(command))
            append(" \"\$@\"\n")
        }
    }

    internal fun refreshCache(directory: File) {
        val associations = sortedMapOf<String, MutableList<String>>()
        for (file in directory.listFiles().orEmpty().sortedBy { it.name }) {
            if (!ID.matches(file.name) || !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) continue
            val fields = fields(text(file))
            if (fields["Hidden"] == "true") continue
            for (mime in fields["MimeType"].orEmpty().split(';').filter { MIME.matches(it) })
                associations.getOrPut(mime) { mutableListOf() }.add(file.name)
        }
        publish(directory.resolve("mimeinfo.cache"), HEADER + "[MIME Cache]\n" + associations.entries.joinToString("") {
            "${it.key}=${it.value.joinToString(";", postfix = ";")}\n"
        }, generated = true)
    }

    private fun fields(text: String): Map<String, String> {
        var active = false
        val result = linkedMapOf<String, String>()
        for (line in text.lineSequence()) {
            if (line.startsWith('[')) active = line == "[Desktop Entry]"
            else if (active && '=' in line && !line.startsWith('#')) result[line.substringBefore('=')] = line.substringAfter('=')
        }
        return result
    }

    private fun shellQuote(value: String): String {
        require(value.none { it == '\u0000' || it == '\n' || it == '\r' })
        return "'${value.replace("'", "'\\''")}'"
    }
    private fun text(file: File): String {
        require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() <= 256 * 1024)
        return file.readText().replace("\r\n", "\n")
    }
    private fun isManagedContent(content: String): Boolean = content.startsWith(HEADER) || content.startsWith(SCRIPT_HEADER)
    private fun isManaged(file: File): Boolean = Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && isManagedContent(text(file))
    private fun removeManaged(file: File) { if (file.exists() && isManaged(file)) check(file.delete()) }
    private fun publish(file: File, content: String, generated: Boolean = false, executable: Boolean = false) {
        require(!Files.isSymbolicLink(file.toPath()))
        if (file.exists()) {
            val previous = text(file)
            if (previous == content) {
                if (executable) check(file.setExecutable(true, false))
                return
            }
            require(generated || isManagedContent(previous))
        }
        val temporary = Files.createTempFile(file.parentFile.toPath(), ".desktop-", ".tmp")
        try {
            temporary.toFile().writeText(content)
            check(temporary.toFile().setReadable(true, false))
            if (executable) check(temporary.toFile().setExecutable(true, false))
            Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
    private fun safe(root: File, relative: String): File {
        require(!Files.isSymbolicLink(root.toPath()) && relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." })
        var result = root.canonicalFile.toPath()
        for (part in relative.split('/')) { result = result.resolve(part); require(!Files.isSymbolicLink(result)) }
        return result.toFile()
    }
}
