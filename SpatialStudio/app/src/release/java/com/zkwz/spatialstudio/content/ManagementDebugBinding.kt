package com.zkwz.spatialstudio.content

import androidx.compose.runtime.Composable

@Composable
internal fun BindManagementDebugNavigation(navigator: ManagementNavigator) = Unit

@Composable
internal fun BindManagementDebugSettings(select: (SettingsSection) -> Unit) = Unit
