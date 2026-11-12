package com.zkwz.spatialstudio.windowhost

import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** Fixed resize-placeholder tint (RGB .48/.50/.53) owned by the app, not sampled from the scene. */
private val ShellDesktopGhostFace = Color(.48f, .50f, .53f, .58f)

private const val SHELL_SNAP_GRID_MIN_RADIUS_PX = .8f
private const val SHELL_SNAP_GRID_MAX_RADIUS_PX = 1.3f
private const val SHELL_SNAP_GRID_RADIUS_RATIO = .04f
private const val SHELL_SNAP_GRID_ALPHA = .28f
private const val SHELL_SNAP_GRID_HIGHLIGHT_ALPHA = .85f

private const val SHELL_SNAP_GRID_SHADER = """
uniform float2 spacing;
uniform float2 phase;
uniform float radius;
uniform float2 highlightMin;
uniform float2 highlightMax;
uniform half4 dotColor;
uniform half4 highlightColor;
uniform float highlightRadius;
half4 main(float2 p) {
    float2 cell = mod(p - phase + spacing * .5, spacing) - spacing * .5;
    float d = length(cell);
    float base = dotColor.a * (1.0 - smoothstep(radius - .5, radius + .5, d));
    float2 center = p - cell;
    float inRect = step(highlightMin.x, center.x) * step(center.x, highlightMax.x) *
                   step(highlightMin.y, center.y) * step(center.y, highlightMax.y);
    float hl = inRect * highlightColor.a * (1.0 - smoothstep(highlightRadius - .5, highlightRadius + .5, d));
    float alpha = max(base, hl);
    half3 rgb = mix(dotColor.rgb, highlightColor.rgb, step(base, hl));
    return half4(rgb * alpha, alpha);
}
"""

/**
 * A planned target slot: the full grey face is a fixed app tint, and the label keeps design-size
 * typography/padding when the raster budget is below the design pixel density.
 */
@Composable
internal fun ShellDesktopGhostContent(scene: ImmersiveScene, card: ShellDesktopCard, raster: ModelHostRaster) {
    val colors = workspaceComponentColors()
    val title = shellWindowTitle(scene, card.windowId, stringResource(R.string.model_application_window))
    val target = card.contentSize
    val baseDensity = LocalDensity.current
    val scale = card.size.width / (card.widthM * scene.defaultPixelsPerMeter())
    val density = remember(baseDensity, scale) { Density(baseDensity.density * scale, baseDensity.fontScale) }
    val border = maxOf(1f, with(density) { 1.dp.toPx() })
    // The face and its rim share one design radius. The raster can be downscaled for its budget, so
    // convert the radius through the same density instead of assuming texture pixels.
    val radius = with(density) { ShellDockAppearance.RootCorner.toPx() }
    val boundary = colors.labelPrimary.copy(alpha = .55f)
    Box(
        Modifier.fillMaxSize().modelOcclusionLayer(card.occlusion, raster) { 1f }
            .drawBehind {
                val outer = minOf(radius, minOf(size.width, size.height) / 2f)
                drawRoundRect(ShellDesktopGhostFace, cornerRadius = CornerRadius(outer))
                // Same centre and inset as the face, so the rim never leaves the rounded outline.
                inset(border * .5f) {
                    drawRoundRect(boundary, topLeft = Offset.Zero, size = size,
                        cornerRadius = CornerRadius(maxOf(0f, outer - border * .5f)), style = Stroke(border))
                }
            },
        contentAlignment = Alignment.TopStart,
    ) {
        CompositionLocalProvider(LocalDensity provides density) {
            Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.TopStart) {
                Column(
                    Modifier.workspacePanelBackground(RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(title, style = PicoTheme.typography.titleSmall, color = colors.labelPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${target.width} × ${target.height}", style = PicoTheme.typography.bodySmall,
                        color = colors.labelSecondary, maxLines = 1)
                }
            }
        }
    }
}

/**
 * A transparent, input-free dot lattice aligned to the real .04 m snap cells. The phase anchors
 * the first cell centre to the card's top-left, so the dots stay fixed while the column resizes.
 * Only the target span is drawn brighter; no per-dot entity or per-frame CPU loop exists.
 */
@Composable
internal fun ShellSnapGridContent(card: ShellDesktopCard, raster: ModelHostRaster) {
    val colors = workspaceComponentColors()
    val dotColor = colors.labelSecondary.copy(alpha = SHELL_SNAP_GRID_ALPHA)
    val highlightColor = colors.labelPrimary.copy(alpha = SHELL_SNAP_GRID_HIGHLIGHT_ALPHA)
    val highlight = card.gridHighlight
    val widthM = card.widthM
    val heightM = card.heightM
    ModelPresentationFrame(highlight, widthM, heightM)
    Box(
        Modifier.fillMaxSize().modelOcclusionLayer(card.occlusion, raster) { 1f }
            .drawWithCache {
                val spacingX = ShellDesktopDefaults.CELL_M.toFloat() * size.width / widthM
                val spacingY = ShellDesktopDefaults.CELL_M.toFloat() * size.height / heightM
                val radius = (minOf(spacingX, spacingY) * SHELL_SNAP_GRID_RADIUS_RATIO)
                    .coerceIn(SHELL_SNAP_GRID_MIN_RADIUS_PX, SHELL_SNAP_GRID_MAX_RADIUS_PX)
                val highlightRadius = (radius * 1.8f).coerceIn(1.2f, 2.4f)
                val highlightMin: Offset
                val highlightMax: Offset
                if (highlight == null) {
                    highlightMin = Offset.Zero
                    highlightMax = Offset(-1f, -1f)
                } else {
                    val topPx = ((heightM / 2f - highlight.topM) / heightM * size.height)
                        .coerceIn(0f, size.height)
                    val bottomM = highlight.topM - highlight.heightCells * ShellDesktopDefaults.CELL_M.toFloat()
                    val bottomPx = ((heightM / 2f - bottomM) / heightM * size.height)
                        .coerceIn(0f, size.height)
                    highlightMin = Offset(0f, minOf(topPx, bottomPx))
                    highlightMax = Offset(size.width, maxOf(topPx, bottomPx))
                }
                // One cached GPU dot field: no per-dot allocations, CPU loop or empty-budget fallback.
                val shader = RuntimeShader(SHELL_SNAP_GRID_SHADER).apply {
                    setFloatUniform("spacing", spacingX, spacingY)
                    setFloatUniform("phase", spacingX / 2f, spacingY / 2f)
                    setFloatUniform("radius", radius)
                    setFloatUniform("highlightMin", highlightMin.x, highlightMin.y)
                    setFloatUniform("highlightMax", highlightMax.x, highlightMax.y)
                    setFloatUniform("highlightRadius", highlightRadius)
                    setColorUniform("dotColor", dotColor.toArgb())
                    setColorUniform("highlightColor", highlightColor.toArgb())
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
                onDrawBehind {
                    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
                }
            },
    )
}
