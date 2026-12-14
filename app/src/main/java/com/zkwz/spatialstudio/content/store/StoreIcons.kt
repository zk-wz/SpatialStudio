package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.R

internal fun bundledStoreIcon(desktopId: String?): Int? = when (desktopId) {
    "org.xfce.mousepad.desktop" -> R.drawable.store_mousepad
    "chromium.desktop" -> R.drawable.store_chromium
    "firefox.desktop" -> R.drawable.store_firefox
    "thunar.desktop" -> R.drawable.store_thunar
    "gimp.desktop" -> R.drawable.store_gimp
    "mpv.desktop" -> R.drawable.store_mpv
    "imv.desktop" -> R.drawable.store_image
    "libreoffice-writer.desktop" -> R.drawable.store_libreoffice_writer
    "libreoffice-calc.desktop" -> R.drawable.store_libreoffice_calc
    "libreoffice-impress.desktop" -> R.drawable.store_libreoffice_impress
    "qq.desktop" -> R.drawable.store_qq
    "com.microsoft.VSCode.desktop" -> R.drawable.store_vscode
    "com.moonlight_stream.Moonlight.desktop" -> R.drawable.store_moonlight
    "org.remmina.Remmina.desktop" -> R.drawable.store_remmina
    "postman.desktop" -> R.drawable.store_postman
    "obsidian.desktop" -> R.drawable.store_obsidian
    "vesktop.desktop" -> R.drawable.store_vesktop
    "slacky.desktop" -> R.drawable.store_slacky
    "wechat.desktop" -> R.drawable.store_wechat
    "chatgpt.desktop" -> R.drawable.store_codex
    "deepseek-harness.desktop" -> R.drawable.store_deepseek_harness
    "tabby.desktop" -> R.drawable.store_tabby
    "org.gnome.Evince.desktop" -> R.drawable.store_evince
    "org.kde.okular.desktop" -> R.drawable.store_okular
    "org.gnome.Papers.desktop" -> R.drawable.store_papers
    "zotero.desktop" -> R.drawable.store_zotero
    "spatialstudio-pvz-fusion.desktop" -> R.drawable.store_pvz_fusion
    "osu-arm64-trial.desktop" -> R.drawable.store_osu
    "spatialstudio-player.desktop" -> R.drawable.store_spatialstudio_player
    "spatialstudio-files.desktop" -> R.drawable.store_spatialstudio_files
    "spatialstudio-translation.desktop" -> R.drawable.store_spatialstudio_translation
    "spatialdesktop-terminal.desktop" -> R.drawable.store_foot
    else -> null
}
