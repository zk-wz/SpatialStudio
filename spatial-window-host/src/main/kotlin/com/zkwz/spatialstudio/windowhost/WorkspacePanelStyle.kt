package com.zkwz.spatialstudio.windowhost

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A common program for app-owned frosted panels; never samples the scene. */
internal object WorkspacePanelMaterial {
    val topTint = Color(0xE6D9E0E6) // design-style: fixed-figma-color user-requested enhanced frosted panel, upper sheen
    val middleTint = Color(0xE6CAD2DA) // design-style: fixed-figma-color user-requested enhanced frosted panel, diffuse body
    val bottomTint = Color(0xE6BFC9D2) // design-style: fixed-figma-color user-requested enhanced frosted panel, lower tint
    val managementTopTint = Color(0xE2C7CBD0) // design-style: fixed-figma-color Full Space management upper tint
    val managementMiddleTint = Color(0xE2BDC2C8) // design-style: fixed-figma-color Full Space management middle tint
    val managementBottomTint = Color(0xE2B5BBC2) // design-style: fixed-figma-color Full Space management lower tint
    // Navigation glass needs discernible frosted transmission and a light-catching edge.
    val clearGlassTopTint = Color(0x42F6FBFF) // design-style: fixed-figma-color navigation glass, upper sheen
    val clearGlassMiddleTint = Color(0x30E6EEF3) // design-style: fixed-figma-color navigation glass, translucent center
    val clearGlassBottomTint = Color(0x38CFDFEA) // design-style: fixed-figma-color navigation glass, lower sheen
    val noticeGlassTopTint = Color(0xAA263747) // design-style: fixed-figma-color system notice glass, upper sheen
    val noticeGlassMiddleTint = Color(0xA01B2936) // design-style: fixed-figma-color system notice glass, readable translucent center
    val noticeGlassBottomTint = Color(0xA5243443) // design-style: fixed-figma-color system notice glass, lower tint
    val clearGlassRimOuter = Color(0x88485C70) // design-style: fixed-figma-color navigation glass, contrasting bevel edge
    val clearGlassRimLight = Color(0xF2FFFFFF) // design-style: fixed-figma-color navigation glass, bright edge
    val clearGlassRimMiddle = Color(0xB7E4F4FF) // design-style: fixed-figma-color navigation glass, mid edge
    val clearGlassSelected = Color(0xFF79D4FF) // design-style: fixed-figma-color navigation selected state
    val clearGlassRimShade = Color(0xC2647A90) // design-style: fixed-figma-color navigation glass, shaded edge
    val shaderSource = """
        uniform float2 resolution;
        layout(color) uniform half4 topTint;
        layout(color) uniform half4 middleTint;
        layout(color) uniform half4 bottomTint;
        uniform float glassRoughness;
        uniform float glassReflection;
        half4 main(float2 pixel) {
            float y = clamp(pixel.y / resolution.y, 0.0, 1.0);
            half4 tint = y < 0.45
                ? mix(topTint, middleTint, smoothstep(0.0, 0.45, y))
                : mix(middleTint, bottomTint, smoothstep(0.45, 1.0, y));
            // Fixed local-pixel dither: no time input, textures, loops or expensive trigonometry.
            float noise = fract(52.9829189 * fract(dot(floor(pixel), float2(0.06711056, 0.00583715))));
            half3 rgb = clamp(tint.rgb + (noise - 0.5) * (1.5 / 255.0), 0.0, 1.0);
            // Only the translucent glass styles opt into larger fixed grains and a soft diagonal reflection.
            if (glassRoughness > 0.0 || glassReflection > 0.0) {
                float grain = fract(52.9829189 * fract(dot(floor(pixel / 2.0), float2(0.06711056, 0.00583715)))) - 0.5;
                float diagonal = pixel.x / resolution.x + 0.65 * y;
                float sheen = 1.0 - smoothstep(0.06, 0.32, abs(diagonal - 0.48));
                half alpha = clamp(tint.a + grain * glassRoughness + sheen * glassReflection, 0.0, 1.0);
                rgb = mix(clamp(rgb + grain * glassRoughness, 0.0, 1.0), half3(1.0), sheen * glassReflection);
                return half4(rgb * alpha, alpha);
            }
            return half4(rgb * tint.a, tint.a);
        }
    """.trimIndent()

    fun createBrush(top: Color = topTint, middle: Color = middleTint, bottom: Color = bottomTint,
        roughness: Float = 0f, reflection: Float = 0f): Brush = object : ShaderBrush() {
        private val program = RuntimeShader(shaderSource).apply {
            setColorUniform("topTint", top.toArgb())
            setColorUniform("middleTint", middle.toArgb())
            setColorUniform("bottomTint", bottom.toArgb())
            setFloatUniform("glassRoughness", roughness)
            setFloatUniform("glassReflection", reflection)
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

internal const val WORKSPACE_MANAGEMENT_CORNER_DP=20

@Composable
fun Modifier.workspaceManagementPanelBackground(shape: Shape = RoundedCornerShape(WORKSPACE_MANAGEMENT_CORNER_DP.dp)): Modifier =
    background(rememberWorkspaceManagementPanelBrush(), shape)

internal enum class WorkspaceGlassStyle { NAVIGATION, NOTICE }

/** Shared translucent frosted glass and reflective bevel; notices use a deeper readable tint. */
@Composable
internal fun Modifier.workspaceClearGlassBackground(cornerRadius: Dp, pressed: Boolean = false,
    style: WorkspaceGlassStyle = WorkspaceGlassStyle.NAVIGATION, rimScale: Float = 1f): Modifier {
    val brush = remember(style) {
        with(WorkspacePanelMaterial) {
            when (style) {
                WorkspaceGlassStyle.NAVIGATION -> createBrush(clearGlassTopTint, clearGlassMiddleTint, clearGlassBottomTint,
                    roughness = .045f, reflection = .10f)
                WorkspaceGlassStyle.NOTICE -> createBrush(noticeGlassTopTint, noticeGlassMiddleTint, noticeGlassBottomTint,
                    roughness = .045f, reflection = .10f)

            }
        }
    }
    return background(brush, RoundedCornerShape(cornerRadius)).drawWithCache {
        val outerStroke = 1.dp.toPx() * rimScale
        val stroke = 1.4.dp.toPx() * rimScale
        val inset = outerStroke + stroke / 2f
        val rim = with(WorkspacePanelMaterial) {
            val middle = if (pressed) lerp(clearGlassRimMiddle, Color.White, .35f) else clearGlassRimMiddle
            val shade = if (pressed) lerp(clearGlassRimShade, Color.White, .35f) else clearGlassRimShade
            Brush.linearGradient(0f to clearGlassRimLight, .48f to middle, 1f to shade,
                start = Offset.Zero, end = Offset(size.width, size.height))
        }
        onDrawWithContent {
            drawContent()
            // Dark outer edge and luminous inner rim remain distinguishable on both light and dark scenery.
            drawRoundRect(color = WorkspacePanelMaterial.clearGlassRimOuter,
                topLeft = Offset(outerStroke / 2f, outerStroke / 2f),
                size = Size(size.width - outerStroke, size.height - outerStroke),
                cornerRadius = CornerRadius(cornerRadius.toPx() - outerStroke / 2f), style = Stroke(outerStroke))
            drawRoundRect(brush = rim, topLeft = Offset(inset, inset),
                size = Size(size.width - 2f * inset, size.height - 2f * inset),
                cornerRadius = CornerRadius(cornerRadius.toPx() - inset), style = Stroke(stroke))
        }
    }
}


/** Both window control axes use the same glass cross-section and continuous bevel.
 * Title slices share one capsule; the side control draws the entire capsule rotated vertically. */
@Composable
internal fun Modifier.workspaceWindowControlGlass(part: ModelChromePart? = null): Modifier {
    val brush = remember {
        with(WorkspacePanelMaterial) {
            createBrush(clearGlassTopTint, clearGlassMiddleTint, clearGlassBottomTint,
                roughness = .045f, reflection = .10f)
        }
    }
    return drawWithCache {
        val width = size.width
        val height = size.height
        val fullWidth = if (part == null) height else width * ModelWindowChrome.WIDTH_DP / part.widthDp
        val fullHeight = if (part == null) width else height
        val start = if (part == null) 0f else fullWidth * part.startDp / ModelWindowChrome.WIDTH_DP
        val trailing = fullWidth - start - width
        val outerStroke = 1.dp.toPx() * ShellWindowControlAppearance.plateRimScale
        val stroke = 1.4.dp.toPx() * ShellWindowControlAppearance.plateRimScale
        val rim = with(WorkspacePanelMaterial) {
            Brush.linearGradient(0f to clearGlassRimLight, .48f to clearGlassRimMiddle, 1f to clearGlassRimShade,
                start = Offset.Zero, end = Offset(fullWidth, fullHeight))
        }
        onDrawWithContent {
            clipRect {
                if (part == null) {
                    // Same short-axis lighting as the title, with no additional dimming layer.
                    translate(top = height) {
                        rotate(-90f, pivot = Offset.Zero) {
                            inset(left = 0f, top = 0f, right = width - height, bottom = height - width) {
                                drawWindowControlGlass(brush, rim, outerStroke, stroke, shade = 0f)
                            }
                        }
                    }
                } else {
                    // Crop the complete horizontal capsule. No seam-side stroke.
                    inset(left = -start, top = 0f, right = -trailing, bottom = 0f) {
                        drawWindowControlGlass(brush, rim, outerStroke, stroke, ShellWindowControlAppearance.plateShade)
                    }
                }
            }
            drawContent()
        }
    }
}

private fun DrawScope.drawWindowControlGlass(brush: Brush, rim: Brush, outerStroke: Float,
    stroke: Float, shade: Float) {
    val radius = size.minDimension / 2f
    val rimInset = outerStroke + stroke / 2f
    drawRoundRect(brush, cornerRadius = CornerRadius(radius))
    if (shade > 0f) drawRoundRect(Color.Black.copy(alpha = shade), cornerRadius = CornerRadius(radius))
    drawRoundRect(WorkspacePanelMaterial.clearGlassRimOuter,
        topLeft = Offset(outerStroke / 2f, outerStroke / 2f),
        size = Size(size.width - outerStroke, size.height - outerStroke),
        cornerRadius = CornerRadius(radius - outerStroke / 2f), style = Stroke(outerStroke))
    drawRoundRect(rim, topLeft = Offset(rimInset, rimInset),
        size = Size(size.width - 2f * rimInset, size.height - 2f * rimInset),
        cornerRadius = CornerRadius(radius - rimInset), style = Stroke(stroke))
}
