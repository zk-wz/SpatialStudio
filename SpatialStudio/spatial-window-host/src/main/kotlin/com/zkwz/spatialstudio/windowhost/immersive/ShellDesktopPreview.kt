package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** A management selection retains its title and dimensions over the common preview tint. */
@Composable
internal fun ShellDesktopGhostContent(scene: ImmersiveScene, card: ShellDesktopCard, raster: ModelHostRaster) {
    val colors = workspaceComponentColors()
    // A live title source: renaming the business window updates the label without a new plan.
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val title = modelWindowTitle(records, card.windowId, stringResource(R.string.model_application_window))
    val target = card.contentSize
    val baseDensity = LocalDensity.current
    val scale = card.size.width / (card.widthM * scene.defaultPixelsPerMeter())
    val density = remember(baseDensity, scale) { Density(baseDensity.density * scale, baseDensity.fontScale) }
    val border = maxOf(1f, with(density) { 1.dp.toPx() })
    // The face and its rim share one design radius. The raster can be downscaled for its budget, so
    // convert the radius through the same density instead of assuming texture pixels.
    val radius = with(density) { ShellControlAppearance.RootCorner.toPx() }
    Box(
        Modifier.fillMaxSize().modelOcclusionLayer(card.occlusion, raster) { 1f }
            .drawBehind {
                val outer = minOf(radius, minOf(size.width, size.height) / 2f)
                val appearance = ShellPreviewAppearance
                val glassBorder = border * appearance.rimWidthScale
                drawRoundRect(Brush.verticalGradient(listOf(appearance.fillTop(ShellPreviewFace.LANDING),
                    appearance.fillBottom(ShellPreviewFace.LANDING))), cornerRadius = CornerRadius(outer))
                inset(glassBorder * .5f) {
                    drawRoundRect(appearance.darkRim.copy(alpha = .40f), cornerRadius = CornerRadius(maxOf(0f, outer - glassBorder * .5f)),
                        style = Stroke(glassBorder))
                }
                inset(glassBorder * 1.5f) {
                    val innerRadius = CornerRadius(maxOf(0f, outer - glassBorder * 1.5f))
                    drawRoundRect(appearance.rim.copy(alpha = appearance.rimAlpha), cornerRadius = innerRadius, style = Stroke(glassBorder))
                    val length = minOf(size.width, size.height) * .09f
                    val color = appearance.corner.copy(alpha = appearance.cornerAlpha)
                    // Short highlighted segments sit inside the same rounded boundary.
                    val insetX = innerRadius.x
                    listOf(0f, size.height).forEach { y ->
                        drawLine(color, Offset(insetX, y), Offset(insetX + length, y), glassBorder)
                        drawLine(color, Offset(size.width - insetX - length, y), Offset(size.width - insetX, y), glassBorder)
                    }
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
