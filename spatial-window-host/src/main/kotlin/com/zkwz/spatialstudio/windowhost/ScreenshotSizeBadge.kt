package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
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
import com.zkwz.spatialstudio.windowhost.WorkspaceSpatialPopup as SpatialPopup

/** Passive size readout shared by snap preview, dragging and the editable selection. */
@Composable
internal fun ScreenshotSizeBadge(owner: View, crop: ScreenshotCrop, originX: Int, originY: Int,
    attach: (View) -> Unit, detach: (View) -> Unit) {
    val density = LocalDensity.current
    val text = "${crop.width} × ${crop.height}"
    val style = TextStyle(color = Color.White, fontSize = 13.sp, lineHeight = 16.sp)
    val size = rememberTextMeasurer().measure(AnnotatedString(text), style, softWrap = false, maxLines = 1).size
    val width = size.width + with(density) { 16.dp.roundToPx() }
    val height = size.height + with(density) { 8.dp.roundToPx() }
    val placement = screenshotSizeBadgePlacement(crop,originX,originY,density.density,width,height)
    val position = remember(placement) { ScreenshotPanelPosition(placement) }
    SpatialPopup(onDismissRequest = {}, popupPositionProvider = position,
        modifier = Modifier.requiredSize(with(density) { width.toDp() }, with(density) { height.toDp() }),
        cornerRadius = 0.dp, defaultMinWidth = Dp.Unspecified, defaultMinHeight = Dp.Unspecified,
        disableMaterialBackground = true,
        properties = PopupProperties(flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            inheritSecurePolicy = true, dismissOnBackPress = false, dismissOnClickOutside = false,
            excludeFromSystemGesture = false, usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        DisposableEffect(owner,view) {
            val root = view.rootView
            attach(root)
            onDispose { detach(root) }
        }
        Box(Modifier.fillMaxSize().background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 4.dp)
            .handProtectedContent(), contentAlignment = Alignment.CenterStart) {
            BasicText(text, style = style, maxLines = 1, softWrap = false)
        }
    }
}
