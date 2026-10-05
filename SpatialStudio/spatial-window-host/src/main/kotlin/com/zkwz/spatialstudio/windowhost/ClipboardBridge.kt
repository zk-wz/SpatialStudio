package com.zkwz.spatialstudio.windowhost

import android.content.ClipData

/** Inline text only: never dereference clipboard URIs or log clipboard bodies. */
object ClipboardBridge {
    const val ORIGIN_EXTRA = "com.zkwz.spatialstudio.clip.origin"
    const val MAX_TEXT_BYTES = 64 * 1024

    fun textForGuest(clip: ClipData?): String? {
        if (clip == null || clip.itemCount == 0) return null
        if (clip.description.extras?.getBoolean(ORIGIN_EXTRA, false) == true) return null
        // coerceToText may stream an entire file from a provider on the UI thread.
        // getText reads only the inline CharSequence; URI/Intent-only items are not text.
        return boundedText(clip.getItemAt(0).text)
    }

    fun boundedText(text: CharSequence?): String? {
        if (text == null || text.isEmpty() || text.length > MAX_TEXT_BYTES) return null
        val value = text.toString()
        return value.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES }
    }
}
