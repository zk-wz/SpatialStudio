package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt

/** App-owned gesture only; Augment Adaptive owns all native sizing and layout attributes. */
internal class TranslationResizeInput(private val window: Window, private val root: View, private val density: Float,
    private val enabled: () -> Boolean = { true },
    private val started: (TranslationPanelSize) -> Unit,
    private val previewed: (TranslationPanelSize) -> Unit,
    private val cancelled: (TranslationPanelSize) -> Unit,
    private val resized: (TranslationPanelSize) -> Unit) : AutoCloseable {
    private val previous = checkNotNull(window.callback)
    private var captured = false
    private var pointer = -1
    private var session: TranslationResizeSession? = null
    private var initial: TranslationPanelSize? = null
    private var target: TranslationPanelSize? = null
    private var framePending = false
    private var previewPosted = false
    private var closed = false
    private val previewFrame = Runnable {
        previewPosted = false
        if (!closed && captured) target?.let(previewed)
    }
    private fun schedulePreview() {
        if (!previewPosted) { previewPosted = true; root.postOnAnimation(previewFrame) }
    }
    private fun clearPreview() { root.removeCallbacks(previewFrame); previewPosted = false }
    private val binding = object : Window.Callback by previous {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean =
            if (!closed && touch(event)) true else previous.dispatchTouchEvent(event)
    }
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = close()
    }
    init {
        window.callback = binding
        root.addOnAttachStateChangeListener(attachment)
    }
    private fun touch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (captured) return true
                if (framePending || !enabled()) return false
                val bounds = root.findViewWithTag<View>("translation-resize-root")
                    ?.getTag(R.id.translation_resize_bounds) as? android.graphics.RectF ?: return false
                if (!event.x.isFinite() || !event.y.isFinite() || !bounds.contains(event.x, event.y) ||
                    event.buttonState and (MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY) != 0) return false
                val size = TranslationPanelSize(root.width / density, root.height / density)
                captured = true
                pointer = event.getPointerId(0)
                initial = size; target = size
                session = TranslationResizeSession(size, event.x / density, event.y / density, event.eventTimeNanos)
                started(size)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (captured) {
                val index = event.findPointerIndex(pointer)
                if (index >= 0) move(event, index)
            }
            MotionEvent.ACTION_UP -> if (captured) {
                val index = event.findPointerIndex(pointer)
                if (index >= 0) move(event, index)
                finish(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (captured) { finish(true); return true }
            MotionEvent.ACTION_POINTER_UP -> if (captured && event.getPointerId(event.actionIndex) == pointer) {
                move(event, event.actionIndex)
                finish(false)
                return true
            }
        }
        return captured
    }
    private fun move(event: MotionEvent, index: Int) {
        val x = event.getX(index) / density
        // Set the bottom edge from the event's own local sample and the fixed grab
        // inset. Do not feed display coordinates or a newer layout height back in.
        val y = event.getY(index) / density
        if (!x.isFinite() || !y.isFinite()) return
        session?.move(x, y, event.eventTimeNanos)?.let { size ->
            val pixels = TranslationPanelSize((size.width * density).roundToInt() / density,
                (size.height * density).roundToInt() / density)
            if (pixels != target) { target = pixels; schedulePreview() }
        }
    }
    private fun finish(aborted: Boolean) {
        val size = target
        val origin = initial
        clearPreview()
        captured = false; session = null; pointer = -1; target = null; initial = null
        framePending = true
        if (origin == null) { framePending = false; return }
        if (aborted || size == null || size == origin) cancelled(origin) else resized(size)
    }
    fun cancelGesture() {
        clearPreview()
        captured = false; session = null; pointer = -1; target = null; initial = null
        framePending = false
    }
    fun frameCommitted() { if (!closed) framePending = false }
    /** A failed resize must still consume the held gesture's tail, never click the live UI. */
    fun frameFailed() {
        clearPreview()
        framePending = false; session = null; initial = null; target = null
    }
    override fun close() {
        if (closed) return
        closed = true
        cancelGesture()
        root.removeOnAttachStateChangeListener(attachment)
        if (window.callback === binding) window.callback = previous
    }
}

/** Public AndroidX dialog-window contract also implemented by Spatial SDK 6.1.9's dialog layout. */
internal fun translationDialogWindow(view: View): Window {
    var current: View? = view
    while (current != null) {
        (current as? DialogWindowProvider)?.let { return it.window }
        current = current.parent as? View
    }
    error("Translation panel must belong to its SDK dialog window")
}
