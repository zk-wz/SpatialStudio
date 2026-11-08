package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.windowhost.DesktopAction
import com.zkwz.spatialstudio.windowhost.DesktopPreferences
import com.zkwz.spatialstudio.windowhost.KeyboardShortcut
import org.json.JSONObject

/** Pure schema-1 subdocument codec. Unknown properties survive every write. */
internal object DesktopPreferencesCodec {
    data class Decoded(val value: DesktopPreferences, val issue: String?)

    fun decode(document: JSONObject, reserved: Collection<String?>): Decoded {
        if (!document.has("shell.desktop")) return resolve(DesktopPreferences(), reserved, null)
        val source = document.opt("shell.desktop") as? JSONObject
            ?: return resolve(DesktopPreferences(), reserved, "field_fallback")
        val defaults = DesktopPreferences()
        var issue: String? = null
        fun number(name: String, fallback: Float, range: ClosedFloatingPointRange<Float>): Float {
            if (!source.has(name)) return fallback
            val value = (source.opt(name) as? Number)?.toFloat()
            if (value != null && value.isFinite() && value in range) return value
            issue = "field_fallback"
            return fallback
        }
        val distance = number("distanceM", defaults.distanceM, .9f..3.5f)
        val horizontal = number("horizontalCurvature", defaults.horizontalCurvature, 0f..1f)
        val vertical = number("verticalCurvature", defaults.verticalCurvature, 0f..1f)
        val reduced = if (!source.has("reducedMotion")) defaults.reducedMotion else
            (source.opt("reducedMotion") as? Boolean) ?: defaults.reducedMotion.also { issue = "field_fallback" }
        val rawBindings = source.opt("shortcuts")
        if (source.has("shortcuts") && rawBindings !is JSONObject) issue = "field_fallback"
        val bindings = rawBindings as? JSONObject
        val shortcuts = DesktopAction.entries.associateWith { action ->
            val raw = bindings?.opt(action.name)
            when {
                bindings == null || !bindings.has(action.name) -> defaults.shortcuts[action]
                raw == JSONObject.NULL || raw == "" -> null
                raw is String && KeyboardShortcut.parse(raw) != null -> raw
                else -> defaults.shortcuts[action].also { issue = "field_fallback" }
            }
        }
        return resolve(DesktopPreferences(distance, horizontal, vertical, reduced, shortcuts), reserved, issue)
    }

    fun resolve(value: DesktopPreferences, reserved: Collection<String?>, issue: String? = null): Decoded {
        val used = reserved.filterNotNull().toMutableSet()
        val conflicts = DesktopAction.entries.filter { action -> value.shortcuts[action]?.let { !used.add(it) } == true }.toSet()
        return Decoded(value.copy(conflictedShortcuts = conflicts), if (conflicts.isNotEmpty()) "desktop_shortcut_conflict" else issue)
    }

    fun encode(value: DesktopPreferences, previous: JSONObject): JSONObject {
        val result = (previous.opt("shell.desktop") as? JSONObject)?.let { JSONObject(it.toString()) } ?: JSONObject()
        val bindings = (result.opt("shortcuts") as? JSONObject)?.let { JSONObject(it.toString()) } ?: JSONObject()
        for (action in DesktopAction.entries) bindings.put(action.name, value.shortcuts[action] ?: JSONObject.NULL)
        return result.put("distanceM", value.distanceM).put("horizontalCurvature", value.horizontalCurvature)
            .put("verticalCurvature", value.verticalCurvature).put("reducedMotion", value.reducedMotion).put("shortcuts", bindings)
    }
}
