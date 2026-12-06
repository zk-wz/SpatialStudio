package com.zkwz.spatialstudio.supervisor

import android.content.res.AssetManager
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.zip.ZipInputStream

/** The supervised core always uses its matching modules. A distribution client keeps its own ABI. */
internal class GuestAudioComponent(val prefix: String, private val useBundledClient: Boolean) {
    val serviceCommand = listOf("/usr/bin/bash", "$prefix/session.sh")
    val probeCommand = listOf("/usr/bin/timeout", "--kill-after=1s", "2s", "$prefix/bin/spatial-audio-ready")
    private val socketEnvironment = mapOf(
        "PIPEWIRE_RUNTIME_DIR" to "/run/spatialdesktop",
        "PIPEWIRE_REMOTE" to "pipewire-0",
    )
    val serviceEnvironment = socketEnvironment + mapOf(
        "XDG_RUNTIME_DIR" to "/run/spatialdesktop",
        "PIPEWIRE_CONFIG_DIR" to prefix,
        "PIPEWIRE_MODULE_DIR" to "$prefix/modules",
        "SPA_PLUGIN_DIR" to "$prefix/spa",
    )

    fun configureClient(env: MutableMap<String, String>) {
        env.putAll(if (useBundledClient) serviceEnvironment else socketEnvironment)
        if (useBundledClient) {
            env["LD_LIBRARY_PATH"] = listOfNotNull(env["LD_LIBRARY_PATH"], "$prefix/client-lib").joinToString(":")
        }
        env["ALSA_CONFIG_PATH"] = "$prefix/alsa.conf"
        env["SDL_AUDIODRIVER"] = "pipewire,alsa"
        env["SDL_AUDIO_DRIVER"] = "pipewire,alsa"
        env["ALSOFT_DRIVERS"] = "pipewire,alsa"
        env["GST_PLUGIN_FEATURE_RANK"] = listOfNotNull("alsasink:300,pulsesink:0", env["GST_PLUGIN_FEATURE_RANK"]).joinToString(",")
        env["GST_PLUGIN_PATH_1_0"] = listOfNotNull("$prefix/gstreamer-1.0", env["GST_PLUGIN_PATH_1_0"] ?: env["GST_PLUGIN_PATH"]).joinToString(":")
        env["PATH"] = "$prefix/bin/client:" + (env["PATH"] ?: "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
    }
}

internal const val WINE_AUDIO_VERSION = "261112-3"

/** Replace only the Wine recipe's managed entry, never its verified runtime or a custom launcher. */
internal fun installWineAudioEntry(root: File, component: File) {
    val relative = "usr/local/bin/spatial-wine"
    val entry = File(root, relative)
    if (!entry.isFile || entry.canonicalFile != File(root.canonicalFile, relative)) return
    val owner = "#!/usr/bin/python3\n# SpatialStudio-managed Wine launcher v1\n".toByteArray()
    if (!entry.inputStream().use { it.readNBytes(owner.size).contentEquals(owner) }) return
    val launcher = File(component, "bin/spatial-wine").readBytes()
    if (entry.length() == launcher.size.toLong() && entry.readBytes().contentEquals(launcher)) return
    val staged = File.createTempFile(".spatial-wine-", null, entry.parentFile)
    try {
        staged.writeBytes(launcher)
        if (!staged.setReadable(true, false) || !staged.setExecutable(true, false)) throw IOException("cannot stage Wine launcher")
        Files.move(staged.toPath(), entry.toPath(), ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    } finally {
        staged.delete()
    }
}

/** APK-owned component under the existing runtime bind, never an ALPM installation or rootfs overlay. */
internal fun prepareGuestAudio(assets: AssetManager, runtime: File): File {
    val name = assets.list("guest-audio")?.singleOrNull() ?: throw IOException("missing audio component")
    val revision = name.removeSuffix(".zip")
    val root = File(runtime, "guest-audio")
    val component = File(root, revision)
    if (!component.isDirectory) {
        Files.createDirectories(root.toPath())
        val staging = Files.createTempDirectory(root.toPath(), "stage-").toFile()
        try {
            assets.open("guest-audio/$name").use { raw -> ZipInputStream(raw).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val target = File(staging, entry.name)
                    Files.createDirectories(target.parentFile!!.toPath())
                    target.outputStream().use { zip.copyTo(it) }
                    if (entry.name.startsWith("bin/") && !target.setExecutable(true, true)) {
                        throw IOException("cannot stage audio executable")
                    }
                }
            } }
            Files.move(staging.toPath(), component.toPath(), ATOMIC_MOVE)
            root.listFiles()?.forEach { old ->
                if (old != component) Files.walk(old.toPath()).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
                }
            }
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }
    return component
}
