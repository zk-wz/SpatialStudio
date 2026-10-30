package com.zkwz.spatialstudio.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import com.zkwz.spatialstudio.R
import java.lang.ref.WeakReference

/** Shell navigation uses the live, saveable navigator; no second product state or static owner. */
@Composable
internal fun BindManagementDebugNavigation(navigator: ManagementNavigator) {
    val view = LocalView.current
    DisposableEffect(view,navigator) {
        val owned = WeakReference(navigator)
        view.setTag(R.id.debug_management_navigator,owned)
        onDispose { if(view.getTag(R.id.debug_management_navigator) === owned) view.setTag(R.id.debug_management_navigator,null) }
    }
}

@Composable
internal fun BindManagementDebugSettings(select: (SettingsSection) -> Unit) {
    val view = LocalView.current
    DisposableEffect(view,select) {
        view.setTag(R.id.debug_settings_section,select)
        onDispose { if(view.getTag(R.id.debug_settings_section) === select) view.setTag(R.id.debug_settings_section,null) }
    }
}
