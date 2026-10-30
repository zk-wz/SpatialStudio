package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.compose.ui.window.DialogWindowProvider

/** Only the owned companion's corner: receive touch before Compose can reset it on resize. */
internal class TranslationResizeInput(private val window: Window, private val root: View, private val density: Float,
    private val resized: (TranslationPanelSize) -> Unit) : AutoCloseable {
    private val previous = checkNotNull(window.callback)
    private var captured = false
    private var pointer = -1
    private var session: TranslationResizeSession? = null
    private var closed = false
    private val binding = object : Window.Callback by previous {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean =
            if (!closed && touch(event)) true else previous.dispatchTouchEvent(event)
    }
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = close()
    }
    init { window.callback = binding; root.addOnAttachStateChangeListener(attachment) }
    private fun touch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                captured = false; session = null; pointer = -1
                val side = 28f * density
                if (!event.x.isFinite() || !event.y.isFinite() || event.x < root.width - side || event.x >= root.width || event.y < root.height - side || event.y >= root.height ||
                    event.buttonState and (MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY) != 0) return false
                captured = true
                pointer = event.getPointerId(0)
                session = TranslationResizeSession(TranslationPanelSize(root.width / density, root.height / density),
                    event.x / density, (event.y - root.height / 2f) / density)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index >= 0) session?.move(event.getX(index) / density, (event.getY(index) - root.height / 2f) / density)?.let(resized)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val owned = captured
                captured = false; session = null; pointer = -1
                return owned
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointer) {
                val owned = captured
                session = null; pointer = -1
                return owned
            }
        }
        return captured
    }
    override fun close() {
        if (closed) return
        closed = true; captured = false; session = null; pointer = -1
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
