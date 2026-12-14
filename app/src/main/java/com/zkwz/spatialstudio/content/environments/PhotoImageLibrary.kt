package com.zkwz.spatialstudio.content.environments

import android.content.Context
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.download.ArtifactDownloader
import com.zkwz.spatialstudio.download.TransferProgress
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
    private val downloader = ArtifactDownloader(File(root, "downloads"))
    private val originals by lazy {
        val rows = context.assets.open("environment-samples.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONArray(if (isPanorama) "panorama" else "photo")
        }
        List(rows.length()) { Artifact.parse(rows.getJSONObject(it)) }
    }

    suspend fun read(): List<WorkspacePhotoImage> = lock.withLock {
        builtIn.mkdirs()
        val samples = originals.mapIndexed { position, artifact ->
            val index = position + 1
            val name = (if (isPanorama) "sample_%02d.jpg" else "sample_%02d.png").format(java.util.Locale.ROOT, index)
            val file = File(builtIn, name)
            val preview = File(builtIn, artifact.fileName.substringBeforeLast('.') + ".jpg")
            if (!preview.isFile) {
                val partial = File(builtIn, preview.name + ".part")
                context.assets.open("environment-thumbnails/${preview.name}").use { input ->
                    partial.outputStream().use { input.copyTo(it) }
                }
                Files.move(partial.toPath(), preview.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            WorkspacePhotoImage("${if (isPanorama) "panorama-" else ""}builtin-$index", "示例 $index",
                file, index, kind, preview, file.isFile)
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

    suspend fun obtain(image: WorkspacePhotoImage, cancelled: () -> Boolean, progress: (TransferProgress) -> Unit) {
        val index = image.builtInIndex ?: return
        lock.withLock {
            if (image.file.isFile) return
            val downloaded = downloader.obtain(originals[index - 1], cancelled = cancelled, progress = progress)
            Files.move(downloaded.toPath(), image.file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    suspend fun delete(image: WorkspacePhotoImage) = lock.withLock {
        val index = image.builtInIndex
        if (index == null) {
            File(imported, image.id).deleteRecursively()
        } else {
            downloader.discard(originals[index - 1])
            Files.deleteIfExists(image.file.toPath())
        }
    }
}
