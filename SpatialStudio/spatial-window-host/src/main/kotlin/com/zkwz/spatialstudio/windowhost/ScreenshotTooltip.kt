package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties

/** One delayed hover target belongs to one editor; no framework tooltip windows. */
internal class ScreenshotTooltipState(private val canShow: () -> Boolean) {
    var target: View? by mutableStateOf(null)
        private set
    private var candidate: View? = null
    private var request: Runnable? = null
    private var closed = false

    fun bind(view: View) {
        view.tooltipText = null
        view.setOnHoverListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> arm(view)
                MotionEvent.ACTION_HOVER_EXIT -> if (candidate === view || target === view) dismiss()
            }
            false
        }
        view.setOnLongClickListener { dismiss(); show(view); true }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { if (candidate === v || target === v) dismiss() }
        })
    }
    private fun arm(view: View) {
        if (closed || candidate === view) return
        dismiss()
        candidate = view
        val task = object : Runnable {
            override fun run() {
                if (candidate === view && request === this) { request = null; show(view) }
            }
        }
        request = task
        view.postDelayed(task,ViewConfiguration.getLongPressTimeout().toLong())
    }
    private fun show(view: View) {
        if (!closed && canShow() && view.isAttachedToWindow && view.isShown && !view.contentDescription.isNullOrBlank()) {
            candidate = view
            target = view
        } else dismiss()
    }
    fun dismiss() {
        request?.let { candidate?.removeCallbacks(it) }
        request = null; candidate = null; target = null
    }
    fun dispose() { closed = true; dismiss() }
}

@Composable
internal fun ScreenshotTooltip(editor: ScreenshotEditor) {
    val target = editor.tooltip.target ?: return
    val anchor = editor.tooltipAnchor ?: return
    val density = LocalDensity.current
    val text = target.contentDescription?.toString().orEmpty()
    val style = TextStyle(color = Color.White,fontSize = 13.sp,lineHeight = 16.sp)
    val measured = rememberTextMeasurer().measure(AnnotatedString(text),style,softWrap = false,maxLines = 1).size
    val width = measured.width + with(density) { 16.dp.roundToPx() }
    val height = measured.height + with(density) { 8.dp.roundToPx() }
    val placement = screenshotTooltipPlacement(anchor,density.density,width,height)
    val position = remember(placement) { ScreenshotPanelPosition(placement) }
    // Sibling of the toolbar: the same SDK foreground depth, with no additional z elevation.
    com.pico.spatial.ui.design.windows.SpatialPopup(onDismissRequest = {},popupPositionProvider = position,
        modifier = Modifier.requiredSize(with(density) { width.toDp() },with(density) { height.toDp() }),
        cornerRadius = 4.dp,defaultMinWidth = Dp.Unspecified,defaultMinHeight = Dp.Unspecified,
        disableMaterialBackground = true,
        properties = PopupProperties(flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            inheritSecurePolicy = true,dismissOnBackPress = false,dismissOnClickOutside = false,
            excludeFromSystemGesture = false,usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        DisposableEffect(editor,view) {
            val root = view.rootView
            editor.attachTooltip(root)
            onDispose { editor.detachTooltip(root) }
        }
        Box(Modifier.fillMaxSize().background(Color(0xF0222830),RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp,vertical = 4.dp).handProtectedContent(),contentAlignment = Alignment.Center) {
            BasicText(text,style = style,maxLines = 1,softWrap = false)
        }
    }
}
