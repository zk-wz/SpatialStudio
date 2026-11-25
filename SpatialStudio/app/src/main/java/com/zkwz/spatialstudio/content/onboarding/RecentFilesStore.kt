package com.zkwz.spatialstudio.content.onboarding

import android.net.Uri
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

data class RecentFile(
    val guestPath: String,
    val name: String,
    val folder: String,
    val openedAt: Long,
)

/**
 * Reads the guest's GTK recent-documents file on demand. There is deliberately
 * no file-system walk, watcher, database or background service here.
 */
class RecentFilesStore(
    private val home: () -> File,
    private val guestHome: () -> String,
    private val external: File,
) {
    private val homePrefix get() = guestHome().trimEnd('/') + "/"
    private val state = MutableStateFlow<List<RecentFile>>(emptyList())
    val recent = state.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        state.value = load()
    }

    private fun load(): List<RecentFile> {
        val xbel = File(home(), ".local/share/recently-used.xbel")
        if (!xbel.isFile || xbel.length() == 0L || xbel.length() > MAX_BYTES) return emptyList()
        return try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(xbel.reader(Charsets.UTF_8))
            val found = LinkedHashMap<String, RecentFile>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "bookmark") {
                    readBookmark(parser)?.let { file ->
                        val mapped = resolve(file.first) ?: return@let
                        if (!allowed(file.first)) return@let
                        if (!mapped.isFile || mapped.length() == 0L) return@let
                        val canonical = mapped.canonicalPath
                        found[canonical] = RecentFile(
                            guestPath = file.first,
                            name = mapped.name,
                            folder = folderLabel(file.first),
                            openedAt = if (file.second > 0L) file.second else mapped.lastModified(),
                        )
                    }
                }
                event = parser.next()
            }
            found.values.sortedByDescending { it.openedAt }.take(MAX_ENTRIES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun readBookmark(parser: XmlPullParser): Pair<String, Long>? {
        val href = parser.getAttributeValue(null, "href") ?: return null
        if (!href.startsWith("file://")) return null
        val path = try {
            Uri.decode(Uri.parse(href).path ?: return null)
        } catch (_: Exception) {
            return null
        }
        val stamp = parser.getAttributeValue(null, "visited")
            ?: parser.getAttributeValue(null, "modified")
        val timestamp = parseTime(stamp) ?: 0L
        return path to timestamp
    }

    private fun resolve(guestPath: String): File? {
        val mapped = when {
            guestPath.startsWith(homePrefix) -> File(home(), guestPath.removePrefix(homePrefix))
            guestPath.startsWith(SHARED_PREFIX) -> File(external, guestPath.removePrefix(SHARED_PREFIX))
            else -> return null
        }
        val root = when {
            guestPath.startsWith(homePrefix) -> home()
            else -> external
        }
        return try {
            val canonical = mapped.canonicalFile
            val rootPath = root.canonicalPath + File.separator
            if (canonical.path.startsWith(rootPath)) canonical else null
        } catch (_: Exception) {
            null
        }
    }

    private fun allowed(guestPath: String): Boolean {
        val relative = when {
            guestPath.startsWith(homePrefix) -> guestPath.removePrefix(homePrefix)
            guestPath.startsWith(SHARED_PREFIX) -> guestPath.removePrefix(SHARED_PREFIX)
            else -> return false
        }.trimStart('/')
        if (relative.isBlank()) return false
        val segments = relative.split('/')
        if (segments.any { it.isBlank() || it.startsWith(".") }) return false
        if (segments.any { it in EXCLUDED_DIRS }) return false
        val extension = relative.substringAfterLast('.', "").lowercase()
        if (extension in EXCLUDED_EXTENSIONS) return false
        return true
    }

    private fun folderLabel(guestPath: String): String {
        val relative = when {
            guestPath.startsWith(homePrefix) -> guestPath.removePrefix(homePrefix)
            guestPath.startsWith(SHARED_PREFIX) -> guestPath.removePrefix(SHARED_PREFIX)
            else -> ""
        }.trimStart('/')
        return relative.substringBeforeLast('/', "").ifBlank {
            if (guestPath.startsWith(SHARED_PREFIX)) "Android" else "Home"
        }
    }

    private fun parseTime(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                Instant.parse(value).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 512L * 1024L
        const val MAX_ENTRIES = 8
        const val SHARED_PREFIX = "/mnt/shared/"
        val EXCLUDED_DIRS = setOf(
            "Android", "node_modules", "tmp", "temp", "logs", "log", "cache", "Cache", "Trash",
        )
        val EXCLUDED_EXTENSIONS = setOf(
            "log", "tmp", "part", "lock", "pid", "db", "db-wal", "db-shm", "cache", "swp", "swo",
        )
    }
}
