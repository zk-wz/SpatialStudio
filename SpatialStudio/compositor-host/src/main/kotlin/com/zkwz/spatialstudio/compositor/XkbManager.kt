package com.zkwz.spatialstudio.compositor

import android.os.ParcelFileDescriptor
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** The compositor serializes startup. Resolve the active payload at startup, not at app creation. */
class XkbManager(private val xkbDir: File, private val archive: () -> File?) {
    fun ensureExtracted(): Boolean = try {
        prepareKeymapTree(xkbDir, archive()) { source, stage ->
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                val result = CompositorNative.nativeExtractXkb(descriptor.fd, stage.absolutePath)
                if (result?.contains("\"ok\":true") != true) throw IOException(result ?: "xkb extraction failed")
            }
        }
        true
    } catch (error: IOException) {
        StructuredLog.event(LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.ROOTFS_VERIFY_FAILED,
            result = "error", errorCode = ErrorCode.ROOTFS_VERIFY_FAILED,
            fields = mapOf("detail" to error.message.orEmpty(), "target" to "xkb"))
        false
    }
}

internal fun prepareKeymapTree(target: File, source: File?, extract: (File, File) -> Unit) {
    val old = target.resolveSibling("${target.name}.old")
    val stage = target.resolveSibling("${target.name}.partial")
    fun complete(root: File) = root.resolve("rules/evdev").isFile && root.resolve("symbols/us").isFile
    fun marker(root: File) = root.resolve("xkb-extracted-v1")
    if (!target.exists() && old.isDirectory) Files.move(old.toPath(), target.toPath(), ATOMIC_MOVE)
    if (old.exists() && !old.deleteRecursively()) throw IOException("cannot retire old keymaps")
    // Verified environment archives live under <version>-<sha256>/payload. A legacy
    // cache may be replaced in place; avoid hashing its entire contents on each start.
    val identity = source?.let { "${it.path}:${it.length()}:${it.lastModified()}" }
    if (complete(target) && marker(target).isFile && (identity == null || marker(target).readText() == identity)) return
    if (source == null) throw IOException("no active xkb archive")
    if (stage.exists() && !stage.deleteRecursively()) throw IOException("cannot clear staged keymaps")
    if (!stage.mkdirs()) throw IOException("cannot stage keymaps")
    try {
        extract(source, stage)
        if (!complete(stage)) throw IOException("incomplete xkb archive")
        marker(stage).writeText(checkNotNull(identity))
        if (target.exists()) Files.move(target.toPath(), old.toPath(), ATOMIC_MOVE)
        try {
            Files.move(stage.toPath(), target.toPath(), ATOMIC_MOVE)
        } catch (failure: IOException) {
            if (old.exists()) Files.move(old.toPath(), target.toPath(), ATOMIC_MOVE)
            throw failure
        }
        old.deleteRecursively()
    } finally {
        if (stage.exists()) stage.deleteRecursively()
    }
}
