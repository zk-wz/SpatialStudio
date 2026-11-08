package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonColors
import com.pico.spatial.ui.design.ButtonDefaults

/**
 * App-owned visual tokens for the Stage-attached dock. They only choose existing PicoTheme roles:
 * the palette and typography are never replaced, and the opaque root is not claimed as system glass.
 */
internal object ShellDockAppearance {
    val RootPadding = 12.dp
    val RootCorner = 16.dp
    val SectionGap = 8.dp
    val RowGap = 6.dp
    val ListGap = 4.dp
    val ControlCorner = 10.dp
    val ChromeButtonSize = 36.dp
    val RowActionPadding = PaddingValues(horizontal = 10.dp)
    const val SurfaceAlpha = 1f
}

/**
 * The dock is a self-drawn Stage attachment with no WindowContainer glass. Its named app-owned
 * surface reads the existing light fill role at full opacity instead of imitating system material.
 */
@Composable
internal fun shellDockSurfaceColor(): Color = workspaceComponentColors().fillLight

/** Selected modes and layout policies use an explicit paired fill/foreground, never enabled=false. */
@Composable
internal fun shellDockSelectedColors(selected: Boolean): ButtonColors {
    val colors = workspaceComponentColors()
    return if (selected) ButtonDefaults.buttonColors(
        containerColor = colors.fillPrimary,
        contentColor = colors.labelPrimaryLight,
    ) else ButtonDefaults.buttonColors(
        containerColor = Color.Transparent,
        contentColor = colors.labelPrimary,
    )
}

/** Low-emphasis native button over the dock surface; hover/press still come from ModelButtonIndication. */
@Composable
internal fun shellDockQuietButtonColors(): ButtonColors {
    val colors = workspaceComponentColors()
    return ButtonDefaults.buttonColors(
        containerColor = Color.Transparent,
        contentColor = colors.labelSecondary,
    )
}

@Composable
internal fun shellDockPrimaryButtonColors(): ButtonColors {
    val colors = workspaceComponentColors()
    return ButtonDefaults.buttonColors(
        containerColor = colors.fillPrimary,
        contentColor = colors.labelPrimaryLight,
    )
}

/** Compact chrome glyphs stay readable without a persistent danger fill. */
@Composable
internal fun shellDockChromeIconColors(): ButtonColors {
    val colors = workspaceComponentColors()
    return ButtonDefaults.buttonColors(
        containerColor = Color.Transparent,
        contentColor = colors.labelPrimary,
    )
}
