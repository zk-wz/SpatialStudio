package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog

/**
 * Full-window transparent editor that hosts the Android IME for a Linux
 * window. A 1×1 dummy view is ignored by PICO/Android IME. Never logs
 * commit/preedit text.
 */
class LinuxImeView(
    context: Context,
    private val sink: LinuxImeSink,
) : View(context), LinuxImeTarget {
    @Volatile
    private var active = false
    @Volatile
    private var purpose = 0

    init {
        // Do not let Android auto-select this otherwise-transparent editor.
        // It becomes focusable only after the focused Wayland client enables
        // text-input-v3.
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
        setBackgroundColor(0)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!active) return null
        outAttrs.inputType = when (purpose) {
            8, 9 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            2, 3 -> InputType.TYPE_CLASS_NUMBER
            5 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            6 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        StructuredLog.event(
            LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
            fields = mapOf("ime" to "connection", "purpose" to purpose.toString()),
        )
        return LinuxInputConnection(this, sink)
    }

    override fun onImeEnable(purpose: Int, hint: Int) {
        this.purpose = purpose
        active = true
        isFocusable = true
        isFocusableInTouchMode = true
        offerIme()
    }

    override fun onImeDisable() {
        active = false
        hideIme()
        clearFocus()
        isFocusable = false
        isFocusableInTouchMode = false
    }

    /** Re-show after a tap only when the Wayland client requested text input. */
    fun offerImeIfActive() {
        if (active) offerIme()
    }

    /** User tap or window focus: show the system IME like a normal Android editor. */
    fun offerIme() {
        requestFocus()
        post {
            if (!hasFocus()) requestFocus()
            if (Build.VERSION.SDK_INT >= 30) {
                windowInsetsController?.show(WindowInsets.Type.ime())
            }
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.restartInput(this)
            val shownImm = imm.showSoftInput(this, 0)
            if (!shownImm) {
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE,
                    fields = mapOf("ime" to "show-failed"),
                )
            }
        }
    }

    fun hideIme() {
        if (Build.VERSION.SDK_INT >= 30) {
            windowInsetsController?.hide(WindowInsets.Type.ime())
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
    }
}

interface LinuxImeSink {
    fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int)
    fun imeCommit(text: String)
    fun imeDelete(before: Int, after: Int)
}

private class LinuxInputConnection(
    view: View,
    private val sink: LinuxImeSink,
) : BaseInputConnection(view, true) {
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        sink.imeCommit(text?.toString().orEmpty())
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val s = text?.toString().orEmpty()
        // Wayland text-input-v3 cursor offsets are UTF-8 bytes, while Kotlin
        // String.length is UTF-16 code units.
        val cursor = utf8ByteLength(s)
        sink.imePreedit(s, cursor, cursor)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        sink.imeDelete(beforeLength, afterLength)
        return true
    }

    override fun finishComposingText(): Boolean {
        sink.imePreedit("", 0, 0)
        return true
    }
}
