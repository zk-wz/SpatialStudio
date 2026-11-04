package com.zkwz.spatialstudio.resourcecache

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.zkwz.spatialstudio.download.Artifact
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

internal data class SharedCacheFile(val uri: Uri, val name: String, val bytes: Long, val modified: Long,
    val digest: String, val pending: Boolean)
internal data class SharedCacheDirectory(val tree: Uri, val directory: Uri, val label: String)

/** Read-only migration of a previously selected directory; never asks for a new grant or writes files. */
internal class LegacyDocumentArtifactCache(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val preferences by lazy { context.getSharedPreferences("resource-cache", Context.MODE_PRIVATE) }
    private val namespace = "SpatialStudio-resources-v1"
    private val format = Regex("([a-f0-9]{64})\\.([1-9][0-9]{0,10})\\.([a-f0-9-]{36})\\.(artifact|pending)")
    private val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_FLAGS)
    private data class Document(val uri: Uri, val name: String, val mime: String, val bytes: Long, val modified: Long, val flags: Long)

    fun configured() = preferences.contains("tree")

    private fun children(tree: Uri, parent: Uri): List<Document> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        return checkNotNull(resolver.query(uri, projection, null, null, null)).use { cursor ->
            val rows = ArrayList<Document>()
            while (cursor.moveToNext()) {
                if (rows.size >= 10000) throw IOException("resource cache entry limit")
                rows += Document(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)), cursor.getString(1),
                    cursor.getString(2), if (cursor.isNull(3)) 0 else cursor.getLong(3),
                    if (cursor.isNull(4)) 0 else cursor.getLong(4), cursor.getLong(5))
            }
            rows
        }
    }

    fun directory(): SharedCacheDirectory? {
        val tree = preferences.getString("tree", null)?.let(Uri::parse) ?: return null
        if (resolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission && it.isWritePermission })
            throw IOException("resource cache grant unavailable")
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val directory = children(tree, parent).single { it.name == namespace && it.mime == DocumentsContract.Document.MIME_TYPE_DIR }
        return SharedCacheDirectory(tree, directory.uri, label(tree))
    }

    private fun label(tree: Uri) = DocumentsContract.getTreeDocumentId(tree).substringAfter(':') + "/" + namespace

    fun files(directory: SharedCacheDirectory): List<SharedCacheFile> = children(directory.tree, directory.directory).mapNotNull { row ->
        val match = format.matchEntire(row.name) ?: return@mapNotNull null
        val declared = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        if (declared !in 1..Artifact.MAX_BYTES || row.mime == DocumentsContract.Document.MIME_TYPE_DIR) return@mapNotNull null
        SharedCacheFile(row.uri, row.name, row.bytes.coerceAtLeast(0), row.modified, match.groupValues[1], match.groupValues[4] == "pending")
    }

    private fun matches(file: SharedCacheFile, artifact: Artifact) = !file.pending && file.digest == artifact.sha256 &&
        file.name.startsWith("${artifact.sha256}.${artifact.size}.") && file.bytes == artifact.size

    private fun verified(file: SharedCacheFile, artifact: Artifact, active: () -> Unit): Boolean =
        checkNotNull(resolver.openInputStream(file.uri)).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(256 * 1024)
            var count = 0L
            while (true) {
                active()
                val n = input.read(buffer)
                if (n < 0) break
                if (n > artifact.size - count) return@use false
                digest.update(buffer, 0, n)
                count += n
            }
            count == artifact.size && digest.digest().joinToString("") { "%02x".format(it) } == artifact.sha256
        }

    fun open(artifact: Artifact, active: () -> Unit): InputStream? {
        val directory = directory() ?: return null
        for (file in files(directory).filter { matches(it, artifact) }.sortedByDescending { it.modified }) {
            if (verified(file, artifact, active)) return resolver.openInputStream(file.uri)
        }
        return null
    }

}
