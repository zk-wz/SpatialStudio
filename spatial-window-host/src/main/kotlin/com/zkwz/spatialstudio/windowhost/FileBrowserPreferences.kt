package com.zkwz.spatialstudio.windowhost

/** Shared, persisted browser choices; application settings own storage and publication. */
data class FileBrowserPreferences(val showHidden: Boolean = false, val quickAccess: List<String> = emptyList()) {
    companion object {
        const val MAX_QUICK_ACCESS = 64
        fun validPath(value: String): Boolean = value.startsWith('/') && value.length <= 4096 &&
            value.none { it.isISOControl() } && java.io.File(value).toPath().normalize().toString() == value
        fun paths(values: List<String>): List<String> = values.filter(::validPath).distinct().take(MAX_QUICK_ACCESS)
    }
}

/** Only a stable installed desktop identity crosses the UI boundary, never an executable command. */
data class FileOpenApplication(val desktopId: String, val name: String, val icon: android.graphics.Bitmap? = null, val iconIsFallback: Boolean = false, val isDefault: Boolean = false)
