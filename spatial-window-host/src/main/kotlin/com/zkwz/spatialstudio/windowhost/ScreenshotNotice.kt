package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zkwz.spatialstudio.windowhost.WorkspaceSpatialPopup as SpatialPopup
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay

/** Immediate, replaceable feedback. It never enters Android's global Toast queue. */
internal class ScreenshotNotice {
    private var label: Int? by mutableStateOf(null)
    private var message: String? by mutableStateOf(null)
    private var serial by mutableStateOf(0)
    private var rootRef: WeakReference<View>? = null
    var shownAt = 0L
        private set
    var attachedAt = 0L
        private set
    val root get() = rootRef?.get()
    val visible get() = label != null || message != null
    fun show(value: Int) { shownAt = android.os.SystemClock.elapsedRealtime(); message = null; label = value; serial++ }

    fun show(value: String) { shownAt = android.os.SystemClock.elapsedRealtime(); label = null; message = value; serial++ }

    @Composable
    fun Content(inline: Boolean = false) {
        val text = message ?: label?.let { stringResource(it) } ?: return
        val generation = serial
        LaunchedEffect(generation) { delay(1800); if (serial == generation) { label = null; message = null } }
        val density = LocalDensity.current
        val style = TextStyle(color = Color.White,fontSize = 14.sp)
        val maxWidth = (LocalView.current.rootView.width - with(density) { 56.dp.roundToPx() }).coerceAtLeast(with(density) { 160.dp.roundToPx() })
        val measured = rememberTextMeasurer().measure(AnnotatedString(text), style, maxLines = 3,
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxWidth)).size
        val width = measured.width+with(density) { 24.dp.roundToPx() }
        val height = measured.height+with(density) { 16.dp.roundToPx() }
        if (inline) {
            Box(Modifier.requiredSize(with(density) { width.toDp() },with(density) { height.toDp() })
                .background(Color(0xF0222830),RoundedCornerShape(8.dp)),contentAlignment = Alignment.Center) { // design-style: fixed-figma-color — preserve existing screenshot notice ink across modes.
                BasicText(text,style = style,maxLines = 3,overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            return
        }
        val gap = with(density) { 16.dp.roundToPx() }
        val position = remember(gap) { object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect,windowSize: IntSize,layoutDirection: LayoutDirection,popupContentSize: IntSize) =
                IntOffset((windowSize.width-popupContentSize.width)/2,windowSize.height-popupContentSize.height-gap)
        } }
        SpatialPopup(onDismissRequest = {},popupPositionProvider = position,
            modifier = Modifier.requiredSize(with(density) { width.toDp() },with(density) { height.toDp() }),
            cornerRadius = 8.dp,defaultMinWidth = Dp.Unspecified,defaultMinHeight = Dp.Unspecified,disableMaterialBackground = true,
            properties = PopupProperties(flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                inheritSecurePolicy = true,dismissOnBackPress = false,dismissOnClickOutside = false,
                excludeFromSystemGesture = false,usePlatformDefaultWidth = false)) {
            val view = LocalView.current
            DisposableEffect(view) {
                val root = view.rootView; rootRef = WeakReference(root)
                val listener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) { attachedAt = android.os.SystemClock.elapsedRealtime() }
                    override fun onViewDetachedFromWindow(v: View) = Unit
                }
                root.addOnAttachStateChangeListener(listener)
                if (root.isAttachedToWindow) attachedAt = android.os.SystemClock.elapsedRealtime()
                onDispose { root.removeOnAttachStateChangeListener(listener); if (rootRef?.get() === root) rootRef = null }
            }
            Box(Modifier.fillMaxSize().background(Color(0xF0222830),RoundedCornerShape(8.dp)),contentAlignment = Alignment.Center) { // design-style: fixed-figma-color — preserve existing screenshot notice ink across modes.
                BasicText(text, style = style, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
