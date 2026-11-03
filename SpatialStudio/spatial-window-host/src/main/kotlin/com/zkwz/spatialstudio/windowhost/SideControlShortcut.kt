package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageButton

// App-owned colors explicitly requested for the transparent window controls.
internal val windowControlInactive = 0xFFFFFFFF.toInt()
internal val windowControlActive = 0xFF409CFF.toInt()

/** Shared transparent appearance: active functions use a blue icon without a filled background. */
internal open class SideControlShortcut(context: Context, controlTag: String) : ImageButton(context) {
    private var lastActive: Boolean? = null
    private var lastIcon = 0
    private var lastHint = 0
    init {
        tag = controlTag
        isFocusable = false
        isFocusableInTouchMode = false
        stateListAnimator = null
        defaultFocusHighlightEnabled = false
        val inset = (12 * resources.displayMetrics.density).toInt()
        setPadding(inset, inset, inset, inset)
    }

    protected fun setControlState(active: Boolean, icon: Int, hint: Int) {
        if (lastActive == active && lastIcon == icon && lastHint == hint) return
        lastActive = active; lastIcon = icon; lastHint = hint
        isSelected = active
        setColorFilter(if (active) windowControlActive else windowControlInactive)
        contentDescription = context.getString(hint)
        setImageResource(icon)
        updateSurface()
    }

    private fun updateSurface() {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
        }
    }
}

internal class WindowLockShortcut(context: Context) : SideControlShortcut(context, "window-hand-lock") {
    init { setLocked(false) }
    fun setLocked(locked: Boolean) = setControlState(locked,
        if (locked) R.drawable.ic_window_locked else R.drawable.ic_window_unlocked, R.string.side_control_lock_hint)
}

internal class SidePanelHandle(context: Context, val windowKey: String) : android.widget.ImageView(context) {
    var nativeControls: List<NativeSideControl> = emptyList()
    var panelOpen: Boolean = false
    var controlsReady: Boolean = false
    var revealProgress: Float = 0f
    var arrowAlpha: Float = 1f
    var committedFrames: Int = 0
    var arrowClickable: Boolean = false
    var clickExpanded: Boolean = false
    var autoCollapseAt: Long? = null
    var hoverGate: SidePanelHoverGate? = null
    var contentWidth: Int = 0
    var contentHeight: Int = 0
    var lastHoverType: String = "none"
    var lastHoverMoved: Boolean = false
    var lastHoverOverHandle: Boolean = false
    var lastHoverTime: Long = 0L
    private var panelRoot: android.view.View? = null
    init {
        tag = "window-side-arrow"
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = context.getString(R.string.side_controls_title)
        background = null
        setImageResource(R.drawable.ic_window_side_arrow)
        setColorFilter(windowControlInactive)
        val padding = (5 * resources.displayMetrics.density).toInt()
        setPadding(padding, padding, padding, padding)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        panelRoot = rootView.also { it.setTag(R.id.window_side_panel, this) }
    }
    override fun onDetachedFromWindow() {
        panelRoot?.let { if (it.getTag(R.id.window_side_panel) === this) it.setTag(R.id.window_side_panel, null) }
        panelRoot = null
        super.onDetachedFromWindow()
    }
}
