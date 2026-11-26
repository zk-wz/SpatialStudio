package com.zkwz.spatialstudio.content.environments

import android.content.Context
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoImage
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoKind
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** The picker and its final selection share the same suffix-only product rule. */
internal object PhotoImageFormats {
    val extensions = setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "bmp")
    fun accepts(name: String): Boolean = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in extensions
}

/** User imports own private copies; external originals and generated scene assets are independent. */
internal class PhotoImageLibrary(private val context: Context, private val kind: WorkspacePhotoKind) {
    private val isPanorama = kind == WorkspacePhotoKind.PANORAMA
    private val root = File(context.filesDir, if (isPanorama) "panorama-library" else "photo-library")
    private val builtIn = File(root, "built-in")
    private val imported = File(root, "imported")
    private val lock = Mutex()
    suspend fun read(): List<WorkspacePhotoImage> = lock.withLock {
        builtIn.mkdirs()
        val samples = (1..(if (isPanorama) 3 else 6)).map { index ->
            val name = (if (isPanorama) "sample_%02d.jpg" else "sample_%02d.png").format(java.util.Locale.ROOT, index)
            val file = File(builtIn, name)
            if (!file.isFile) {
                val partial = File(builtIn, "$name.part")
                context.assets.open("${if (isPanorama) "panorama-samples" else "photo-samples"}/$name").use { input -> partial.outputStream().use { input.copyTo(it) } }
                Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            WorkspacePhotoImage("${if (isPanorama) "panorama-" else ""}builtin-$index", "示例 $index", file, index, kind)
        }
        samples + imported.listFiles().orEmpty().sortedBy { it.lastModified() }.mapNotNull { directory ->
            val manifest = File(directory, "image.json")
            if (!manifest.isFile) null else {
                val row = JSONObject(manifest.readText())
                WorkspacePhotoImage(directory.name, row.getString("name"), File(directory, "source"), kind = kind)
            }
        }
    }

    suspend fun import(input: File): WorkspacePhotoImage = lock.withLock {
        val id = UUID.randomUUID().toString()
        val directory = File(imported, id).apply { mkdirs() }
        val copy = File(directory, "source")
        try {
            input.inputStream().use { source -> copy.outputStream().use { source.copyTo(it) } }
            val name = input.nameWithoutExtension
            File(directory, "image.json").writeText(JSONObject().put("name", name).toString())
            WorkspacePhotoImage(id, name, copy, kind = kind)
        } catch (failure: Throwable) { directory.deleteRecursively(); throw failure }
    }

    suspend fun delete(image: WorkspacePhotoImage) = lock.withLock {
        // Product deletion only applies to imported copies, never the shipped samples.
        if (image.builtInIndex == null) File(imported, image.id).deleteRecursively()
    }
}
