package com.zkwz.spatialstudio.content.onboarding

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class RecentApp(val desktopId: String, val openedAt: Long)

/**
 * Small, explicit list of apps the user opened from SpatialStudio. It is not a
 * usage tracker: background launches, session recovery and guest-side starts
 * never reach this store.
 */
class RecentAppsStore(
    private val file: File,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val state = MutableStateFlow<List<RecentApp>>(emptyList())
    val recent = state.asStateFlow()

    init {
        scope.launch(io) { state.value = read() }
    }

    fun record(desktopId: String) {
        if (desktopId.isBlank()) return
        scope.launch(io) {
            val next = (listOf(RecentApp(desktopId, System.currentTimeMillis())) + state.value)
                .distinctBy { it.desktopId }
                .take(MAX_ENTRIES)
            write(next)
            state.value = next
        }
    }

    private fun read(): List<RecentApp> = try {
        if (!file.isFile) emptyList() else {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("desktopId")
                if (id.isBlank()) null else RecentApp(id, item.optLong("openedAt", 0L))
            }.take(MAX_ENTRIES)
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun write(entries: List<RecentApp>) {
        try {
            file.parentFile?.mkdirs()
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(JSONObject().put("desktopId", entry.desktopId).put("openedAt", entry.openedAt))
            }
            val temporary = File(file.parentFile, "${file.name}.tmp")
            temporary.writeText(array.toString())
            if (!temporary.renameTo(file)) {
                file.writeText(array.toString())
                temporary.delete()
            }
        } catch (_: Exception) {
            // A recent list is best-effort; never fail a launch for it.
        }
    }

    private companion object {
        const val MAX_ENTRIES = 8
    }
}
