package com.zkwz.spatialstudio.windowhost

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/** A common program for app-owned frosted panels; never samples the scene. */
internal object WorkspacePanelMaterial {
    val topTint = Color(0xE6D9E0E6) // design-style: fixed-figma-color user-requested enhanced frosted panel, upper sheen
    val middleTint = Color(0xE6CAD2DA) // design-style: fixed-figma-color user-requested enhanced frosted panel, diffuse body
    val bottomTint = Color(0xE6BFC9D2) // design-style: fixed-figma-color user-requested enhanced frosted panel, lower tint
    val managementTopTint = Color(0xE2C7CBD0) // design-style: fixed-figma-color Full Space management upper tint
    val managementMiddleTint = Color(0xE2BDC2C8) // design-style: fixed-figma-color Full Space management middle tint
    val managementBottomTint = Color(0xE2B5BBC2) // design-style: fixed-figma-color Full Space management lower tint
    val shaderSource = """
        uniform float2 resolution;
        layout(color) uniform half4 topTint;
        layout(color) uniform half4 middleTint;
        layout(color) uniform half4 bottomTint;
        half4 main(float2 pixel) {
            float y = clamp(pixel.y / resolution.y, 0.0, 1.0);
            half4 tint = y < 0.45
                ? mix(topTint, middleTint, smoothstep(0.0, 0.45, y))
                : mix(middleTint, bottomTint, smoothstep(0.45, 1.0, y));
            // Fixed local-pixel dither: no time input, textures, loops or expensive trigonometry.
            float noise = fract(52.9829189 * fract(dot(floor(pixel), float2(0.06711056, 0.00583715))));
            half3 rgb = clamp(tint.rgb + (noise - 0.5) * (1.5 / 255.0), 0.0, 1.0);
            return half4(rgb * tint.a, tint.a);
        }
    """.trimIndent()

    fun createBrush(top: Color = topTint, middle: Color = middleTint, bottom: Color = bottomTint): Brush = object : ShaderBrush() {
        private val program = RuntimeShader(shaderSource).apply {
            setColorUniform("topTint", top.toArgb())
            setColorUniform("middleTint", middle.toArgb())
            setColorUniform("bottomTint", bottom.toArgb())
        }

        override fun createShader(size: Size): Shader {
            program.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            return program
        }
    }
}

/**
 * The common panel style for custom Canvas components, including the expanding navigation plate.
 * Each caller retains its own shader and size cache; use [workspacePanelBackground] for normal UI.
 */
@Composable
fun rememberWorkspacePanelBrush(): Brush = remember { WorkspacePanelMaterial.createBrush() }

/**
 * Draws only the shared frosted tint behind content; text, hit areas and family opacity stay intact.
 * Native window glass must be disabled before using this on a system-managed window root.
 * This style approximates frost with about 10% transmission and fixed grain, without backdrop blur.
 */
@Composable
fun Modifier.workspacePanelBackground(shape: Shape = RoundedCornerShape(20.dp)): Modifier =
    background(rememberWorkspacePanelBrush(), shape)

@Composable
internal fun rememberWorkspaceManagementPanelBrush(): Brush = remember {
    with(WorkspacePanelMaterial) { createBrush(managementTopTint, managementMiddleTint, managementBottomTint) }
}

@Composable
fun Modifier.workspaceManagementPanelBackground(shape: Shape = RoundedCornerShape(20.dp)): Modifier =
    background(rememberWorkspaceManagementPanelBrush(), shape)
