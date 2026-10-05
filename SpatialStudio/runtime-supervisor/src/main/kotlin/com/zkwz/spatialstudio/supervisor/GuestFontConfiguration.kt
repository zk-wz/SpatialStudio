package com.zkwz.spatialstudio.supervisor

/** Stable persisted names; the preference now scales the whole Linux interface. */
enum class GuestFontSize(val label: String, val percent: Int) {
    SMALL("小", 100),
    MEDIUM("中", 125),
    LARGE("大", 150),
}

/** Descendants inherit the snapshot; the compositor consumes it from the verified peer. */
class GuestFontConfiguration {
    fun environment(size: GuestFontSize): Map<String, String> =
        mapOf("SPATIAL_UI_SCALE_PERCENT" to size.percent.toString())
}
