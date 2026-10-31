package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.window.WindowSizeBehaviors
import kotlinx.coroutines.flow.StateFlow

/** Business binding for a single content-sized companion window. */
@Composable
internal fun WindowSideControls(
    protectionEnabled: Boolean?,
    keyboardEnabled: Boolean = false,
    keyboardExpanded: Boolean = false,
    onOpenKeyboard: () -> Unit = {},
    onCloseKeyboard: () -> Unit = {},
    onKeyboardAttach: (android.view.View) -> Unit = {},
    onKeyboardDetach: (android.view.View) -> Unit = {},
    windowKey: String,
    defaultLocked: Boolean? = false,
    onLockedChanged: (Boolean) -> Unit = {},
    scrollEnabled: Boolean? = null,
    onScrollChanged: (Boolean) -> Unit = {},
    translationState: StateFlow<TranslationSidebarState>? = null,
    onOpenTranslation: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val currentKeyboardExpanded by rememberUpdatedState(keyboardExpanded)
    val activity = remember(view) { view.context.sideControlsActivity() }
    var initialized by rememberSaveable(windowKey) { mutableStateOf(false) }
    var locked by rememberSaveable(windowKey) { mutableStateOf(false) }
    val guard = remember(activity) { activity?.window?.callback?.let { WindowHandGuard(it) } }
    DisposableEffect(guard, activity) {
        val window = activity?.window
        if (window != null && guard != null) {
            window.callback = guard
            window.decorView.setTag(R.id.window_hand_guard, guard)
        }
        onDispose {
            if (window != null && guard != null) {
                guard.dispose()
                if (window.callback === guard) window.callback = guard.target
                if (window.decorView.getTag(R.id.window_hand_guard) === guard) window.decorView.setTag(R.id.window_hand_guard, null)
            }
        }
    }
    SideEffect {
        guard?.windowKey = windowKey
        if (protectionEnabled != null && defaultLocked != null) {
            if (!initialized) { locked = protectionEnabled && defaultLocked; initialized = true }
            if (!protectionEnabled) locked = false
            guard?.setEnabled(protectionEnabled)
            guard?.setLocked(protectionEnabled && locked)
            onLockedChanged(protectionEnabled && locked)
        }
    }
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val translationSettings = remember(provider) { provider.translationSettings }
    val settings by translationSettings.collectAsStateWithLifecycle(initialValue = provider.translationPreferences)
    val translationAvailable = onOpenTranslation != null && settings.enabled
    val count = (if (protectionEnabled == true) 1 else 0) + (if (scrollEnabled != null) 1 else 0) + (if (keyboardEnabled) 1 else 0) + (if (translationAvailable) 1 else 0)
    if (count == 0) return
    val translation = translationState?.collectAsStateWithLifecycle()?.value
    // Remove the entire SDK toolbar window and its UI tree while translation resizes/restores.
    if (translation?.resizing == true) return
    val placement = translationSidePlacement(translation?.occupied == true, translation?.widthDp ?: 0f)
    Augment(anchor = NormalizedPoint3D(1f, .5f, 0f), alignment = AugmentContentAlignment.CenterLeft,
        offset = DpOffset3D(placement.xDp.dp, placement.yDp.dp, placement.zDp.dp),
        rotation3D = if (placement.folded) Rotation3D(translationFoldDegrees, -RotationAxis3D.Y, NormalizedPoint3D.Left) else null,
        cornerRadius = 32.dp,
        enableMaterialBackground = false, focusable = false, windowSizeBehaviors = WindowSizeBehaviors.Adaptive) {
        PicoTheme {
            NativeWindowSidePanel(windowKey, protectionEnabled == true, locked, scrollEnabled,
                keyboardEnabled, keyboardExpanded,
                onLock = { if (guard?.enabled == true) { locked = !locked; guard.setLocked(locked) } },
                onScroll = onScrollChanged,
                onKeyboard = { if (currentKeyboardExpanded) onCloseKeyboard() else onOpenKeyboard() },
                onKeyboardAttach = onKeyboardAttach, onKeyboardDetach = onKeyboardDetach,
                placementKey = placement,
                translationOpen = translation?.visible == true, onTranslation = onOpenTranslation.takeIf { translationAvailable })
        }
    }
}

private fun Context.sideControlsActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext !== this) baseContext.sideControlsActivity() else null
    else -> null
}
