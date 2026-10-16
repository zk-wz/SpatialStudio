package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.StoreAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

enum class ManagementTab(val labelResource: Int) {
    HOME(com.zkwz.spatialstudio.R.string.management_home),
    APPS(com.zkwz.spatialstudio.R.string.management_apps),
    WINDOWS(com.zkwz.spatialstudio.R.string.management_windows),
    UPDATES(com.zkwz.spatialstudio.R.string.management_updates),
    ADVANCED(com.zkwz.spatialstudio.R.string.management_advanced),
    SETTINGS(com.zkwz.spatialstudio.R.string.management_settings)
}

data class ManagementRoute(val tab: ManagementTab = ManagementTab.HOME, val detailDesktopId: String? = null) {
    init { require(detailDesktopId == null || (tab == ManagementTab.APPS && detailDesktopId.isNotBlank())) }
    fun select(tab: ManagementTab) = ManagementRoute(tab)
    fun showDetail(id: String) = if (tab == ManagementTab.APPS && id.isNotBlank()) copy(detailDesktopId = id) else this
    fun back() = copy(detailDesktopId = null)
    fun save() = listOf("3", tab.name, detailDesktopId.orEmpty())
    companion object {
        fun restore(saved: Any?): ManagementRoute {
            val fields = saved as? List<*> ?: return ManagementRoute()
            if (fields.size != 3 || fields[0] != "3") return ManagementRoute()
            val tab = ManagementTab.entries.firstOrNull { it.name == fields[1] } ?: return ManagementRoute()
            val id = fields[2] as? String ?: return ManagementRoute()
            if (id.isNotEmpty() && (tab != ManagementTab.APPS || id.isBlank())) return ManagementRoute()
            return ManagementRoute(tab, id.takeIf(String::isNotEmpty))
        }
    }
}

/** Keep application information visible during/offline after an uninstall without retaining executable actions. */
fun resolveManagementDetail(desktopId: String?, library: List<StoreItemSnapshot>, previous: StoreItemSnapshot?): StoreItemSnapshot? {
    if (desktopId == null) return null
    library.firstOrNull { it.desktopId == desktopId }?.let { return it }
    return previous?.takeIf { it.desktopId == desktopId }?.copy(
        installed = false, launchable = false, installable = false, action = StoreAction.NONE,
        disabledReason = "unavailable", availabilityReason = "应用目录暂不可用",
    )
}

class ManagementNavigator(initial: ManagementRoute = ManagementRoute()) {
    var route by mutableStateOf(initial)
        private set
    fun select(tab: ManagementTab) { route = route.select(tab) }
    fun showDetail(id: String) { route = route.showDetail(id) }
    fun back() { route = route.back() }
}

private val NavigatorSaver = Saver<ManagementNavigator, Any>(
    save = { it.route.save() }, restore = { ManagementNavigator(ManagementRoute.restore(it)) },
)

@Composable
fun rememberManagementNavigator(): ManagementNavigator = rememberSaveable(saver = NavigatorSaver) { ManagementNavigator() }
