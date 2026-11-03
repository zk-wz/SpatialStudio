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
        val pcEvents = mutableListOf<Pair<Int, Boolean>>()
        val pcEditor = LinuxImeView(context, object : LinuxImeSink {
            override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {}
            override fun imeCommit(text: String) {}
            override fun imeDelete(before: Int, after: Int) {}
            override fun imeKey(scanCode: Int, pressed: Boolean): Boolean { pcEvents.add(scanCode to pressed); return true }
        })
        pcEditor.setKeyboardMode(com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.FULL)
        val noText = checkNotNull(pcEditor.onCreateInputConnection(EditorInfo()))
        checks["pc_no_input_is_unverified"] = !pcEditor.pcKeyPairVerified
        checks["pc_without_text_focus"] = pcEditor.onCheckIsTextEditor() &&
            noText.performPrivateCommand("keyCodeCommand", android.os.Bundle().apply { putInt("keyCode", 112); putInt("keyEvent", 0) })
        checks["pc_down_alone_is_unverified"] = !pcEditor.pcKeyPairVerified
        pcEditor.onImeEnable(0, 0)
        pcEditor.onImeDisable()
        checks["pc_text_disable_keeps_raw_connection"] = noText.performPrivateCommand("keyCodeCommand",
            android.os.Bundle().apply { putInt("keyCode", 112); putInt("keyEvent", 1) })
        checks["pc_pair_delivery_verified"] = pcEditor.pcKeyPairVerified
        pcEvents.clear()
        pcEditor.onImeEnable(0, 0)
        val pcInfo = EditorInfo()
        val pc = checkNotNull(pcEditor.onCreateInputConnection(pcInfo))
        fun command(target: InputConnection, code: Int, event: Int, action: String = "keyCodeCommand"): Boolean =
            target.performPrivateCommand(action, android.os.Bundle().apply { putInt("keyCode", code); putInt("keyEvent", event) })
        checks["pc_editor_contract"] = pcInfo.inputType == 26 && pcInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        checks["pc_ctrl_f1_chord"] = command(pc, 17, 0) && command(pc, 112, 0) && command(pc, 112, 1) && command(pc, 17, 1) &&
            pcEvents == listOf(29 to true, 59 to true, 59 to false, 29 to false)
        val beforeMalformed = pcEvents.size
        checks["pc_malformed_rejected"] = !command(pc, 112, 2) && !command(pc, 99999, 0) && !command(pc, 112, 0, "unknown") &&
            !pc.performPrivateCommand("keyCodeCommand", android.os.Bundle().apply { putString("keyCode", "112"); putInt("keyEvent", 0) }) && pcEvents.size == beforeMalformed
        command(pc, 17, 0); command(pc, 17, 0)
        checks["pc_duplicate_press_suppressed"] = pcEvents.size == beforeMalformed + 1
        val replacement = checkNotNull(pcEditor.onCreateInputConnection(EditorInfo()))
        checks["pc_new_connection_is_unverified"] = !pcEditor.pcKeyPairVerified
        checks["pc_replacement_releases_modifier"] = pcEvents.last() == (29 to false)
        command(replacement, 17, 0)
        val beforeOld = pcEvents.size
        pc.closeConnection()
        checks["pc_stale_connection_isolated"] = !command(pc, 112, 0) && !command(pc, 17, 1) && pcEvents.size == beforeOld
        pcEditor.onWindowFocusChanged(false)
        checks["pc_focus_loss_releases_and_rejects_late"] = pcEvents.last() == (29 to false) && !command(replacement, 112, 0)
        val focused = checkNotNull(pcEditor.onCreateInputConnection(EditorInfo()))
        command(focused, 17, 0)
        pcEditor.setKeyboardMode(com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.STANDARD)
        checks["pc_mode_switch_releases_and_rejects_old"] = pcEvents.last() == (29 to false) && !command(focused, 112, 0)
        val normalInfo = EditorInfo()
        val normal = checkNotNull(pcEditor.onCreateInputConnection(normalInfo))
        checks["pc_normal_mode_rejects_protocol"] = normalInfo.inputType != 26 && !command(normal, 112, 0)
        pcEditor.onImeDisable()
        checks["pc_disabled_connection_rejected"] = !command(normal, 112, 0)
        pcEditor.setKeyboardMode(com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.FULL)
        val detached = checkNotNull(pcEditor.onCreateInputConnection(EditorInfo()))
        command(detached, 17, 0)
        pcEditor.disposeEditor()
        checks["pc_dispose_releases_and_rejects"] = pcEvents.last() == (29 to false) && !command(detached, 112, 0) &&
            !pcEditor.onCheckIsTextEditor() && pcEditor.onCreateInputConnection(EditorInfo()) == null
        var acceptDelivery = false
        val failing = LinuxImeView(context, object : LinuxImeSink {
            override fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int) {}
            override fun imeCommit(text: String) {}
            override fun imeDelete(before: Int, after: Int) {}
            override fun imeKey(scanCode: Int, pressed: Boolean) = acceptDelivery
        })
        failing.setKeyboardMode(com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.FULL)
        val failingConnection = checkNotNull(failing.onCreateInputConnection(EditorInfo()))
        checks["pc_failed_down_is_unverified"] = !command(failingConnection, 112, 0) && !failing.pcKeyPairVerified
        acceptDelivery = true
        checks["pc_unpaired_up_is_unverified"] = command(failingConnection, 112, 1) && !failing.pcKeyPairVerified
        command(failingConnection, 112, 0)
        acceptDelivery = false
        checks["pc_failed_up_is_unverified"] = !command(failingConnection, 112, 1) && !failing.pcKeyPairVerified
        failing.disposeEditor()
        checks.putAll(com.zkwz.spatialstudio.windowhost.DebugPcKeyboardBehavior.run(context))
        return JSONObject().put("result", if (checks.values.all { it }) "ok" else "failed")
            .put("checks", JSONArray(checks.map { (name, passed) -> JSONObject().put("name", name).put("passed", passed) }))
    }
}
