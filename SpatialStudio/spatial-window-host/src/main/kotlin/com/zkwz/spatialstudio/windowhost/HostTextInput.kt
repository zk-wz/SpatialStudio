package com.zkwz.spatialstudio.windowhost

import android.graphics.RectF
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import com.zkwz.spatialstudio.runtime.api.WindowId

internal val LocalHostEditor = staticCompositionLocalOf<HostEditorContext?> { null }

/** One real Host editor; Shared and Full use the same engine ownership and key delivery. */
internal class HostTextInput(private val engine: ChineseInputController?, private val host: SpatialWindowHost,
    private val onEditorInteraction: (WindowId) -> Unit = {},
    private val onPhysicalInput: (WindowId) -> Unit = {},
    private val retainUnfocusedEditor: Boolean = true,
    private val focused: () -> WindowId?) : AutoCloseable {
    internal inner class Session(val context: HostEditorContext, val connection: InputConnection, info: EditorInfo,
        val clearFocus: () -> Unit, private val nativeEditor: HostPcEditText?, val rawKey: (KeyEvent) -> Boolean) : ChineseHostEditor {
        val epoch=++nextEpoch
        var physicalTyping by mutableStateOf(false)
        override val window get() = context.owner
        override val password=when(info.inputType and android.text.InputType.TYPE_MASK_CLASS) {
            android.text.InputType.TYPE_CLASS_TEXT -> info.inputType and android.text.InputType.TYPE_MASK_VARIATION in setOf(
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            android.text.InputType.TYPE_CLASS_NUMBER -> info.inputType and android.text.InputType.TYPE_MASK_VARIATION==android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        private val observed = mutableMapOf<Triple<Int,Boolean,Long>, KeyEvent>()
        private val held = linkedMapOf<Int, KeyEvent>()
        private var composing=false
        private fun deliver(event: KeyEvent): Boolean {
            delivering=true
            return try {rawKey(event)} finally {delivering=false}
        }
        fun observe(scan: Int, event: KeyEvent) {observed[Triple(scan,event.action==KeyEvent.ACTION_DOWN,event.eventTime)]=KeyEvent(event)}
        override fun processed(scan: Int, pressed: Boolean, time: Long) {observed.remove(Triple(scan,pressed,time))}
        override fun key(scan: Int, pressed: Boolean, time: Long) {
            val original=observed[Triple(scan,pressed,time)] ?: held[scan] ?: return
            val event=KeyEvent.changeAction(original,if(pressed)KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP)
            if(pressed)held[scan]=event else held.remove(scan)
            deliver(event)
            context.requestFrame()
        }
        override fun preedit(text: String, cursor: Int) = composition(emptyList(), text, cursor)
        override fun commit(text: String) = composition(listOf(text), "", 0)
        override fun composition(commits: List<String>, text: String, cursor: Int) {
            val edit = {
                connection.beginBatchEdit()
                try {
                    commits.forEach { connection.commitText(it, 1); composing = false }
                    if (text.isNotEmpty()) {
                        val bytes = text.toByteArray(Charsets.UTF_8)
                        val utf16 = if (cursor >= bytes.size) text.length else
                            bytes.copyOf(cursor).toString(Charsets.UTF_8).length
                        connection.setComposingText(text, if (utf16 == 0) 0 else 1)
                        // A relative position of 1 is already the end. Only an interior cursor
                        // needs an absolute selection; native EditText owns the actual composing span.
                        if (utf16 in 1 until text.length) {
                            val start = nativeEditor?.text?.let(android.view.inputmethod.BaseInputConnection::getComposingSpanStart)
                                ?.takeIf { it >= 0 }
                                ?: connection.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let {
                                    it.startOffset + it.selectionEnd - text.length
                                }
                            if (start != null) connection.setSelection(start + utf16, start + utf16)
                        }
                        composing = true
                    } else if (composing) {
                        connection.setComposingText("", 1)
                        connection.finishComposingText()
                        composing = false
                    }
                } finally { connection.endBatchEdit() }
            }
            if (nativeEditor != null) nativeEditor.applyHostImeBatch(text.isNotEmpty(), commits.isNotEmpty(), edit) else edit()
            context.requestFrame()
        }
        fun invalidatePresentation() { nativeEditor?.invalidate(); context.requestFrame() }
        fun deliverRaw(event: KeyEvent)=deliver(event)
        fun release() {held.values.toList().asReversed().forEach {deliver(KeyEvent.changeAction(it,KeyEvent.ACTION_UP))};held.clear()}
        override fun reset() {release();observed.clear()}
    }
    private val shortcutTarget = Any()
    val quickInputPreview get() = host.inputShortcutKeys.previewFor(shortcutTarget)
    private var delivering=false
    internal val deliveringToEditor get()=delivering
    // A Compose field gains focus before its platform interceptor has created an InputConnection.
    private var focusedField: HostEditorContext? = null
    val ownsFieldFocus get() = focusedField?.owner?.let { it == focused() } == true
    fun fieldFocus(context: HostEditorContext, hasFocus: Boolean) {
        if (hasFocus) focusedField = context else if (focusedField === context) focusedField = null
    }
    private var nextEpoch=0L
    var session by mutableStateOf<Session?>(null)
        private set
    fun begin(context: HostEditorContext, connection: InputConnection, info: EditorInfo,
        clearFocus: () -> Unit, nativeEditor: HostPcEditText? = null, rawKey: (KeyEvent) -> Boolean): Session? {
        if (!retainUnfocusedEditor && focused() != context.owner) {
            connection.closeConnection()
            return null
        }
        close()
        return Session(context, connection, info, clearFocus, nativeEditor, rawKey).also {
            session = it
            if (focused() == it.window) {
                host.inputShortcutKeys.cancel(it.window)
                if (context.appManaged) engine?.bindHost(it)
                onEditorInteraction(context.owner)
            }
            context.requestFrame()
        }
    }
    fun end(value: Session) {if(session===value)close()}
    fun previewKey(event: KeyEvent): Boolean {
        if(delivering || session==null || session?.window!=focused())return false
        key(event)
        return true
    }
    fun physicalKey(context: HostEditorContext, event: KeyEvent) {
        val current=session?.takeIf {it.context===context && it.window==focused()}?:return
        if(event.isPhysicalKeyboardPress()) {
            current.physicalTyping=true
            onPhysicalInput(current.window)
        }
    }
    fun placeCursor(context: HostEditorContext) {
        session?.takeIf { it.context === context && it.window == focused() }?.let {
            it.physicalTyping = false
            onEditorInteraction(context.owner)
        }
    }
    fun key(event: KeyEvent): Boolean {
        if(delivering)return false
        val current=session ?: return false
        if(current.window!=focused())return false
        if (!host.recordingShortcut && host.inputShortcutKeys.editor(event, shortcutTarget, current::commit)) return true
        physicalKey(current.context,event)
        val scan=LinuxKeycodes.resolve(event.scanCode,event.keyCode)
        if(scan!=0) {
            current.observe(scan,event)
            if(current.context.appManaged && engine?.filterHostKey(current,scan,event.action==KeyEvent.ACTION_DOWN,event.eventTime,
                    repeat = event.action==KeyEvent.ACTION_DOWN && event.repeatCount>0)==true)return true
            current.processed(scan,event.action==KeyEvent.ACTION_DOWN,event.eventTime)
        }
        val handled=current.deliverRaw(event)
        current.context.requestFrame()
        return handled
    }
    override fun close() {
        val old=session ?: return
        session=null
        host.inputShortcutKeys.cancel(shortcutTarget)
        engine?.releaseHost(old);old.release();old.connection.finishComposingText();old.connection.closeConnection();old.invalidatePresentation()
    }
    fun windowFocus(focused: Boolean) {
        val current=session?:return
        if (focused && this.focused() == current.window) {
            if (current.context.appManaged) engine?.bindHost(current)
        } else {
            host.inputShortcutKeys.cancel(shortcutTarget)
            engine?.releaseHost(current)
            current.release()
        }
        current.invalidatePresentation()
    }
    fun blur() {focusedField=null;val old=session;close();old?.clearFocus?.invoke()}
}

/** Coordinates belong to the source attachment, including an editor inside a nested popup. */
internal class HostEditorContext(val input: HostTextInput, val owner: WindowId, val requestFrame: () -> Unit,
    val systemKeyboard: Boolean = false, val platformSessionOwnedByParent: Boolean = false,
    val appManaged: Boolean = true, val autoShowKeyboard: Boolean = false,
    private val keyboardFocusRetained: ()->Boolean = {false},
    private val sourceCoordinates: (() -> LayoutCoordinates?)? = null) {
    val preserveSystemFocus get()=platformSessionOwnedByParent && systemKeyboard
    val preserveWindowFocus get()=preserveSystemFocus || keyboardFocusRetained()
    var cursor by mutableStateOf<RectF?>(null)
        private set
    private fun update(value: RectF?) {
        if(cursor!=value) { cursor=value; requestFrame() }
    }
    fun cursor(coordinates: LayoutCoordinates?, rect: Rect?) {
        val root=sourceCoordinates?.invoke()
        update(if(coordinates?.isAttached==true && rect!=null && (sourceCoordinates==null || root?.isAttached==true)) {
            val point=androidx.compose.ui.geometry.Offset(rect.left,rect.top)
            val origin=if(root!=null)root.localPositionOf(coordinates,point)else coordinates.positionInWindow()+point
            RectF(origin.x,origin.y,origin.x+rect.width,origin.y+rect.height)
        } else null)
    }
    fun cursor(view: android.widget.EditText) {
        val layout=view.layout ?: return
        val index=view.selectionEnd.coerceIn(0,view.length())
        val line=layout.getLineForOffset(index)
        val origin=IntArray(2).also(view::getLocationInWindow)
        val root=sourceCoordinates?.invoke()?.takeIf {it.isAttached}
        if(sourceCoordinates!=null && root==null)return
        val position=root?.positionInWindow()?:androidx.compose.ui.geometry.Offset.Zero
        val x=origin[0]-position.x+view.totalPaddingLeft+layout.getPrimaryHorizontal(index)-view.scrollX
        val y=origin[1]-position.y+view.totalPaddingTop-view.scrollY
        update(RectF(x,y+layout.getLineTop(line),x+1f,y+layout.getLineBottom(line)))
    }
}
