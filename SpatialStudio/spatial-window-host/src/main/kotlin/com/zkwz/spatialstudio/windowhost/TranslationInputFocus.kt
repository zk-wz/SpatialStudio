package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import java.lang.ref.WeakReference

/** A UI owner, never a retained model, holds the editor focus endpoint. */
internal class TranslationInputController {
    private var endpoint = WeakReference<TranslationInputFocus>(null)
    private var blocked = false
    fun bind(value: TranslationInputFocus) { endpoint = WeakReference(value) }
    fun unbind(value: TranslationInputFocus) { if (endpoint.get() === value) endpoint.clear() }
    fun allowFocus() { blocked = false }
    fun request(value: TranslationInputFocus, token: Long) { value.request(token, !blocked) }
    fun blur() { blocked = true; endpoint.get()?.blur() }
}

/** One explicit shortcut, one editor focus request. Text/layout changes never steal focus again. */
internal class TranslationInputFocus(private val view: EditText) : View.OnAttachStateChangeListener,
    ViewTreeObserver.OnWindowFocusChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
    private var requested = 0L
    private var completed = 0L
    private var observer: ViewTreeObserver? = null
    private val attempt = Runnable {
        if (requested != 0L && requested != completed && view.isAttachedToWindow && view.isShown && (view.hasWindowFocus() || (view as? HostPcEditText)?.hostEditor?.preserveWindowFocus==true) && view.requestFocus()) {
            view.isCursorVisible = true
            view.setSelection(view.length())
            completed = requested
        }
    }
    init {
        view.addOnAttachStateChangeListener(this)
        if (view.isAttachedToWindow) onViewAttachedToWindow(view)
    }
    fun request(token: Long, allowed: Boolean = true) {
        if (requested == token) return
        requested = token
        if (allowed) schedule() else completed = token
    }
    private fun schedule() { view.removeCallbacks(attempt); view.post(attempt) }
    fun blur() {
        completed = requested
        view.removeCallbacks(attempt)
        view.clearFocus()
        view.isCursorVisible = false
        (view as? HostPcEditText)?.keyboard?.releaseEditor(view)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if(hasFocus)schedule()
        else if((view as? HostPcEditText)?.hostEditor?.preserveWindowFocus!=true)blur()
    }
    override fun onGlobalLayout() { if (requested != 0L && requested != completed) schedule() }
    override fun onViewAttachedToWindow(v: View) {
        observer = view.viewTreeObserver.also {
            it.addOnWindowFocusChangeListener(this)
            it.addOnGlobalLayoutListener(this)
        }
        schedule()
    }
    override fun onViewDetachedFromWindow(v: View) {
        view.removeCallbacks(attempt)
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnWindowFocusChangeListener(this)
            it.removeOnGlobalLayoutListener(this)
        }
        observer = null
    }
    fun dispose() { onViewDetachedFromWindow(view); view.removeOnAttachStateChangeListener(this) }
}
