package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** Fixed resize-placeholder tint (RGB .48/.50/.53) owned by the app, not sampled from the scene. */
private val ShellDesktopGhostFace = Color(.48f, .50f, .53f, .58f)


/**
 * A planned target slot: the full grey face is a fixed app tint, and the label keeps design-size
 * typography/padding when the raster budget is below the design pixel density. Arrange targets use
 * [ShellDesktopCard.outlineOnly]: the same rounded outline and label without covering the body
 * behind it, so the user still reads which window the slot belongs to.
 */
@Composable
internal fun ShellDesktopGhostContent(scene: ImmersiveScene, card: ShellDesktopCard, raster: ModelHostRaster) {
    val colors = workspaceComponentColors()
    // A live title source: renaming the business window updates the label without a new plan.
    val records by scene.host.registry.windows.collectAsState()
    val title = modelWindowTitle(records, card.windowId, stringResource(R.string.model_application_window))
    val target = card.contentSize
    val outline = card.outlineOnly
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
                if (!outline) drawRoundRect(ShellDesktopGhostFace, cornerRadius = CornerRadius(outer))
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
