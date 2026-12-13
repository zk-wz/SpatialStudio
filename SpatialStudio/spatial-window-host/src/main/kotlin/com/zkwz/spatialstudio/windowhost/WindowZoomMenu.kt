package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

internal const val WINDOW_ZOOM_TAG = "window-zoom"

internal fun windowZoomControl(percent: Int, open: Boolean, onClick: () -> Unit) =
    NativeSideControl(WINDOW_ZOOM_TAG, open || percent != 0, R.drawable.ic_window_zoom,
        R.string.side_control_zoom_name, onClick)

@Composable
internal fun WindowZoomMenu(percent: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val values = listOf(-50, -25, 0, 25, 50)
    val geometry = sidePanelGeometry(values.size)
    // Account for the source button's 8dp inset; keep the same 8dp gap between capsules.
    val gap = with(LocalDensity.current) { 16.dp.roundToPx() }
    val position = remember(gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
                IntOffset(anchorBounds.right + gap, anchorBounds.center.y - popupContentSize.height / 2)
        }
    }
    val raster = workspaceUsesRaster()
    WorkspaceSpatialPopup(onDismissRequest = onDismiss, popupPositionProvider = position,
        properties = PopupProperties(focusable = false, dismissOnClickOutside = true,
            clippingEnabled = false, usePlatformDefaultWidth = false),
        cornerRadius = (geometry.width / 2).dp, disableMaterialBackground = true) {
        // This is a secondary tool group, not a management page or a separate card style.
        Column(Modifier.size(geometry.width.dp, geometry.height.dp)
            .then(if (raster) Modifier.workspaceWindowControlGlass() else Modifier).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (value in values) {
                val label = if (value > 0) "+$value%" else "$value%"
                NativeSideButton(NativeSideControl("window-zoom-$value", value == percent,
                    R.drawable.ic_window_zoom, R.string.side_control_zoom_name) { onSelect(value) },
                    ready = true, modifier = Modifier.size(48.dp), glass = workspaceUsesRaster(), label = label)
            }
        }
    }
}
