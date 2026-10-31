package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class TranslationSidebarState(val visible: Boolean = false, val occupied: Boolean = false, val widthDp: Float = 320f,
    val resizing: Boolean = false)

/** The sidebar must respect actual window occupancy, including an outgoing native window. */
internal class TranslationPanelLifecycle {
    private val windows = mutableMapOf<Any, Float>()
    private val resizing = mutableSetOf<Any>()
    private var requested = false
    private var width = 320f
    private var closed = false
    private val mutable = MutableStateFlow(TranslationSidebarState())
    val state = mutable.asStateFlow()
    fun request(visible: Boolean, widthDp: Float) {
        if (closed) return
        requested = visible
        if (visible) width = widthDp
        publish()
    }
    fun attached(token: Any, widthDp: Float) {
        if (closed) return
        windows[token] = widthDp
        publish()
    }
    fun detached(token: Any) { windows.remove(token); publish() }
    fun resizing(token: Any, active: Boolean) {
        if (closed) return
        if (active) resizing.add(token) else resizing.remove(token)
        publish()
    }
    fun close() { closed = true; requested = false; windows.clear(); resizing.clear(); publish() }
    private fun publish() {
        val active = resizing.isNotEmpty()
        val actual = windows.values.maxOrNull() ?: if (requested) width else 320f
        mutable.value = TranslationSidebarState(requested, requested || windows.isNotEmpty(),
            if (active) mutable.value.widthDp else actual, active)
    }
}
