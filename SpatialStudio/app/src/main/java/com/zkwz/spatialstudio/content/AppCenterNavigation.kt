package com.zkwz.spatialstudio.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

// Keep the original enum identity for saved state from earlier app versions.
enum class StorePage { DISCOVER, INSTALLED, RUNNING, UPDATES, MEDIA, SETTINGS }

data class AppCenterRoute(
    val contentPage: StorePage = StorePage.DISCOVER,
    val detailId: String? = null,
    val settingsOpen: Boolean = false,
) {
    init {
        require(contentPage != StorePage.SETTINGS)
        require(detailId == null || (detailId.isNotBlank() && contentPage in DETAIL_PAGES))
    }

    val page: StorePage get() = if (settingsOpen) StorePage.SETTINGS else contentPage

    fun select(page: StorePage): AppCenterRoute =
        if (page == StorePage.SETTINGS) copy(settingsOpen = true) else AppCenterRoute(page)

    fun showDetail(id: String): AppCenterRoute =
        if (!settingsOpen && contentPage in DETAIL_PAGES && id.isNotBlank()) copy(detailId = id) else this

    fun back(): AppCenterRoute = if (settingsOpen) copy(settingsOpen = false) else copy(detailId = null)

    fun save(): List<String> = listOf("1", contentPage.name, detailId.orEmpty(), if (settingsOpen) "1" else "0")

    companion object {
        private val DETAIL_PAGES = setOf(StorePage.DISCOVER, StorePage.INSTALLED)

        fun restore(saved: Any?): AppCenterRoute {
            if (saved is StorePage) return AppCenterRoute().select(saved)
            val fields = saved as? List<*> ?: return AppCenterRoute()
            if (fields.size != 4 || fields[0] != "1") return AppCenterRoute()
            val page = StorePage.entries.firstOrNull { it.name == fields[1] && it != StorePage.SETTINGS }
                ?: return AppCenterRoute()
            val id = fields[2] as? String ?: return AppCenterRoute()
            if (id.isNotEmpty() && (id.isBlank() || page !in DETAIL_PAGES)) return AppCenterRoute()
            val settings = when (fields[3]) { "1" -> true; "0" -> false; else -> return AppCenterRoute() }
            return AppCenterRoute(page, id.takeIf { it.isNotEmpty() }, settings)
        }
    }
}

/** One composition-owned navigator can be shared by App Center and its enclosing UI. */
class AppCenterNavigator(initial: AppCenterRoute = AppCenterRoute()) {
    var route by mutableStateOf(initial)
        private set

    fun select(page: StorePage) { route = route.select(page) }
    fun openSettings() = select(StorePage.SETTINGS)
    fun showDetail(id: String) { route = route.showDetail(id) }
    fun back() { route = route.back() }
}

private val NavigatorSaver = Saver<AppCenterNavigator, Any>(
    save = { it.route.save() },
    restore = { AppCenterNavigator(AppCenterRoute.restore(it)) },
)

@Composable
fun rememberAppCenterNavigator(initialPage: StorePage = StorePage.DISCOVER): AppCenterNavigator = rememberSaveable(saver = NavigatorSaver) {
    AppCenterNavigator(AppCenterRoute(initialPage))
}
