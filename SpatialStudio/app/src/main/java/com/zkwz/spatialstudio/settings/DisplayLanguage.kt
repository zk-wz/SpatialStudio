package com.zkwz.spatialstudio.settings

import java.util.Locale

/** null preference means follow the system; Chinese script/region variants share Chinese UI. */
enum class DisplayLanguage(val tag: String) {
    CHINESE("zh"), ENGLISH("en");

    companion object {
        fun forSystem(locale: Locale): DisplayLanguage =
            if (locale.language == "zh") CHINESE else ENGLISH
    }
}
