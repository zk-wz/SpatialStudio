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

internal fun selectHomeWork(
    store: StoreCatalogSnapshot,
    windows: Collection<WindowRecord>,
    recentApps: List<RecentApp>,
    recentFiles: List<RecentFile>,
    recommendationSeed: Int,
): HomeWork {
    val installedByDesktop = store.installed.associateBy { it.desktopId }
    val appHistory = recentApps.mapNotNull { recent ->
        installedByDesktop[recent.desktopId]?.takeIf { it.action == StoreAction.OPEN }?.let {
            recent.openedAt to HomeWorkItem.App(it)
        }
    }
    if (appHistory.size + recentFiles.size < MIN_CONTINUING_HISTORY) {
        val recommendations = StoreLibrary.items(store).filter {
            it.source == StoreSource.DOWNLOAD &&
                it.action == (if (it.installed) StoreAction.OPEN else StoreAction.INSTALL)
        }.sortedBy { it.desktopId }.shuffled(Random(recommendationSeed))
        return HomeWork(recommendations.map { HomeWorkItem.App(it) }, continuing = false)
    }
    val active = windows.filter {
        it.state == WindowState.OPEN && when (it.contentSource) {
            WindowContentSource.LINUX, WindowContentSource.HOST_FILES, WindowContentSource.HOST_MEDIA, WindowContentSource.HOST_TRANSLATION -> true
            else -> false
        }
    }
    val items = buildList<HomeWorkItem>(active.size + appHistory.size + recentFiles.size) {
        val represented = HashSet<String>()
        for (record in active.asReversed()) {
            val app = when (record.contentSource) {
                WindowContentSource.HOST_FILES -> store.installed.firstOrNull { it.backend == BackendPolicy.HOST_FILES && it.source == StoreSource.BUILTIN }
                WindowContentSource.HOST_TRANSLATION -> store.installed.firstOrNull { it.backend == BackendPolicy.HOST_TRANSLATION && it.source == StoreSource.BUILTIN }
                WindowContentSource.HOST_MEDIA -> store.installed.firstOrNull { it.backend == BackendPolicy.HOST_MEDIA && it.source == StoreSource.BUILTIN }
                else -> record.appId?.let { id -> installedByDesktop[id] ?: store.installed.firstOrNull { it.appId == id } }
            }
            if (app != null) represented.add(app.desktopId)
            add(HomeWorkItem.Window(record.windowId, record.title?.takeIf(String::isNotBlank) ?: app?.name ?: record.displayLabel(), app))
        }
        val history = appHistory.filterNot { (_, item) -> item.entry.desktopId in represented } +
            recentFiles.map { it.openedAt to HomeWorkItem.File(it) }
        history.sortedByDescending { it.first }.forEach { add(it.second) }
    }
    return HomeWork(items, continuing = true)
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
