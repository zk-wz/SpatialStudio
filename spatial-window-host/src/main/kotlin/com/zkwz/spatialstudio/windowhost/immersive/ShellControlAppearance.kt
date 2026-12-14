package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonColors
import com.pico.spatial.ui.design.ButtonDefaults

/**
 * App-owned visual tokens for Stage controls. They only choose existing PicoTheme roles:
 * the palette and typography are never replaced, and the opaque root is not claimed as system glass.
 */
internal object ShellControlAppearance {
    val RootCorner = 16.dp
    val SectionGap = 8.dp
    val RowGap = 6.dp
    val ControlCorner = 10.dp
    val RowActionPadding = PaddingValues(horizontal = 10.dp)
}

/**
 * The self-drawn Stage control surface reads the existing light fill role at full opacity instead of imitating system material.
 */
@Composable
internal fun shellControlSurfaceColor(): Color = workspaceComponentColors().fillLight

/** Selected modes and layout policies use an explicit paired fill/foreground, never enabled=false. */
@Composable
internal fun shellControlSelectedColors(selected: Boolean): ButtonColors {
    val colors = workspaceComponentColors()
    return if (selected) ButtonDefaults.buttonColors(
        containerColor = colors.fillPrimary,
        contentColor = colors.labelPrimaryLight,
    ) else ButtonDefaults.buttonColors(
        containerColor = Color.Transparent,
        contentColor = colors.labelPrimary,
    )
}

/** Low-emphasis native button over the control surface; hover/press still come from ModelButtonIndication. */
@Composable
internal fun shellControlQuietButtonColors(): ButtonColors {
    val colors = workspaceComponentColors()
    return ButtonDefaults.buttonColors(
        containerColor = Color.Transparent,
        contentColor = colors.labelSecondary,
    )
}

@Composable
internal fun shellControlPrimaryButtonColors(): ButtonColors {
    val colors = workspaceComponentColors()
    return ButtonDefaults.buttonColors(
        containerColor = colors.fillPrimary,
        contentColor = colors.labelPrimaryLight,
    )
}
