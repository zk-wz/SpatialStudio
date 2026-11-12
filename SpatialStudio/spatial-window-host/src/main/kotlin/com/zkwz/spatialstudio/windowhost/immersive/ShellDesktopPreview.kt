package com.zkwz.spatialstudio.windowhost

import android.graphics.Paint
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

private const val SHELL_SNAP_GRID_MIN_RADIUS_PX = 2.2f
private const val SHELL_SNAP_GRID_MAX_RADIUS_PX = 4.0f
private const val SHELL_SNAP_GRID_RADIUS_RATIO = .09f
private const val SHELL_SNAP_GRID_ALPHA = .34f
private const val SHELL_SNAP_GRID_HIGHLIGHT_ALPHA = .92f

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
                // Highlight is a colour/alpha change only. A resize must not enlarge the lattice
                // dots, even while the target span itself changes.
                val highlightRadius = radius
                var highlightTop = 0f
                var highlightBottom = 0f
                var highlightLeft = 0f
                var highlightRight = 0f
                val hasHighlight = highlight != null
                if (highlight != null) {
                    val topPx = ((heightM / 2f - highlight.topM) / heightM * size.height)
                        .coerceIn(0f, size.height)
                    val bottomM = highlight.topM - highlight.heightCells * ShellDesktopDefaults.CELL_M.toFloat()
                    val bottomPx = ((heightM / 2f - bottomM) / heightM * size.height)
                        .coerceIn(0f, size.height)
                    val leftPx = size.width / 2f + highlight.leftM / widthM * size.width
                    val rightPx = leftPx + highlight.widthCells * ShellDesktopDefaults.CELL_M.toFloat() / widthM * size.width
                    highlightTop = minOf(topPx, bottomPx)
                    highlightBottom = maxOf(topPx, bottomPx)
                    highlightLeft = leftPx.coerceIn(0f, size.width)
                    highlightRight = rightPx.coerceIn(0f, size.width)
                }
                // One cached command list: dots are submitted as two drawPoints calls per card,
                // never as entities or per-frame allocations. A null highlight keeps one batch.
                val base = ArrayList<Float>()
                val highlighted = ArrayList<Float>()
                var y = spacingY / 2f
                while (y <= size.height) {
                    var x = spacingX / 2f
                    while (x <= size.width) {
                        if (hasHighlight && y >= highlightTop && y <= highlightBottom &&
                            x >= highlightLeft && x <= highlightRight) {
                            highlighted += x
                            highlighted += y
                        } else {
                            base += x
                            base += y
                        }
                        x += spacingX
                    }
                    y += spacingY
                }
                val basePoints = base.toFloatArray()
                val highlightedPoints = highlighted.toFloatArray()
                val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = dotColor.toArgb()
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeWidth = radius * 2f
                }
                val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = highlightColor.toArgb()
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeWidth = highlightRadius * 2f
                }
                onDrawBehind {
                    drawIntoCanvas { canvas ->
                        if (basePoints.isNotEmpty()) canvas.nativeCanvas.drawPoints(basePoints, basePaint)
                        if (highlightedPoints.isNotEmpty()) canvas.nativeCanvas.drawPoints(highlightedPoints, highlightPaint)
                    }
                }
            },
    )
}
