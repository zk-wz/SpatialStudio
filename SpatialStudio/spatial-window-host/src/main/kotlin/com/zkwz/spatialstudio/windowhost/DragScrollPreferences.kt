package com.zkwz.spatialstudio.windowhost

/** App-owned defaults. Runtime mode belongs to each window; only explicit choices are remembered. */
data class DragScrollPreferences(
    val provided: Boolean = true,
    val defaultEnabled: Boolean = false,
    val rememberApplications: Boolean = false,
    val applicationModes: Map<String, Boolean> = emptyMap(),
) {
    fun initialMode(appId: String?): Boolean = provided &&
        (if (rememberApplications && validAppId(appId)) applicationModes[appId] ?: defaultEnabled else defaultEnabled)

    companion object {
        const val MAX_APPLICATIONS = 128
        fun validAppId(appId: String?): Boolean = appId != null && appId.length in 1..256 &&
            appId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+\\-]*"))
    }
}

/** Bounds of the compact companion subwindow and its collapsed edge handle, in dp. */
internal data class SidePanelGeometry(val width: Int, val height: Int, val handleWidth: Int, val handleHeight: Int) {
    val handleTop: Int get() = (height - handleHeight) / 2

}

internal fun sidePanelGeometry(buttonCount: Int): SidePanelGeometry {
    require(buttonCount in 1..4)
    return SidePanelGeometry(64, 16 + buttonCount * 48 + (buttonCount - 1) * 8, 24, 40)
}
