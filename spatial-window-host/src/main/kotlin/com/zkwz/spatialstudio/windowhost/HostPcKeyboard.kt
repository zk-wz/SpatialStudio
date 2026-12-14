package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog

internal val LocalHostEditorWindow = staticCompositionLocalOf<com.zkwz.spatialstudio.runtime.api.WindowId?> { null }

internal val LocalHostFullKeyboard = staticCompositionLocalOf { false }

/** Window-owned PC connection for native Compose apps, including non-editing controls. */
internal class HostPcKeyboardController(private val restoreWindow: () -> Unit, val nonEditingKey: (KeyEvent) -> Unit,
    private val ownsKeyboard: () -> Boolean = { true }) {
    var fullMode = false
        private set
    private var systemExpanded by mutableStateOf(false)
    var builtinMode by mutableStateOf(false);private set
    private var sharedKeyboard: SharedKeyboardController?=null
    val expanded get()=if(builtinMode)sharedKeyboard?.expanded==true else systemExpanded
    fun configureBuiltin(enabled: Boolean,keyboard: SharedKeyboardController?=sharedKeyboard) {
        sharedKeyboard=keyboard;builtinMode=enabled
    }
    fun closeBuiltin() {sharedKeyboard?.close()}
    var mainView: View? = null
    var activeView: View? = null
        private set
    private val anchors = linkedSetOf<View>()
    fun registerAnchor(view: View) { anchors.add(view); if (mainView == null) mainView = view }
    fun unregisterAnchor(view: View) { anchors.remove(view); releaseEditor(view); if (mainView === view) mainView = anchors.firstOrNull() }
    fun focusEditor(view: View) {
        if (activeView !== view) { connection?.retire(); connection = null; session = null; activeView = view }
    }
    fun releaseEditor(view: View) {
        if (activeView === view) { connection?.retire(); connection = null; session = null; activeView = null }
    }
    fun releaseEditor(view: View, token: Any) { if (session === token) releaseEditor(view) }
    var shortcut: View? = null
    private var session: Any? = null
    internal var connection: HostPcInputConnection? = null
        private set
    private var showRequested = false
    private var deadline = 0L

    fun setMode(full: Boolean) {
        if (fullMode == full) return
        fullMode = full
        if (!full) {
            showRequested = false
            connection?.retire(); connection = null; session = null
            hideKeyboard("mode-change", insets=false)
            systemExpanded = false
        }
    }
    fun begin(view: View): Any = Any().also { token ->
        connection?.retire(); connection = null
        session = token; activeView = view
    }
    fun wrap(token: Any, original: InputConnection, info: EditorInfo): InputConnection {
        if (session === token) connection?.retire()
        info.inputType = PcKeyboard.INPUT_TYPE
        info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        val wrapped = HostPcInputConnection(original, this, token)
        if (session === token && fullMode) connection = wrapped else wrapped.retire()
        if (showRequested) activeView?.post { showNow() }
        return wrapped
    }
    fun connectionClosed(candidate: HostPcInputConnection, token: Any) {
        if (session !== token || connection !== candidate) return
        connection = null; session = null
        systemExpanded = false
    }
    fun accepts(candidate: HostPcInputConnection, token: Any): Boolean =
        fullMode && session === token && connection === candidate && activeView?.hasWindowFocus() == true && activeView?.hasFocus() == true

    fun open() {
        if(builtinMode) {sharedKeyboard?.open();return}
        if (!fullMode) return
        showRequested = true; deadline = SystemClock.uptimeMillis() + 2500
        if (activeView?.hasWindowFocus() != true && anchors.none { it.hasWindowFocus() }) restoreWindow()
        (activeView ?: mainView)?.post { attemptOpen() }
    }
    fun close() {
        if(builtinMode) {closeBuiltin();return}
        closeSystemKeyboard()
    }
    fun closeSystemKeyboard() {
        showRequested = false
        deadline = 0L
        connection?.releaseKeys()
        hideKeyboard("close", insets=true)
    }
    private fun hideKeyboard(reason: String, insets: Boolean) {
        val owned=ownsKeyboard()
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.ACTIVITY_LIFECYCLE,
            fields=mapOf("ime" to "host-hide-request","reason" to reason,"owned" to owned.toString(),
                "connectionReady" to (connection!=null).toString()))
        if(owned) {
            val view=activeView ?: mainView ?: return
            if(insets)view.windowInsetsController?.hide(WindowInsets.Type.ime())
            view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken,0)
        }
    }
    private fun attemptOpen() {
        if (!fullMode || !showRequested || SystemClock.uptimeMillis() > deadline) return
        val view = activeView?.takeIf { it.hasWindowFocus() } ?: anchors.firstOrNull { it.isAttachedToWindow && it.hasWindowFocus() } ?: mainView ?: return
        if (!view.isAttachedToWindow) return
        if (!view.hasWindowFocus()) { view.postDelayed({ attemptOpen() }, 50); return }
        if (!view.hasFocus()) view.requestFocus()
        if (connection == null) view.context.getSystemService(InputMethodManager::class.java)?.restartInput(view)
        if (connection != null) showNow()
    }
    private fun showNow() {
        if (!fullMode || !showRequested) return
        val view = activeView ?: return
        if (view.isAttachedToWindow && view.hasWindowFocus()) {
            view.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(view, 0)
        }
    }
    fun syncVisibility() {
        if(builtinMode)return
        val view = activeView ?: mainView
        val visible = fullMode && connection != null && view?.hasWindowFocus() == true && view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        if (expanded && !visible) showRequested = false
        systemExpanded = visible
        if (view?.hasWindowFocus() == false) connection?.releaseKeys()
    }
    fun dispose() { configureBuiltin(false);setMode(false); anchors.clear(); mainView = null; activeView = null; shortcut = null }
}

/** Keeps the actual focused editor's InputConnection, selection and native edit behavior. */
internal class HostPcInputConnection(
    target: InputConnection,
    private val owner: HostPcKeyboardController,
    private val token: Any,
) : InputConnectionWrapper(target, false) {
    private val pressed = linkedMapOf<Int, Long>()
    private var live = true
    private var capsLock = false
    internal var pcKeyPairVerified = false
        private set
    private fun meta(): Int {
        var flags = if (capsLock) KeyEvent.META_CAPS_LOCK_ON else 0
        if (pressed.keys.any { it == KeyEvent.KEYCODE_SHIFT_LEFT || it == KeyEvent.KEYCODE_SHIFT_RIGHT }) flags = flags or KeyEvent.META_SHIFT_ON
        if (pressed.keys.any { it == KeyEvent.KEYCODE_CTRL_LEFT || it == KeyEvent.KEYCODE_CTRL_RIGHT }) flags = flags or KeyEvent.META_CTRL_ON
        if (pressed.keys.any { it == KeyEvent.KEYCODE_ALT_LEFT || it == KeyEvent.KEYCODE_ALT_RIGHT }) flags = flags or KeyEvent.META_ALT_ON
        if (pressed.keys.any { it == KeyEvent.KEYCODE_META_LEFT || it == KeyEvent.KEYCODE_META_RIGHT }) flags = flags or KeyEvent.META_META_ON
        return KeyEvent.normalizeMetaState(flags)
    }
    private fun accepts() = live && owner.accepts(this, token)
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = accepts() && super.commitText(text, newCursorPosition)
    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = accepts() && super.setComposingText(text, newCursorPosition)
    override fun setComposingRegion(start: Int, end: Int): Boolean = accepts() && super.setComposingRegion(start, end)
    override fun finishComposingText(): Boolean = accepts() && super.finishComposingText()
    override fun setSelection(start: Int, end: Int): Boolean = accepts() && super.setSelection(start, end)
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = accepts() && super.deleteSurroundingText(beforeLength, afterLength)
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = accepts() && super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    override fun sendKeyEvent(event: KeyEvent): Boolean = accepts() && super.sendKeyEvent(event)
    override fun performEditorAction(actionCode: Int): Boolean = accepts() && super.performEditorAction(actionCode)
    private fun deliver(key: Int, down: Boolean, downTime: Long = pressed[key] ?: SystemClock.uptimeMillis()): Boolean {
        val now = SystemClock.uptimeMillis()
        return super.sendKeyEvent(KeyEvent(downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            key, 0, meta(), KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD, InputDevice.SOURCE_KEYBOARD))
    }
    @Suppress("DEPRECATION")
    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean {
        if (action != PcKeyboard.ACTION) return accepts() && super.performPrivateCommand(action, data)
        if (!live || !owner.accepts(this, token) || data == null) return false
        val event = PcKeyboardEvent.parse(action, data.get("keyCode"), data.get("keyEvent")) ?: return false
        val key = HostPcKeycodes.androidKeyCode(event.virtualKey) ?: return false
        if (event.down) {
            if (key in pressed) return true
            pressed[key] = SystemClock.uptimeMillis()
            if (key == KeyEvent.KEYCODE_CAPS_LOCK) capsLock = !capsLock
            if (!deliver(key, true)) {
                pressed.remove(key)
                if (key == KeyEvent.KEYCODE_CAPS_LOCK) capsLock = !capsLock
                return false
            }
        } else pressed.remove(key)?.let {
            val delivered = deliver(key, false, it)
            if (delivered) pcKeyPairVerified = true
            return delivered
        }
        return true
    }
    fun releaseKeys() { val keys = pressed.toList().asReversed(); pressed.clear(); keys.forEach { (key, time) -> deliver(key, false, time) } }
    fun retire() { if (live) { releaseKeys(); live = false } }
    override fun closeConnection() { retire(); owner.connectionClosed(this, token); super.closeConnection() }
}

@Composable
internal fun HostPcKeyboardContent(controller: HostPcKeyboardController, full: Boolean, owner: com.zkwz.spatialstudio.runtime.api.WindowId? = null, builtin: Boolean=false, content: @Composable () -> Unit) {
    val view=androidx.compose.ui.platform.LocalView.current
    val shared=(view.context.applicationContext as SpatialWindowHostProvider).windowHost.sharedKeyboard
    val override by (view.context.applicationContext as SpatialWindowHostProvider).windowHost.sharedKeyboardInputOverride.collectAsStateWithLifecycle()
    val systemFull=full && !override.active
    SideEffect { controller.setMode(systemFull);controller.configureBuiltin(builtin,shared) }
    DisposableEffect(view,owner,shared) {
        val observer=view.viewTreeObserver
        val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener {focused ->if(focused && owner!=null)shared.focusWindow(owner)}
        observer.addOnWindowFocusChangeListener(listener)
        if(view.hasWindowFocus() && owner!=null)shared.focusWindow(owner)
        onDispose {if(observer.isAlive)observer.removeOnWindowFocusChangeListener(listener)}
    }
    DisposableEffect(controller) { onDispose { controller.dispose() } }
    CompositionLocalProvider(LocalHostFullKeyboard provides systemFull, LocalHostKeyboardController provides controller, LocalHostEditorWindow provides owner) {
        Box(Modifier.fillMaxSize()) { content(); HostPcKeyboardAnchor() }
    }
}

internal val LocalHostKeyboardController = staticCompositionLocalOf<HostPcKeyboardController?> { null }

/** Real Android editor endpoint, also present in a focusable file popup. It never renders text. */
@Composable
internal fun HostPcKeyboardAnchor() {
    val controller = LocalHostKeyboardController.current ?: return
    val full = LocalHostFullKeyboard.current
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { context -> HostPcInputView(context, controller).also { controller.registerAnchor(it) } },
        modifier = Modifier.size(1.dp).alpha(0.01f),
        onRelease = { controller.unregisterAnchor(it) },
        update = { it.isFocusable = full; it.isFocusableInTouchMode = full },
    )
}

private class HostPcInputView(context: android.content.Context, private val controller: HostPcKeyboardController) : View(context) {
    init { isFocusable = true; isFocusableInTouchMode = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onCheckIsTextEditor() = controller.fullMode
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!controller.fullMode) return null
        outAttrs.initialSelStart = 0; outAttrs.initialSelEnd = 0
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        val token = controller.begin(this)
        return controller.wrap(token, BaseInputConnection(this, false), outAttrs)
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean { controller.nonEditingKey(event); return true }
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) controller.releaseEditor(this)
    }
    override fun onDetachedFromWindow() { controller.releaseEditor(this); super.onDetachedFromWindow() }
}

/** Native editing keeps normal selection, Ctrl shortcuts and editor actions in the focused path field. */
internal open class HostPcEditText(context: android.content.Context) : android.widget.EditText(context) {
    var keyboard: HostPcKeyboardController? = null
    private var creatingLocalConnection=false
    private var hostSession: HostTextInput.Session?=null
    internal var hostCompositionActive = false
        private set
    internal var applyingHostImeBatch = false
        private set
    internal var onHostCommittedEdit: (() -> Unit)? = null
    private val stageCaretPaint=android.graphics.Paint()
    internal fun applyHostImeBatch(composing: Boolean, committed: Boolean, edit: () -> Unit) {
        applyingHostImeBatch = true
        try { edit() } finally {
            hostCompositionActive = composing
            applyingHostImeBatch = false
            if (!composing || committed) onHostCommittedEdit?.invoke()
        }
    }
    /** Native text minus its provisional composing span, for a business model that owns committed text. */
    internal fun committedHostText(): String {
        val editable = text
        if (hostCompositionActive) {
            val start = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editable)
            val end = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(editable)
            if (start >= 0 && end >= start) return editable.toString().removeRange(start, end)
        }
        return editable.toString()
    }
    /** External model replacement owns the new text, not the old composition. */
    internal fun retireHostComposition(): Boolean {
        if(!hostCompositionActive)return false
        hostSession?.let {hostEditor?.input?.end(it)}
        hostSession=null
        hostCompositionActive=false
        return true
    }
    internal fun restoreHostEditor() {if(hasFocus())bindHostEditor()}
    internal var hostEditor: HostEditorContext?=null
        set(value) {
            if(field===value)return
            closeSystemKeyboard()
            hostSession?.let {field?.input?.end(it)};hostSession=null
            field=value
            if(hasFocus()) {
                bindHostEditor()
                val ime=context.getSystemService(InputMethodManager::class.java)
                if(value!=null && !value.systemKeyboard)ime?.hideSoftInputFromWindow(windowToken,0)
                ime?.restartInput(this)
            }
        }
    private fun closeSystemKeyboard() {
        val current=hostSession?:return
        if(hostEditor?.preserveSystemFocus==true && hostEditor?.input?.session===current)keyboard?.close()
    }
    private fun bindHostEditor(existing: InputConnection? = null, attributes: EditorInfo? = null) {
        val editor=hostEditor ?: return
        val info=attributes?:EditorInfo()
        val original=existing?:localConnection(info) ?: return
        hostSession=editor.input.begin(editor,original,info,{clearFocus()},nativeEditor=this) {super.dispatchKeyEvent(it)}
        editor.cursor(this)
        invalidate()
        editor.requestFrame()
    }
    /** Synthetic Stage pointer delivery can revisit an already-focused view after its session ended. */
    internal fun focusHostEditorFromPointer(): Boolean {
        if(!requestFocus())return false
        val editor=hostEditor
        if(editor!=null && (hostSession==null || editor.input.session!==hostSession))bindHostEditor()
        editor?.input?.placeCursor(editor)
        return true
    }
    private fun localConnection(info: EditorInfo): InputConnection? {
        // TextView checks its virtual onCheckIsTextEditor while creating the real Editable connection.
        // Only this synchronous local call declares it; Android/PICO still sees no hidden-mode editor.
        creatingLocalConnection=true
        return try {super.onCreateInputConnection(info)} finally {creatingLocalConnection=false}
    }
    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        hostEditor?.let {it.input.physicalKey(it,event)}
        return super.onKeyPreIme(keyCode,event)
    }
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN)hostEditor?.let {it.input.placeCursor(it)}
        return super.onTouchEvent(event)
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val editor=hostEditor
        return if(editor!=null && hostSession!=null && hasWindowFocus())editor.input.key(event)else super.dispatchKeyEvent(event)
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if(!hasWindowFocus && hostEditor?.preserveWindowFocus!=true) {hostSession?.let {hostEditor?.input?.end(it)};hostSession=null}
        else if(hasWindowFocus && hasFocus() && hostSession==null)bindHostEditor()
    }
    override fun onSelectionChanged(selStart: Int,selEnd: Int) {
        super.onSelectionChanged(selStart,selEnd)
        if(hasFocus()) {
            hostEditor?.cursor(this)
            invalidate()
        }
    }
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if(!hasFocus())return
        val editor=hostEditor ?: return
        editor.cursor(this)
        // Stage proxy windows intentionally have no native window focus. Use the real editable
        // selection and text layout, not a simulated Android focus or a second editor.
        if(!hasWindowFocus() && editor.platformSessionOwnedByParent && editor.preserveWindowFocus &&
            hostSession!=null && editor.input.session===hostSession && selectionStart==selectionEnd && selectionEnd>=0) {
            val textLayout=layout ?: return
            val offset=selectionEnd.coerceAtMost(length())
            val line=textLayout.getLineForOffset(offset)
            val x=totalPaddingLeft+textLayout.getPrimaryHorizontal(offset)
            val top=totalPaddingTop+textLayout.getLineTop(line)
            val bottom=totalPaddingTop+textLayout.getLineBottom(line)
            stageCaretPaint.color=currentTextColor
            val thickness=2f*resources.displayMetrics.density
            val saved=canvas.save()
            canvas.clipRect((scrollX+totalPaddingLeft).toFloat(),(scrollY+totalPaddingTop).toFloat(),
                (scrollX+width-totalPaddingRight).toFloat(),(scrollY+height-totalPaddingBottom).toFloat())
            canvas.drawRect(x-thickness/2f,top.toFloat(),x+thickness/2f,bottom.toFloat(),stageCaretPaint)
            canvas.restoreToCount(saved)
        }
    }
    override fun onCheckIsTextEditor(): Boolean = if(!creatingLocalConnection && hostEditor!=null && hostEditor?.systemKeyboard==false)false else super.onCheckIsTextEditor()
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if(hostEditor!=null && hostEditor?.systemKeyboard==false)return null
        val original = super.onCreateInputConnection(outAttrs) ?: return null
        hostEditor?.let {bindHostEditor(original,outAttrs)}
        val host = keyboard?.takeIf { it.fullMode } ?: return original
        val token = host.begin(this)
        return host.wrap(token, original, outAttrs)
    }
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) {keyboard?.focusEditor(this);bindHostEditor()} else {
            closeSystemKeyboard()
            hostSession?.let {hostEditor?.input?.end(it)};hostSession=null
            keyboard?.releaseEditor(this)
        }
        invalidate()
        hostEditor?.requestFrame?.invoke()
    }
    override fun onDetachedFromWindow() {
        closeSystemKeyboard()
        hostSession?.let {hostEditor?.input?.end(it)};hostSession=null;keyboard?.releaseEditor(this);super.onDetachedFromWindow()
    }
}
