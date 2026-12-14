package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** Keep the chosen hue at zero saturation, and both hue and saturation at zero value. */
internal data class DiscHsv(val hue: Float, val saturation: Float, val value: Float, val alpha: Int = 255) {
    val argb: Int = run {
        // Sample the three HSV ramps a third of a turn apart.
        fun channel(offset: Int): Int {
            val k = (hue / 60f + offset) % 6f
            return (255f * (value - value * saturation * minOf(k, 4f - k, 1f).coerceAtLeast(0f))).roundToInt()
        }
        (alpha shl 24) or (channel(5) shl 16) or (channel(3) shl 8) or channel(1)
    }

    companion object {
        fun fromArgb(argb: Int): DiscHsv {
            val r = (argb ushr 16) and 255
            val g = (argb ushr 8) and 255
            val b = argb and 255
            val max = maxOf(r, g, b)
            val chroma = (max - minOf(r, g, b)).toFloat()
            val sector = when {
                chroma == 0f -> 0f
                max == r -> (g - b) / chroma
                max == g -> (b - r) / chroma + 2f
                else -> (r - g) / chroma + 4f
            }
            return DiscHsv((if (sector < 0f) sector + 6f else sector) * 60f,
                if (max == 0) 0f else chroma / max, max / 255f, argb ushr 24)
        }
    }
}

private val defaultStart = DiscHsv.fromArgb(0xFF11DDE8.toInt())
private val defaultEnd = DiscHsv.fromArgb(0xFF9840FF.toInt())

internal data class AudioDiscStyle(
    val startHsv: DiscHsv = defaultStart,
    val endHsv: DiscHsv = defaultEnd,
    val amplitude: Float = 1.2f,
    val rings: Int = 12,
    val segments: Int = 32,
) {
    val startColor: Int get() = startHsv.argb
    val endColor: Int get() = endHsv.argb
}

private fun SharedPreferences.readStop(key: String, default: DiscHsv): DiscHsv {
    if (contains("$key-hue")) return DiscHsv(getFloat("$key-hue", default.hue),
        getFloat("$key-saturation", default.saturation), getFloat("$key-value", default.value), getInt("$key-alpha", default.alpha))
    return if (contains("$key-color")) DiscHsv.fromArgb(getInt("$key-color", default.argb)) else default
}

private fun SharedPreferences.Editor.writeStop(key: String, stop: DiscHsv) {
    putFloat("$key-hue", stop.hue).putFloat("$key-saturation", stop.saturation)
        .putFloat("$key-value", stop.value).putInt("$key-alpha", stop.alpha).remove("$key-color")
}

/** One appearance for all discs; opening a settings card is local to its window. */
internal class AudioDiscSettings(context: Context) {
    private val preferences = context.getSharedPreferences("audio-disc", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(AudioDiscStyle().let { defaults ->
        AudioDiscStyle(
            preferences.readStop("start", defaults.startHsv), preferences.readStop("end", defaults.endHsv),
            preferences.getFloat("amplitude", defaults.amplitude), preferences.getInt("rings", defaults.rings),
            preferences.getInt("segments", defaults.segments),
        )
    })
    val state = current.asStateFlow()

    fun update(value: AudioDiscStyle) {
        val previous = current.value
        if (previous == value) return
        current.value = value
        val edit = preferences.edit()
        if (value.startHsv != previous.startHsv) edit.writeStop("start", value.startHsv)
        if (value.endHsv != previous.endHsv) edit.writeStop("end", value.endHsv)
        edit.putFloat("amplitude", value.amplitude).putInt("rings", value.rings).putInt("segments", value.segments).apply()
    }
}
