package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import com.zkwz.spatialstudio.windowhost.LinuxImeSink
import com.zkwz.spatialstudio.windowhost.LinuxImeView
import org.json.JSONArray
import org.json.JSONObject

/** Runs the actual Android Editable implementation. Only check names/booleans leave memory. */
internal object DebugImeConnectionTest {
    fun run(context: Context): JSONObject {
        val checks = linkedMapOf<String, Boolean>()
        var commits = 0
        var preedits = 0
        var cursor = -1
        var lastLength = 0
        val editor = LinuxImeView(context, object : LinuxImeSink {
            override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {
                preedits++; cursor = cursorBegin; lastLength = text.length
            }
            override fun imeCommit(text: String) { commits++; lastLength = text.length }
            override fun imeDelete(before: Int, after: Int) {}
        })
        editor.onImeEnable(0, 0)
        val info = EditorInfo()
        val connection = checkNotNull(editor.onCreateInputConnection(info))
        val base = connection as BaseInputConnection
        val editable = checkNotNull(base.editable)
        checks["initial_selection"] = info.initialSelStart == 0 && info.initialSelEnd == 0
        connection.setComposingText("a中😀b", 1)
        checks["editable_composition"] = editable.length == 5 && BaseInputConnection.getComposingSpanStart(editable) == 0
        checks["utf8_cursor"] = cursor == 9
        connection.setSelection(2, 2)
        checks["selection_feedback"] = Selection.getSelectionStart(editable) == 2 && cursor == 4
        editor.setSoftKeyboardOnClick(false)
        editor.offerImeIfActive()
        checks["hide_shortcut_preserves_editor"] = editor.onCheckIsTextEditor()
        checks["hide_shortcut_preserves_composition"] = editable.length == 5 &&
            BaseInputConnection.getComposingSpanStart(editable) == 0 && Selection.getSelectionStart(editable) == 2
        editor.setSoftKeyboardOnClick(true)
        checks["toggle_shortcut_keeps_connection"] = connection.setSelection(2, 2) && editable.length == 5
        val extracted = connection.getExtractedText(ExtractedTextRequest().apply { token = 7 }, InputConnection.GET_EXTRACTED_TEXT_MONITOR)
        checks["extracted_selection"] = extracted?.let { it.selectionStart == 2 && it.selectionEnd == 2 } == true
        connection.setComposingText("nihao", -1)
        checks["new_cursor_position"] = Selection.getSelectionStart(editable) == 0 && cursor == 0
        connection.commitText("你好", 1)
        checks["single_commit_and_clear"] = commits == 1 && editable.isEmpty() && lastLength == 2
        connection.setComposingText("test", 1)
        connection.finishComposingText()
        checks["finish_preserves_composition"] = commits == 2 && editable.isEmpty()
        connection.beginBatchEdit()
        connection.setComposingText("batch", 1)
        checks["batch_state"] = editable.length == 5
        connection.endBatchEdit()
        val fresh = checkNotNull(editor.onCreateInputConnection(EditorInfo()))
        fresh.setComposingText("fresh", 1)
        val before = preedits
        connection.closeConnection()
        checks["old_close_keeps_new_composition"] = preedits == before && lastLength == 5 && commits == 2
        checks["old_write_rejected"] = !connection.commitText("stale", 1) && commits == 2
        checks["old_key_rejected"] = !connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A))
        checks["unsupported_document_recomposition_rejected"] = !fresh.setComposingRegion(0, 100)
        editor.onImeDisable()
        checks["disabled_write_rejected"] = !fresh.setComposingText("stale", 1)
        editor.onImeEnable(8, 0)
        editor.setSoftKeyboardOnClick(false)
        val passwordInfo = EditorInfo()
        val passwordConnection = checkNotNull(editor.onCreateInputConnection(passwordInfo))
        checks["password_no_learning"] = passwordInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        checks["large_commit_not_cached"] = passwordConnection.commitText("x".repeat(8192), 1) &&
            lastLength == 8192 && checkNotNull((passwordConnection as BaseInputConnection).editable).isEmpty()
        editor.onImeDisable()
        return JSONObject().put("result", if (checks.values.all { it }) "ok" else "failed")
            .put("checks", JSONArray(checks.map { (name, passed) -> JSONObject().put("name", name).put("passed", passed) }))
    }
}
