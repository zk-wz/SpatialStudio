package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.R

internal fun bundledStoreIcon(desktopId: String?): Int? = when (desktopId) {
    "spatialstudio-player.desktop" -> R.drawable.store_spatialstudio_player
    "spatialstudio-files.desktop" -> R.drawable.store_spatialstudio_files
    "spatialstudio-translation.desktop" -> R.drawable.store_spatialstudio_translation
    "spatialdesktop-terminal.desktop" -> R.drawable.store_foot
    else -> null
}
