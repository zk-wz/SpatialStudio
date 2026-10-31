package com.zkwz.spatialstudio.windowhost

import android.view.View

/** Composition disposal starts removal; only native detach releases the sidebar's occupied width. */
internal class TranslationPanelAttachment(private val root: View, private val lifecycle: TranslationPanelLifecycle,
    private var widthDp: Float, private val density: Float) : View.OnAttachStateChangeListener {
    private var retiring = false
    private val actualWidth get() = if (root.width > 0) root.width / density else widthDp
    private val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (root.isAttachedToWindow) lifecycle.attached(this, actualWidth)
    }
    private fun stop() { root.removeOnAttachStateChangeListener(this); root.removeOnLayoutChangeListener(layout) }
    fun start() {
        root.addOnAttachStateChangeListener(this)
        root.addOnLayoutChangeListener(layout)
        if (root.isAttachedToWindow) onViewAttachedToWindow(root)
    }
    fun width(value: Float) {
        widthDp = value
        if (root.isAttachedToWindow && !retiring) lifecycle.attached(this, actualWidth)
    }
    override fun onViewAttachedToWindow(view: View) { if (!retiring) lifecycle.attached(this, actualWidth) }
    override fun onViewDetachedFromWindow(view: View) {
        lifecycle.detached(this)
        if (retiring) stop()
    }
    fun retire() {
        retiring = true
        if (!root.isAttachedToWindow) { lifecycle.detached(this); stop() }
    }
}
