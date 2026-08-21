package com.zkwz.spatialstudio.catalog

import java.io.File
import java.util.Locale

/**
 * Chromium/Electron under PRoot: Ozone defaults to X11 unless the session
 * looks like Wayland, and the setuid/user-namespace sandbox cannot work
 * (fake uid, ptrace). We inject ozone + --no-sandbox at GUI launch.
 */
object ChromiumLaunch {
    val FLAGS = listOf(
        "--ozone-platform=wayland",
        "--no-sandbox",
        "--disable-gpu-sandbox",
        // Chromium 151's Wayland backend accepts ANGLE implementations, not
        // native EGL. OpenGLES makes ANGLE load the project Mesa EGL vendor;
        // the launcher then selects patched fd-less Zink/Kopper → Turnip.
        "--use-gl=angle",
        "--use-angle=opengles",
        "--disable-features=Vulkan",
        "--ignore-gpu-blocklist",
    )

    private val KNOWN = setOf(
        "chromium",
        "chromium-browser",
        "chrome",
        "google-chrome",
        "google-chrome-stable",
        "brave",
        "brave-browser",
        "vivaldi",
        "vivaldi-stable",
        "microsoft-edge",
        "microsoft-edge-stable",
        "opera",
        "code",
        "code-oss",
        "codium",
        "vscodium",
        "electron",
        "discord",
        "slack",
        "obsidian",
        "spotify",
        "signal-desktop",
        "element-desktop",
    )

    private val MARKERS = listOf(
        "chrome-sandbox",
        "chrome_crashpad_handler",
        "chrome_100_percent.pak",
        "v8_context_snapshot.bin",
    )

    fun looksLike(argv: List<String>, rootfsDir: File? = null): Boolean {
        val inner = unwrapFoot(argv).second
        val raw = inner.firstOrNull() ?: return false
        val base = raw.substringAfterLast('/').lowercase(Locale.ROOT)
        if (base in KNOWN) return true
        if (base.contains("chrom") || base.contains("electron")) return true
        return siblingMarker(raw, rootfsDir)
    }

    fun adjust(argv: List<String>, rootfsDir: File? = null): List<String> {
        if (argv.isEmpty()) return argv
        val (prefix, inner) = unwrapFoot(argv)
        if (!looksLike(inner, rootfsDir)) return argv
        // The distro Chromium/Chrome launchers already load our managed /etc
        // flags. Appending the same flags to argv creates duplicate GL
        // selectors; keep argv injection for Electron/direct binaries only.
        if (usesManagedSystemFlags(inner, rootfsDir)) return argv
        val extra = FLAGS.filter { flag -> !hasFlag(inner, flag) }
        if (extra.isEmpty()) return argv
        if (prefix.size + inner.size + extra.size > ExecParser.MAX_ARGC) return argv
        return prefix + inner + extra
    }

    internal fun hasFlag(argv: List<String>, flag: String): Boolean {
        val key = flag.substringBefore('=')
        return argv.any { it == flag || it == key || it.startsWith("$key=") }
    }

    private fun unwrapFoot(argv: List<String>): Pair<List<String>, List<String>> {
        val argv0 = argv.firstOrNull()?.substringAfterLast('/').orEmpty()
        return if (argv.size >= 3 && argv0 == "foot" && argv[1] == "--") {
            argv.take(2) to argv.drop(2)
        } else {
            emptyList<String>() to argv
        }
    }

    private fun siblingMarker(argv0: String, rootfsDir: File?): Boolean {
        if (rootfsDir == null || !argv0.startsWith("/")) return false
        val host = File(rootfsDir, argv0.removePrefix("/"))
        val dir = host.parentFile ?: return false
        return MARKERS.any { File(dir, it).isFile }
    }

    private fun usesManagedSystemFlags(argv: List<String>, rootfsDir: File?): Boolean {
        val root = rootfsDir ?: return false
        val raw = argv.firstOrNull()?.replace('\\', '/') ?: return false
        val base = raw.substringAfterLast('/').lowercase(Locale.ROOT)
        // Only the shell-resolved command and distro /usr/bin wrapper load
        // the flags file. /usr/lib/chromium/chromium is the direct ELF and
        // still needs argv injection.
        if ('/' in raw && raw != "/usr/bin/$base" && raw != "/bin/$base") return false
        val config = when (base) {
            "chromium", "chromium-browser" -> "etc/chromium-flags.conf"
            "chrome", "google-chrome", "google-chrome-stable" -> "etc/chrome-flags.conf"
            else -> return false
        }
        val file = File(root, config)
        if (!file.isFile) return false
        return runCatching {
            file.useLines { lines ->
                lines.firstOrNull().orEmpty().contains("SpatialStudio-managed")
            }
        }.getOrDefault(false)
    }
}
