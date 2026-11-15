package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.os.Bundle
import android.text.InputType
import android.text.Editable
import android.text.Selection
import android.view.View
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorBoundsInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.TextAttribute
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog

/** Full-window transparent Android editor; the system IME owns its candidate UI. */
class LinuxImeView(context: Context, private val sink: LinuxImeSink, private val windowId: String? = null) : View(context), LinuxImeTarget {
    private var active = false
    internal val inputActive get()=active
    internal var editorEpoch by mutableLongStateOf(0L)
        private set
    private var purpose = 0
    private var hint = 0
    private var connection: LinuxInputConnection? = null
    private var needsRestart = false
    private var cursor by mutableStateOf<ImeCursorGeometry?>(null)
    internal var appManaged = false
    internal fun candidateCursorIn(width: Int,height: Int): RectF? =
        if(active)cursor?.inView(width,height)?.let {RectF(it[0],it[1],it[2],it[3])} else null
    internal var candidateCursor by mutableStateOf<RectF?>(null)
        private set
    private fun updateCandidateCursor() {
        val bounds = cursor?.inView(width, height)
        candidateCursor = if (active && bounds != null && isAttachedToWindow) {
            val location = IntArray(2).also(::getLocationInWindow)
            RectF(bounds[0] + location[0], bounds[1] + location[1], bounds[2] + location[0], bounds[3] + location[1])
        } else null
    }
    private var keyboardMode = LinuxKeyboardMode.HIDDEN
    private var inputMethod = LinuxInputMethod.SYSTEM
    private var finishingSettings = false
    internal fun commitTextToSink(sink: LinuxImeSink, text: String) {
        if (finishingSettings) sink.imeCommitFinal(text) else sink.imeCommit(text)
    }
    private fun finishSettingsComposition() {
        finishingSettings = true
        try { connection?.finishComposingText() } finally { finishingSettings = false }
    }
    fun setInputMethodMode(method: LinuxInputMethod) {
        if (inputMethod == method) return
        finishSettingsComposition()
        retireConnection()
        inputMethod = method; needsRestart = true
        offerImeIfActive()
    }
    internal var onKeyboardVisibilityChanged: ((Boolean) -> Unit)? = null
    internal var onKeyBeforeIme: ((KeyEvent) -> Unit)? = null
    private var keyboardVisible = false
    private var imeRequestEpoch = 0L
    private var fullKeyboardShowPending = false
    private val editorEnabled: Boolean get() = active || fullKeyboard
    // Hidden builtin/English receive hardware keys through the Activity, not the Android IME.
    // Builtin forwards to Fcitx; English stays raw. Neither permits system-side Chinese composition.
    private val directHardwareInput: Boolean get() = !appManaged &&
        keyboardMode == LinuxKeyboardMode.HIDDEN && inputMethod != LinuxInputMethod.SYSTEM
    internal val fullKeyboard: Boolean get() = keyboardMode == LinuxKeyboardMode.FULL
    val pcKeyPairVerified: Boolean get() = fullKeyboard && connection?.pcKeyPairVerified == true
    private val imm get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun publishKeyboardVisibility() {
        onKeyboardVisibilityChanged?.invoke(fullKeyboard && keyboardVisible && connection!=null && !needsRestart && hasWindowFocus())
    }
    private fun retireConnection() {
        connection?.invalidate();connection=null
        publishKeyboardVisibility()
    }
    internal fun connectionClosed(candidate: LinuxInputConnection) {
        if(connection!==candidate)return
        connection=null
        publishKeyboardVisibility()
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // Transparency belongs to the pixels, not View alpha: it remains a shown editor.
        setBackgroundColor(0)
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> connection?.publishCursor(); updateCandidateCursor() }
    }

    override fun onCheckIsTextEditor(): Boolean = editorEnabled && !directHardwareInput

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        onKeyBeforeIme?.invoke(event)
        return super.onKeyPreIme(keyCode, event)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!editorEnabled || directHardwareInput) return null
        retireConnection()
        outAttrs.inputType = if (fullKeyboard) PcKeyboard.INPUT_TYPE else when (purpose) {
            8, 9 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            2, 3 -> InputType.TYPE_CLASS_NUMBER
            5 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            6 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        if (inputMethod != LinuxInputMethod.SYSTEM) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_FORCE_ASCII
        if (fullKeyboard || purpose == 8 || purpose == 9) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        // This editor mirrors the current composition, not an invented guest document.
        outAttrs.setInitialSurroundingText("")
        needsRestart = false
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, windowId = windowId,
            fields = mapOf("ime" to "connection", "purpose" to purpose.toString()))
        return LinuxInputConnection(this, sink).also { next ->
            connection = next
            publishKeyboardVisibility()
            // restartInput can establish its connection after the original explicit show request.
            // Follow the ready connection once; closing or changing focus retires this request.
            if (fullKeyboard && fullKeyboardShowPending) {
                val requestEpoch = imeRequestEpoch
                post {
                    if (requestEpoch == imeRequestEpoch && fullKeyboardShowPending && fullKeyboard &&
                        connection === next && isAttachedToWindow && hasWindowFocus() && hasFocus()) {
                        imm.showSoftInput(this, 0)
                    }
                }
            }
        }
    }

    override fun onImeEnable(purpose: Int, hint: Int) {
        editorEpoch++
        if (!fullKeyboard) needsRestart = needsRestart || !active || this.purpose != purpose || this.hint != hint
        this.purpose = purpose
        this.hint = hint
        active = true
        cursor = null
        updateCandidateCursor()
        isFocusable = true
        isFocusableInTouchMode = true
        offerIme()
    }

    override fun onImeDisable() {
        editorEpoch++
        active = false
        cursor = null
        updateCandidateCursor()
        if (fullKeyboard) return
        needsRestart = false
        retireConnection()
        cursor = null
        hideIme()
        clearFocus()
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun onImeCursor(x: Int, y: Int, width: Int, height: Int, bufferWidth: Int, bufferHeight: Int) {
        if (!active) return
        cursor = ImeCursorGeometry(x, y, width, height, bufferWidth, bufferHeight)
        updateCandidateCursor()
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, windowId = windowId,
            fields = mapOf("ime" to "cursor-target", "width" to width.toString(), "height" to height.toString()))
        connection?.publishCursor()
    }

    fun offerImeIfActive() { if (editorEnabled) offerIme() }

    /** Keep the live editor/composition for hardware IME; only gate display requests. */
    fun setSoftKeyboardOnClick(enabled: Boolean) {
        setKeyboardMode(if (enabled) LinuxKeyboardMode.STANDARD else LinuxKeyboardMode.HIDDEN)
    }

    fun setKeyboardMode(mode: LinuxKeyboardMode) {
        if (keyboardMode == mode) return
        editorEpoch++
        val changesProtocol = fullKeyboard != (mode == LinuxKeyboardMode.FULL)
        if (changesProtocol) {
            // Commit the current composition once before replacing its input contract.
            finishSettingsComposition()
            retireConnection()
            hideIme()
            needsRestart = true
        }
        keyboardMode = mode
        publishKeyboardVisibility()
        isFocusable = editorEnabled
        isFocusableInTouchMode = editorEnabled
        if (!editorEnabled) clearFocus()
        if (hasWindowFocus()) {
            if (mode.showsShortcut) offerImeIfActive() else {
                hideIme()
                if (changesProtocol) offerImeIfActive()
            }
        }
    }

    fun releasePcKeys() { connection?.releasePcKeys() }

    fun disposeEditor() {
        editorEpoch++
        retireConnection()
        active = false
        keyboardMode = LinuxKeyboardMode.HIDDEN
        needsRestart = true
        onKeyboardVisibilityChanged = null
        onKeyBeforeIme = null
        hideIme()
        clearFocus()
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun openFullKeyboard() {
        if (fullKeyboard) {
            fullKeyboardShowPending = true
            offerIme(explicitFullKeyboard = true)
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val visible = insets.isVisible(WindowInsets.Type.ime())
        if (visible != keyboardVisible) {
            keyboardVisible = visible
            fullKeyboardShowPending = false
            if (!visible) releasePcKeys()
        }
        publishKeyboardVisibility()
        return super.onApplyWindowInsets(insets)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if(!hasWindowFocus)editorEpoch++
        if (!hasWindowFocus && fullKeyboard) {
            fullKeyboardShowPending = false
            imeRequestEpoch++
            releasePcKeys()
            // A delayed callback from the old focus epoch cannot become input on returning.
            needsRestart = true
        }
        super.onWindowFocusChanged(hasWindowFocus)
        publishKeyboardVisibility()
    }

    internal fun acceptsPcInput(candidate: LinuxInputConnection): Boolean = owns(candidate) && fullKeyboard && !needsRestart

    /** A tap can show the IME without destroying an in-progress composition. */
    fun offerIme() = offerIme(explicitFullKeyboard = false)

    private fun offerIme(explicitFullKeyboard: Boolean) {
        if (appManaged) return
        if (!editorEnabled) return
        requestFocus()
        if (directHardwareInput) hideIme()
        val requestEpoch = imeRequestEpoch
        post {
            if (requestEpoch != imeRequestEpoch || !editorEnabled || !isAttachedToWindow || !hasWindowFocus()) return@post
            if (!hasFocus()) requestFocus()
            if (needsRestart) {
                needsRestart = false
                imm.restartInput(this)
            }
            val show = keyboardMode == LinuxKeyboardMode.STANDARD || (fullKeyboard && explicitFullKeyboard)
            val requested = if (show) {
                if (!fullKeyboard) windowInsetsController?.show(WindowInsets.Type.ime())
                imm.showSoftInput(this, 0)
            } else false
            StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, windowId = windowId,
                fields = mapOf("ime" to if (show) "show-request" else "editor-ready",
                    "accepted" to requested.toString(), "windowFocus" to hasWindowFocus().toString(),
                    "inputMethod" to inputMethod.wireValue,
                    "transport" to if (directHardwareInput) "${inputMethod.wireValue}-hardware" else "android-ime"))
        }
    }

    fun hideIme() {
        fullKeyboardShowPending = false
        imeRequestEpoch++
        windowInsetsController?.hide(WindowInsets.Type.ime())
        imm.hideSoftInputFromWindow(windowToken, 0)
    }

    internal fun owns(candidate: LinuxInputConnection): Boolean = editorEnabled && connection === candidate

    internal fun updateEditor(candidate: LinuxInputConnection) {
        if (!owns(candidate)) return
        val text = candidate.getEditable()
        imm.updateSelection(this, Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text))
        candidate.extractedToken?.let { imm.updateExtractedText(this, it, candidate.extractedSnapshot()) }
        candidate.publishCursor()
    }

    internal fun updateCursor(candidate: LinuxInputConnection): Boolean {
        if (!owns(candidate) || !isAttachedToWindow) return false
        val bounds = cursor?.inView(width, height) ?: return false
        val text = candidate.getEditable()
        val matrix = Matrix()
        transformMatrixToGlobal(matrix)
        val visible = bounds[0] >= 0 && bounds[1] >= 0 && bounds[2] <= width && bounds[3] <= height
        val builder = CursorAnchorInfo.Builder().setMatrix(matrix)
            .setSelectionRange(Selection.getSelectionStart(text), Selection.getSelectionEnd(text))
            .setInsertionMarkerLocation(bounds[0], bounds[1], bounds[3], bounds[3],
                if (visible) CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION else CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION)
            .setEditorBoundsInfo(EditorBoundsInfo.Builder().setEditorBounds(RectF(0f, 0f, width.toFloat(), height.toFloat()))
                .setHandwritingBounds(RectF(0f, 0f, width.toFloat(), height.toFloat())).build())
        val start = BaseInputConnection.getComposingSpanStart(text)
        val end = BaseInputConnection.getComposingSpanEnd(text)
        if (start >= 0 && end >= start) builder.setComposingText(start, text.subSequence(start, end))
        imm.updateCursorAnchorInfo(this, builder.build())
        if (!candidate.anchorReported) {
            candidate.anchorReported = true
            StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, Events.ACTIVITY_LIFECYCLE, windowId = windowId,
                fields = mapOf("ime" to "cursor-anchor", "windowFocus" to hasWindowFocus().toString()))
        }
        return true
    }
}

interface LinuxImeSink {
    fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int)
    fun imeCommit(text: String)
    fun imeCommitFinal(text: String) = imeCommit(text)
    fun imeDelete(before: Int, after: Int)
    /** Already decoded Linux evdev key; false means this endpoint cannot accept it. */
    fun imeKey(scanCode: Int, pressed: Boolean): Boolean = false
}

/** Standard Editable tracks composition/selection; no guest document is cached or logged. */
internal class LinuxInputConnection(private val editor: LinuxImeView, private val sink: LinuxImeSink) : BaseInputConnection(editor, true) {
    override fun getEditable(): Editable = checkNotNull(super.getEditable())
    private var valid = true
    private var batchDepth = 0
    private var cursorMode = 0
    private val pcPressedKeys = linkedSetOf<Int>()
    internal var pcKeyPairVerified = false
        private set
    var anchorReported = false
    var extractedToken: Int? = null
        private set
    private fun live() = valid && editor.owns(this)
    fun invalidate() { releasePcKeys(); valid = false; getEditable().clear() }
    fun releasePcKeys() {
        pcPressedKeys.toList().asReversed().forEach { sink.imeKey(it, false) }
        pcPressedKeys.clear()
    }
    private fun changed() { if (batchDepth == 0 && live()) editor.updateEditor(this) }

    override fun beginBatchEdit(): Boolean {
        if (!live()) return false
        batchDepth++
        return true
    }
    override fun endBatchEdit(): Boolean {
        if (!live() || batchDepth == 0) return false
        batchDepth--
        changed()
        return batchDepth > 0
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (!live()) return false
        // Large IME pastes still reach the guest without caching the document in this editor.
        val accepted = if ((text?.length ?: 0) <= 4096) super.commitText(text, newCursorPosition) else true
        if (accepted) editor.commitTextToSink(sink, text?.toString().orEmpty())
        getEditable().clear()
        Selection.setSelection(getEditable(), 0)
        changed()
        return accepted
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (!live() || (text?.length ?: 0) > 4096) return false
        val accepted = super.setComposingText(text, newCursorPosition)
        if (accepted) sendPreedit()
        changed()
        return accepted
    }

    private fun sendPreedit() {
        val text = getEditable()
        val start = getComposingSpanStart(text)
        val end = getComposingSpanEnd(text)
        if (start < 0 || end < start) { sink.imePreedit("", 0, 0); return }
        val composing = text.subSequence(start, end).toString()
        sink.imePreedit(composing, preeditByteOffset(composing, Selection.getSelectionStart(text) - start),
            preeditByteOffset(composing, Selection.getSelectionEnd(text) - start))
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        if (!live() || start !in 0..getEditable().length || end !in 0..getEditable().length) return false
        val accepted = super.setSelection(start, end)
        if (accepted && getComposingSpanStart(getEditable()) >= 0) sendPreedit()
        changed()
        return accepted
    }

    // Only the current preedit is mirrored; never re-compose unknown guest text.
    override fun setComposingRegion(start: Int, end: Int): Boolean {
        if (!live() || start !in 0..getEditable().length || end !in 0..getEditable().length) return false
        val accepted = super.setComposingRegion(start, end)
        if (accepted) sendPreedit()
        changed()
        return accepted
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (!live() || beforeLength < 0 || afterLength < 0) return false
        // Guest surrounding text is not mirrored: preserve existing guest delete semantics.
        val accepted = super.deleteSurroundingText(beforeLength, afterLength)
        if (accepted) sink.imeDelete(beforeLength, afterLength)
        changed()
        return accepted
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = false

    override fun sendKeyEvent(event: KeyEvent): Boolean = live() && super.sendKeyEvent(event)

    @Suppress("DEPRECATION")
    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean {
        if (!live() || !editor.acceptsPcInput(this) || action != PcKeyboard.ACTION || data == null) return false
        val event = PcKeyboardEvent.parse(action, data.get("keyCode"), data.get("keyEvent")) ?: return false
        val scan = PcKeyboard.linuxScanCode(event.virtualKey) ?: return false
        if (event.down) {
            if (scan !in pcPressedKeys) {
                if (!sink.imeKey(scan, true)) return false
                pcPressedKeys.add(scan)
            }
        } else if (pcPressedKeys.remove(scan)) {
            val delivered = sink.imeKey(scan, false)
            if (delivered) pcKeyPairVerified = true
            return delivered
        }
        return true
    }

    // Autocorrection over committed text needs a real guest surrounding-text snapshot.
    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean = false

    override fun finishComposingText(): Boolean {
        if (!live()) return false
        val start = getComposingSpanStart(getEditable())
        val end = getComposingSpanEnd(getEditable())
        if (start >= 0 && end > start) sink.imeCommit(getEditable().subSequence(start, end).toString())
        else sink.imePreedit("", 0, 0)
        super.finishComposingText()
        getEditable().clear()
        Selection.setSelection(getEditable(), 0)
        changed()
        return true
    }

    override fun closeConnection() {
        // A late close from an old connection must not clear a new window's preedit.
        if (live()) finishComposingText()
        invalidate()
        editor.connectionClosed(this)
        super.closeConnection()
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        if (!live()) return null
        if (flags and InputConnection.GET_EXTRACTED_TEXT_MONITOR != 0) extractedToken = request?.token
        return extractedSnapshot()
    }

    fun extractedSnapshot(): ExtractedText = ExtractedText().apply {
            text = getEditable().toString()
            startOffset = 0
            partialStartOffset = -1
            partialEndOffset = -1
            selectionStart = Selection.getSelectionStart(getEditable())
            selectionEnd = Selection.getSelectionEnd(getEditable())
    }

    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean {
        if (!live() || cursorUpdateMode and (InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR).inv() != 0) return false
        cursorMode = cursorUpdateMode
        publishCursor()
        return true
    }

    override fun requestCursorUpdates(cursorUpdateMode: Int, cursorUpdateFilter: Int): Boolean {
        val supported = InputConnection.CURSOR_UPDATE_FILTER_INSERTION_MARKER or InputConnection.CURSOR_UPDATE_FILTER_EDITOR_BOUNDS
        if (cursorUpdateFilter and supported.inv() != 0) return false
        return requestCursorUpdates(cursorUpdateMode)
    }

    fun publishCursor() {
        if (live() && cursorMode != 0 && editor.updateCursor(this)) {
            cursorMode = cursorMode and InputConnection.CURSOR_UPDATE_IMMEDIATE.inv()
        }
    }
}
