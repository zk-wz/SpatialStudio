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
        val storedDistance = number("distanceM", defaults.distanceM, DesktopPreferences.DISTANCE_RANGE)
        // Apply the user's new 9 m trial baseline once; subsequent explicit distances remain intact.
        // Loading stays read-only. The next ordinary settings save persists the migration marker.
        val distance = if (source.optBoolean("centralDistanceDefaultApplied", false)) storedDistance else defaults.distanceM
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
        val storedBend = (source.opt("verticalBendDegrees") as? Number)?.toFloat() ?: defaults.verticalBendDegrees
        // Apply the user's chosen 10-degree baseline once; later explicit edits stay intact.
        val bend = (if (source.optBoolean("verticalBendDefaultApplied", false)) storedBend else defaults.verticalBendDegrees)
            .coerceIn(DesktopPreferences.VERTICAL_BEND_RANGE)
        val canopyDistance = number("canopyDistanceM", defaults.canopyDistanceM, DesktopPreferences.CANOPY_DISTANCE_RANGE)
        val canopyBend = ((source.opt("canopyVerticalBendDegrees") as? Number)?.toFloat()
            ?: defaults.canopyVerticalBendDegrees).coerceIn(DesktopPreferences.CANOPY_VERTICAL_BEND_RANGE)
        val snapFreeWindows = if (source.has("snapFreeWindows")) source.opt("snapFreeWindows") == true
            else defaults.snapFreeWindows
        return resolve(DesktopPreferences(distanceM = distance, reducedMotion = reduced, shortcuts = shortcuts,
            verticalBendDegrees = bend, canopyVerticalBendDegrees = canopyBend, canopyDistanceM = canopyDistance,
            snapFreeWindows = snapFreeWindows), reserved, issue)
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
        return result.put("distanceM", value.distanceM).put("centralDistanceDefaultApplied", true)
            .put("reducedMotion", value.reducedMotion).put("shortcuts", bindings)
            .put("verticalBendDegrees", value.verticalBendDegrees).put("verticalBendDefaultApplied", true)
            .put("canopyVerticalBendDegrees", value.canopyVerticalBendDegrees)
            .put("canopyDistanceM", value.canopyDistanceM)
            .put("snapFreeWindows", value.snapFreeWindows)
    }
}
