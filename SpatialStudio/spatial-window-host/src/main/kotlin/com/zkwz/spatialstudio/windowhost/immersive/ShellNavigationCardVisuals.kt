package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.GuestTrayItem
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.pico.spatial.ui.design.IconButtonDefaults
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun navigationRoundedOutline(width: Float, height: Float, radius: Float): List<Offset> = buildList {
    val x = width / 2f - radius
    val y = height / 2f - radius
    listOf(Offset(x, y), Offset(-x, y), Offset(-x, -y), Offset(x, -y)).forEachIndexed { corner, center ->
        for (step in 0..4) {
            val angle = (corner + step / 4.0) * Math.PI / 2.0
            add(center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius)
        }
    }
}

internal object NavigationCardGeometry {
    const val CardWidth = 74f
    const val CardHeight = 102f
    const val Corner = 11f
    val outline = Rect(-CardWidth / 2f, -CardHeight / 2f, CardWidth / 2f, CardHeight / 2f).navigationOutline()
    val collisionOutline = navigationRoundedOutline(CardWidth, CardHeight, Corner)
    val hitOutlines = listOf(collisionOutline.map {Offset(.5f+it.x/CardWidth,.5f+it.y/CardHeight)})
    private val metresPerDp get() = ShellNavigationBar.WidthMeters / ShellNavigationBar.Width.value

    fun local(point: Offset, depth: Float = 0f) = Vector3(
        (point.x - ShellNavigationBar.Width.value / 2f) * metresPerDp,
        ShellNavigationBar.SurfaceOffsetY + (ShellNavigationBar.Height.value / 2f - point.y) * metresPerDp,
        depth,
    )

    fun project(point: Vector3, eye: Vector3): Offset {
        val denominator = eye.z - point.z
        val flat = if (denominator > .01f) eye + (point - eye) * (eye.z / denominator) else point
        return Offset(flat.x / metresPerDp + ShellNavigationBar.Width.value / 2f,
            (ShellNavigationBar.SurfaceOffsetY - flat.y) / metresPerDp + ShellNavigationBar.Height.value / 2f)
    }

    fun mouseAim(eye: Vector3, point: Vector3): NavigationMouseAim? {
        val direction = point - eye
        val distance = -eye.z / direction.z
        if (!distance.isFinite() || distance <= 0f) return null
        val flat = eye + direction * distance
        val position = Offset(flat.x / metresPerDp + ShellNavigationBar.Width.value / 2f,
            (ShellNavigationBar.SurfaceOffsetY - flat.y) / metresPerDp + ShellNavigationBar.Height.value / 2f)
        return NavigationMouseAim(eye, position)
    }

    fun relative(point: Offset) = Vector3(point.x * metresPerDp, -point.y * metresPerDp, 0f)
    fun pixels(point: Vector3) = Offset(point.x / metresPerDp, -point.y / metresPerDp)

    fun containsSurface(point: Offset, size: IntSize): Boolean {
        return containsFace(Offset(point.x * CardWidth / size.width, point.y * CardHeight / size.height))
    }

    private fun containsFace(point: Offset): Boolean {
        val x = point.x
        val y = point.y
        if (x !in 0f..CardWidth || y !in 0f..CardHeight) return false
        val dx = x - x.coerceIn(Corner, CardWidth - Corner)
        val dy = y - y.coerceIn(Corner, CardHeight - Corner)
        return dx * dx + dy * dy <= Corner * Corner
    }

    fun containsCenteredFace(point: Offset) = containsFace(point + Offset(CardWidth / 2f, CardHeight / 2f))

    fun insideRoundedFace(point: Offset): Offset {
        // Keep the rise anchor clear of the upper rim throughout the forward motion.
        val inset = Offset(point.x, maxOf(point.y, 4f - CardHeight / 2f))
        val cornerCenter = Offset(
            inset.x.coerceIn(Corner - CardWidth / 2f, CardWidth / 2f - Corner),
            inset.y.coerceIn(Corner - CardHeight / 2f, CardHeight / 2f - Corner),
        )
        val delta = inset - cornerCenter
        val insetRadius = Corner - 2f
        return if (delta.getDistanceSquared() <= insetRadius * insetRadius) inset
        else cornerCenter + delta * (insetRadius / delta.getDistance())
    }
}

internal data class NavigationCardPose(val center: Offset, val yaw: Float, val roll: Float, val depth: Float = 0f) {
    val position = NavigationCardGeometry.local(center, depth)
    // Yaw around the card's own vertical axis so the midline keeps its radial tilt.
    val rotation = EulerAngles(0f, 0f, -roll).toQuat().times(EulerAngles(0f, yaw, 0f).toQuat())
    private val inverse = Quat(-rotation.x, -rotation.y, -rotation.z, rotation.w)

    fun world(point: Offset) = position + rotation.rotateVector(NavigationCardGeometry.relative(point))

    fun project(point: Offset, eye: Vector3): Offset = NavigationCardGeometry.project(world(point), eye)

    fun pointOnCard(eye: Vector3, aim: Offset): Offset? = pointOnRay(eye, NavigationCardGeometry.local(aim))

    fun pointOnRay(eye: Vector3, target: Vector3): Offset? {
        val origin = inverse.rotateVector(eye - position)
        val direction = inverse.rotateVector(target - eye)
        if (abs(direction.z) < .00001f) return null
        val distance = -origin.z / direction.z
        if (distance <= 0f) return null
        return NavigationCardGeometry.pixels(origin + direction * distance)
    }

    fun previewCorrection(eye: Vector3, aim: Offset): Offset {
        val point = pointOnCard(eye, aim) ?: return Offset.Zero
        val inside = NavigationCardGeometry.insideRoundedFace(point)
        if (inside == point) return Offset.Zero
        val target = world(inside)
        val ray = NavigationCardGeometry.local(aim) - eye
        if (abs(ray.z) < .00001f) return Offset.Zero
        val onRay = eye + ray * ((target.z - eye.z) / ray.z)
        return NavigationCardGeometry.pixels(onRay - target)
    }

    fun contains(aim: NavigationMouseAim): Boolean =
        pointOnCard(aim.eye, aim.point)?.let(NavigationCardGeometry::containsCenteredFace) == true

    fun keepingMouseAim(aim: NavigationMouseAim): NavigationCardPose {
        val correction = previewCorrection(aim.eye, aim.point)
        return if (correction == Offset.Zero) this else copy(center = center + correction)
    }
}

internal sealed interface NavigationCardKey {
    data class Window(val id: WindowId) : NavigationCardKey
    data class Background(val app: GuestTrayItem) : NavigationCardKey {
        override fun toString() = "Background(${app.id})"
    }
}

internal data class NavigationCardFace(
    val id: NavigationCardKey,
    val pose: NavigationCardPose,
    val alpha: Float,
    val entering: Boolean,
    val previewSettled: Boolean,
)
internal data class NavigationOverflowCard(val pose: NavigationCardPose, val alpha: Float)

private val navigationCardShape = RoundedCornerShape(NavigationCardGeometry.Corner.dp)

@Composable
internal fun Modifier.navigationCardSurface(pressed: Boolean = false) =
    clip(navigationCardShape).workspaceClearGlassBackground(NavigationCardGeometry.Corner.dp, pressed)

@Composable
internal fun ShellNavigationOverflowCardSurface(scene: ImmersiveScene) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, ShellNavigationBar.OVERFLOW_CARD_KEY, null, inputEnabled = false)
    ModelRasterScope(raster) {
        Box(Modifier.fillMaxSize()
            .modelOcclusionLayer(bar.visual, raster) { bar.overflowCard?.alpha ?: 0f }
            .navigationCardSurface())
    }
}

@Composable
internal fun ShellNavigationCardSurface(scene: ImmersiveScene, key: NavigationCardKey,
    appIcon: @Composable (WindowRecord?, () -> Unit) -> Unit) {
    val bar = scene.navigationBar
    val raster = rememberModelHostRaster(scene, key, null)
    val record by remember(bar, key) { derivedStateOf { bar.cardRecords[key] } }
    val requestFrame = remember(raster) { raster::requestFrame }
    val provider = scene.activity.applicationContext as SpatialWindowHostProvider
    val app = (key as? NavigationCardKey.Background)?.app
    val enabled = bar.cardInputEnabled && app?.canShow != false &&
        (!scene.onboarding.active || key is NavigationCardKey.Window && scene.onboarding.canRestoreDemo(key.id))
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val showClose by remember(bar, key) {
        // Spatial taps can arrive without any preceding hover (controller or no eye permission).
        derivedStateOf {
            !scene.onboarding.active && bar.cardInputEnabled && app?.canQuit != false &&
                (scene.host.workspace.inputSource == WorkspaceInputSource.SPATIAL || bar.hoveredCard == key)
        }
    }
    val label = navigationCardTitle(key, record)
    val inset = 4.dp
    ModelRasterScope(raster) {
        ModelPresentationFrame(key, record, showClose, enabled, pressed)
        Box(Modifier.fillMaxSize()
            .modelOcclusionLayer(bar.visual, raster, hardOcclusion = { bar.cardOcclusion[key].orEmpty() }) { bar.presentedCardFaces.firstOrNull { it.id == key }?.alpha ?: 0f }
            .navigationCardSurface(pressed)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                if (bar.cardInputEnabled(key)) when (key) {
                    is NavigationCardKey.Window -> bar.selectCard(key)
                    is NavigationCardKey.Background -> provider.backgroundApps.show(key.app)
                }
            }
            .semantics {contentDescription = label}) {
            Box(Modifier.align(Alignment.TopStart).padding(start = inset, top = inset).size(27.dp),
                contentAlignment = Alignment.Center) {
                if (app != null) provider.BackgroundAppIcon(app, requestFrame) else appIcon(record, requestFrame)
            }
            if (app != null) Text(stringResource(R.string.full_navigation_background),
                modifier = Modifier.align(Alignment.Center), color = Color.White, fontSize = 11.sp, maxLines = 1)
            if (showClose) {
                WorkspaceIconButton(onClick = { scene.closeNavigationCard(key) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = inset, end = inset).size(28.dp),
                    size = IconButtonDefaults.Small, shape = CircleShape,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Transparent,
                        contentColor = Color.White)) {
                    Icon(painterResource(R.drawable.ic_workspace_close),
                        if (app == null) stringResource(R.string.model_close) else stringResource(R.string.full_navigation_quit, app.name),
                        Modifier.size(15.dp))
                }
            }
        }
    }
}
