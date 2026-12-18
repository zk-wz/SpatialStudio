package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.catalog.BackendPolicy
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreCatalogSnapshot
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreLibrary
import com.zkwz.spatialstudio.catalog.StoreSource
import com.zkwz.spatialstudio.content.onboarding.RecentApp
import com.zkwz.spatialstudio.content.onboarding.RecentFile
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WindowState
import com.zkwz.spatialstudio.windowhost.displayLabel
import kotlin.random.Random

internal sealed interface HomeWorkItem {
    data class Window(val id: WindowId, val name: String, val app: StoreItemSnapshot?) : HomeWorkItem
    data class App(val entry: StoreItemSnapshot) : HomeWorkItem
    data class File(val entry: RecentFile) : HomeWorkItem
}

internal data class HomeWork(val items: List<HomeWorkItem>, val continuing: Boolean)

private const val MIN_CONTINUING_HISTORY = 4

/** One catalog snapshot and saved seed per management window, including across tab changes. */
internal class HomeWorkCatalog(private val store: StoreCatalogSnapshot, recommendationSeed: Int) {
    val files by lazy { builtin(BackendPolicy.HOST_FILES) }
    private val installedByDesktop by lazy { store.installed.associateBy { it.desktopId } }
    private val recommendations by lazy {
        val entries = StoreLibrary.items(store).filter {
            it.source == StoreSource.DOWNLOAD &&
                it.action == (if (it.installed) StoreAction.OPEN else StoreAction.INSTALL)
        }.sortedBy { it.desktopId }.shuffled(Random(recommendationSeed))
        HomeWork(entries.map { HomeWorkItem.App(it) }, continuing = false)
    }

    private fun builtin(backend: BackendPolicy) =
        store.installed.firstOrNull { it.source == StoreSource.BUILTIN && it.backend == backend }

    fun history(recentApps: List<RecentApp>, recentFiles: List<RecentFile>): HomeWork {
        if (recentApps.size + recentFiles.size < MIN_CONTINUING_HISTORY) return recommendations
        val apps = recentApps.mapNotNull { recent ->
            installedByDesktop[recent.desktopId]?.takeIf { it.action == StoreAction.OPEN }?.let {
                recent.openedAt to HomeWorkItem.App(it)
            }
        }
        if (apps.size + recentFiles.size < MIN_CONTINUING_HISTORY) return recommendations
        val history = apps + recentFiles.map { it.openedAt to HomeWorkItem.File(it) }
        return HomeWork(history.sortedByDescending { it.first }.map { it.second }, continuing = true)
    }

    fun withWindows(history: HomeWork, windows: List<WindowRecord>): HomeWork {
        if (windows.isEmpty()) return history
        val items = buildList<HomeWorkItem>(windows.size + history.items.size) {
            val represented = HashSet<String>()
            for (record in windows.asReversed()) {
                if (record.state != WindowState.OPEN) continue
                val app = when (record.contentSource) {
                    WindowContentSource.HOST_FILES -> files
                    WindowContentSource.HOST_TRANSLATION -> builtin(BackendPolicy.HOST_TRANSLATION)
                    WindowContentSource.HOST_MEDIA -> builtin(BackendPolicy.HOST_MEDIA)
                    WindowContentSource.LINUX -> record.appId?.let { id ->
                        installedByDesktop[id] ?: store.installed.firstOrNull { it.appId == id }
                    }
                    else -> continue
                }
                if (app != null) represented.add(app.desktopId)
                add(HomeWorkItem.Window(record.windowId, record.title?.takeIf(String::isNotBlank) ?: app?.name ?: record.displayLabel(), app))
            }
            history.items.filterNotTo(this) { it is HomeWorkItem.App && it.entry.desktopId in represented }
        }
        return HomeWork(items, continuing = true)
    }
}

internal inline fun <T> forEachFittingHomeCard(
    count: Int,
    rowWidth: Int,
    gap: Int,
    measure: (Int) -> T,
    widthOf: (T) -> Int,
    include: (T) -> Unit,
) {
    var remaining = rowWidth
    for (index in 0 until count) {
        if (remaining <= 0) break
        val card = measure(index)
        val width = widthOf(card)
        if (width > remaining) break
        include(card)
        remaining -= width + gap
    }
}
