package com.zkwz.spatialstudio.windowhost

import android.view.View
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.pico.spatial.ui.design.windows.SpatialPopup

/** Native foreground window retained until its content finishes the closing transition. */
@Composable
fun WorkspaceAnimatedPopup(
    visible: Boolean,
    onDismiss: () -> Unit,
    position: PopupPositionProvider,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    properties: PopupProperties,
    disableMaterialBackground: Boolean = true,
    onAttach: (View) -> Unit = {},
    onDetach: (View) -> Unit = {},
    content: @Composable () -> Unit,
) {
    if (LocalModelPanelContext.current != null) {
        if (visible) WorkspaceSpatialPopup(onDismissRequest=onDismiss,modifier=modifier,popupPositionProvider=position,
            cornerRadius=cornerRadius,properties=properties,disableMaterialBackground=disableMaterialBackground) {
            val root = LocalView.current
            DisposableEffect(root) { onAttach(root); onDispose { onDetach(root) } }
            content()
        }
        return
    }
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    val shift = with(LocalDensity.current) { 6.dp.roundToPx() }
    if (state.currentState || state.targetState || !state.isIdle) {
        SpatialPopup(onDismissRequest = { if (visible) onDismiss() }, modifier = modifier,
            popupPositionProvider = position, cornerRadius = cornerRadius, disableMaterialBackground = disableMaterialBackground,
            defaultMinWidth = Dp.Unspecified, defaultMinHeight = Dp.Unspecified,
            properties = PopupProperties(focusable = visible && properties.focusable,
                dismissOnBackPress = properties.dismissOnBackPress, dismissOnClickOutside = properties.dismissOnClickOutside,
                securePolicy = properties.securePolicy, excludeFromSystemGesture = properties.excludeFromSystemGesture,
                clippingEnabled = properties.clippingEnabled, usePlatformDefaultWidth = properties.usePlatformDefaultWidth)) {
            val root = LocalView.current.rootView
            DisposableEffect(root) { onAttach(root); onDispose { onDetach(root) } }
            // Debug inspection reads only phase/progress; never records input or file contents.
            DisposableEffect(root, state) {
                root.setTag(R.id.file_popup_motion, state)
                onDispose { if (root.getTag(R.id.file_popup_motion) === state) root.setTag(R.id.file_popup_motion, null) }
            }
            AnimatedVisibility(visibleState = state,
                enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = .85f, stiffness = 500f), initialScale = .96f,
                    transformOrigin = TransformOrigin(.5f,.15f)) + slideInVertically(tween(160)) { shift },
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = .98f,
                    transformOrigin = TransformOrigin(.5f,.15f)) + slideOutVertically(tween(120)) { shift / 2 }) {
                Box(Modifier.pointerInput(visible) {
                    if (!visible) awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                }) { content() }
            }
        }
    }
}
