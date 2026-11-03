package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zkwz.spatialstudio.windowhost.WorkspaceSpatialPopup as SpatialPopup

/** Same SDK foreground window as the player's file picker, with no parent-edge clamping. */
internal class ScreenshotPanelPosition(private val placement: ScreenshotPanelPlacement) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize) = IntOffset(placement.left, placement.top)
}

@Composable
internal fun ScreenshotControlsPanel(editor: ScreenshotEditor) {
    val placement = editor.panelPlacement
    val density = LocalDensity.current
    val position = remember(placement) { ScreenshotPanelPosition(placement) }
    SpatialPopup(onDismissRequest = {}, popupPositionProvider = position,
        modifier = Modifier.requiredSize(with(density) { placement.width.toDp() }, with(density) { placement.height.toDp() }),
        cornerRadius = 12.dp, defaultMinWidth = Dp.Unspecified, defaultMinHeight = Dp.Unspecified,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false,
            dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        DisposableEffect(editor,view) {
            val root = view.rootView
            editor.attachPanel(root)
            onDispose { editor.detachPanel(root) }
        }
        AndroidView(factory = { editor.panelView }, modifier = Modifier.fillMaxSize().handProtectedContent())
    }
    ScreenshotTooltip(editor)
}
