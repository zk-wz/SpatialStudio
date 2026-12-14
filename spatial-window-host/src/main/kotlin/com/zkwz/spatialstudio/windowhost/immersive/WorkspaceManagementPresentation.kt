package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** App-owned management button presentation, independent from Stage control actions. */
enum class WorkspaceManagementButtonTone { PRIMARY, SECONDARY, DANGER }

typealias WorkspaceManagementButton = @Composable (String, Modifier, Boolean, WorkspaceManagementButtonTone, () -> Unit) -> Unit
