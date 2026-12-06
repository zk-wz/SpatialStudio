package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Window container configuration, centralized in one place.
 * G1 device facts: spatial density 2.0 -> 960x540dp == 1920x1080px.
 * Any size/material change here must re-run the device smoke (AGENTS.md rule).
 */
data class WindowContainerSpec(
    val containerName: String,
    val widthDp: Int,
    val heightDp: Int,
    val materialBackground: Boolean,
    val captionBarAutoHide: Boolean,
    val resizeType: ContainerResizeType,
    /** Compact Full Space Host raster density; independent of the ordinary window pose scale. */
    val contentScale: Float = 1f,
)

object WindowContainerSpecs {
    val SHARED_KEYBOARD = WindowContainerSpec(
        containerName = "shared-keyboard", widthDp = SharedKeyboardSizing.widthDp(false).toInt(), heightDp = SharedKeyboardSizing.heightDp(false).toInt(),
        materialBackground = false, captionBarAutoHide = true,
        resizeType = ContainerResizeType.ContentSize,
    )
    val TRANSLATION = WindowContainerSpec(
        containerName = "translation", widthDp = 344, heightDp = 472,
        materialBackground = false, captionBarAutoHide = false,
        resizeType = ContainerResizeType.ContentMinSize,
    )
    // Management grid: 48dp outer padding + 12dp scrollbar + n*360dp + (n-1)*16dp.
    // The exact upper widths for two/five columns are 796/1924dp; round inward.
    const val LAUNCHER_MIN_WIDTH_DP = 780
    const val LAUNCHER_MAX_WIDTH_DP = 1920
    const val LAUNCHER_MIN_HEIGHT_DP = 480
    const val LAUNCHER_MAX_HEIGHT_DP = 1080
    val SCREENSHOT_PIN = WindowContainerSpec(
        containerName = "screenshot-pin", widthDp = 640, heightDp = 400,
        materialBackground = false, captionBarAutoHide = true,
        resizeType = ContainerResizeType.ContentMinSize,
    )
    /** Default container: declared in AndroidManifest.xml meta-data (id `launcher`). */
    val LAUNCHER = WindowContainerSpec(
        containerName = "launcher",
        widthDp = 880,
        heightDp = 600,
        materialBackground = true,
        captionBarAutoHide = false,
        resizeType = ContainerResizeType.ContentSize,
    )
    /** Full Space Host diagnostic; no Shared WindowContainer is registered. */
    val HAND_GESTURE_DEBUG = WindowContainerSpec(
        containerName = "hand-gesture-debug", widthDp = 880, heightDp = 640,
        materialBackground = false, captionBarAutoHide = true,
        resizeType = ContainerResizeType.ContentMinSize,
    )
    internal val IMMERSIVE_SETTINGS = WindowContainerSpec(
        containerName = "immersive-settings", widthDp = 840, heightDp = 560,
        materialBackground = false, captionBarAutoHide = true,
        resizeType = ContainerResizeType.ContentMinSize,
    )
    internal val IMMERSIVE_MODEL_PLACEMENT = IMMERSIVE_SETTINGS.copy(containerName = "immersive-model-placement")
    internal val IMMERSIVE_WIDGETS = IMMERSIVE_SETTINGS.copy(containerName = "immersive-widgets")
    internal val NOTE_EDITOR = IMMERSIVE_SETTINGS.copy(containerName = "note-editor", widthDp = 520, heightDp = 440)
    internal val NOTE_CLIPBOARD = NOTE_EDITOR.copy(containerName = "note-clipboard", widthDp = 332)
    internal val WIDGET_TOOLS = IMMERSIVE_SETTINGS.copy(containerName = "widget-tools", widthDp = 480, heightDp = 440)
    internal val AUDIO_PLAYER = WIDGET_TOOLS.copy(heightDp = 244)
    internal val AUDIO_SETTINGS = AUDIO_PLAYER.copy(heightDp = 554)
    internal val NOTE_PAPER = IMMERSIVE_SETTINGS.copy(containerName = "note-paper", widthDp = 300, heightDp = 440)
    // Preserve the compact raster budget and original 880×600dp logical layout.
    // Spatial size comes from the common logical-unit and distance conversion.
    internal const val APP_CENTER_CONTENT_SCALE = 2f / 3f
    internal val IMMERSIVE_APP_CENTER = IMMERSIVE_SETTINGS.copy(containerName = "immersive-app-center",
        widthDp = (LAUNCHER.widthDp * APP_CENTER_CONTENT_SCALE).roundToInt(),
        heightDp = (LAUNCHER.heightDp * APP_CENTER_CONTENT_SCALE).roundToInt(),
        contentScale = APP_CENTER_CONTENT_SCALE)
    internal val IMMERSIVE_APP_CENTER_MIN_WIDTH_DP = (LAUNCHER_MIN_WIDTH_DP * APP_CENTER_CONTENT_SCALE).roundToInt()
    internal val IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP = (LAUNCHER_MIN_HEIGHT_DP * APP_CENTER_CONTENT_SCALE).roundToInt()

    /** Uniform body magnification of ordinary Full Host UI, independent of outer chrome. */
    internal const val FULL_HOST_BODY_SCALE = 1.5f
    internal fun fullHostInitialPixels(spec: WindowContainerSpec, density: Float): IntSize =
        expectedPx(spec.widthDp, spec.heightDp, density * FULL_HOST_BODY_SCALE)

    // The Full file manager historically opened at 1200×800px (600×400dp at density 2).
    internal fun fullFileManagerInitialPixels(density: Float): IntSize =
        expectedPx(FILE_MANAGER.widthDp, 400, density * FULL_HOST_BODY_SCALE)

    /**
     * Preserve the original usable logical minimum when a smaller managed/free viewport is
     * requested. All body elements still use one uniform density, never independent X/Y scales.
     */
    internal fun fullHostBodyZoom(maximumZoom: Float, sizing: LinuxWindowSizing): Float =
        minOf(maximumZoom, sizing.width.toFloat()/sizing.minWidth, sizing.height.toFloat()/sizing.minHeight)

    internal fun immersiveContentScale(containerName: String?): Float = when (containerName) {
        IMMERSIVE_APP_CENTER.containerName -> IMMERSIVE_APP_CENTER.contentScale
        IMMERSIVE_MODEL_PLACEMENT.containerName -> IMMERSIVE_MODEL_PLACEMENT.contentScale
        IMMERSIVE_WIDGETS.containerName -> IMMERSIVE_WIDGETS.contentScale
        IMMERSIVE_SETTINGS.containerName -> IMMERSIVE_SETTINGS.contentScale
        else -> 1f
    }

    /** Placeholder Linux content window: no guest process in Phase 1. */
    val LINUX_WINDOW = WindowContainerSpec(
        containerName = "linux-window",
        widthDp = 960,
        heightDp = 540,
        materialBackground = false,
        captionBarAutoHide = false,
        resizeType = ContainerResizeType.ContentMinSize,
    )

    val FILE_MANAGER = WindowContainerSpec(
        containerName = "file-manager", widthDp = 600, heightDp = 560,
        materialBackground = false, captionBarAutoHide = false,
        resizeType = ContainerResizeType.ContentMinSize,
    )

    /** Product host-decoded video Surface; controls are overlaid by its Activity. */
    val MEDIA_PLAYER = WindowContainerSpec(
        containerName = "media-player",
        widthDp = 960,
        heightDp = 540,
        materialBackground = false,
        captionBarAutoHide = true,
        resizeType = ContainerResizeType.ContentMinSize,
    )
}

/**
 * Optional transparent frame for every non-launcher window. PICO OS 6 fixes
 * the outer WindowContainer radius at 32 dp; this frame keeps rectangular app
 * content inside that clip. Zero restores the legacy edge-to-edge style.
 */
data class ChildWindowFrameConfig(
    val transparentEdgeDp: Int = DEFAULT_CHILD_WINDOW_TRANSPARENT_EDGE_DP,
) {
    init {
        require(transparentEdgeDp in 0..PICO_SYSTEM_CORNER_RADIUS_DP) {
            "transparentEdgeDp must be in 0..$PICO_SYSTEM_CORNER_RADIUS_DP"
        }
    }

    fun edgePx(spatialDensity: Float): Int =
        round(transparentEdgeDp * spatialDensity).toInt().coerceAtLeast(0)

    /**
     * Small radius of the visible child content inside the transparent frame.
     * This is intentionally independent from PICO's 32 dp outer radius: using
     * the concentric `outer - inset` radius would still look like the large
     * system corner and defeat the frame's visual purpose.
     */
    fun contentCornerRadiusPx(spatialDensity: Float): Int {
        if (transparentEdgeDp == 0) return 0
        val radiusDp = minOf(
            CHILD_WINDOW_CONTENT_CORNER_RADIUS_DP,
            PICO_SYSTEM_CORNER_RADIUS_DP - transparentEdgeDp,
        )
        return round(radiusDp * spatialDensity)
            .toInt()
            .coerceAtLeast(0)
    }
}

const val PICO_SYSTEM_CORNER_RADIUS_DP = 32
const val DEFAULT_CHILD_WINDOW_TRANSPARENT_EDGE_DP = 12
const val CHILD_WINDOW_CONTENT_CORNER_RADIUS_DP = 8

data class FramedWindowSizing(
    val content: LinuxWindowSizing,
    val container: LinuxWindowSizing,
    val edgePx: Int,
)

/**
 * Physical-pixel sizing negotiated with an xdg_toplevel. PICO's programmatic
 * resize API is pixel based on Swan; zero min/max means "unspecified" on the
 * Wayland side and is normalized to the device planar limits before use.
 */
data class LinuxWindowSizing(
    val width: Int,
    val height: Int,
    val minWidth: Int = 0,
    val minHeight: Int = 0,
    val maxWidth: Int = 0,
    val maxHeight: Int = 0,
) {
    val isFullyFixed: Boolean
        get() = minWidth > 0 && minHeight > 0 && minWidth == maxWidth && minHeight == maxHeight

    fun normalized(): LinuxWindowSizing = normalizedWithin(
        maxWidthLimit = PICO_PLANAR_MAX_WIDTH,
        maxHeightLimit = PICO_PLANAR_MAX_HEIGHT,
    )

    private fun normalizedWithin(maxWidthLimit: Int, maxHeightLimit: Int): LinuxWindowSizing {
        if (isFullyFixed) {
            // The compositor reports xdg window geometry and crops the
            // transparent client-side shadow around its buffer. Clamp that
            // visible geometry only to PICO's hard planar limits; any floor
            // padding remains transparent rather than stretched or clipped.
            val visualWidth = width.coerceIn(PICO_PLANAR_MIN_WIDTH, maxWidthLimit)
            val visualHeight = height.coerceIn(PICO_PLANAR_MIN_HEIGHT, maxHeightLimit)
            return copy(
                width = visualWidth,
                height = visualHeight,
                minWidth = visualWidth,
                minHeight = visualHeight,
                maxWidth = visualWidth,
                maxHeight = visualHeight,
            )
        }
        val minW = minWidth.takeIf { it > 0 }?.coerceIn(PICO_PLANAR_MIN_WIDTH, maxWidthLimit)
            ?: PICO_PLANAR_MIN_WIDTH
        val minH = minHeight.takeIf { it > 0 }?.coerceIn(PICO_PLANAR_MIN_HEIGHT, maxHeightLimit)
            ?: PICO_PLANAR_MIN_HEIGHT
        val maxW = maxWidth.takeIf { it > 0 }?.coerceIn(minW, maxWidthLimit)
            ?: maxWidthLimit
        val maxH = maxHeight.takeIf { it > 0 }?.coerceIn(minH, maxHeightLimit)
            ?: maxHeightLimit
        return copy(
            width = width.coerceIn(minW, maxW),
            height = height.coerceIn(minH, maxH),
            minWidth = minW,
            minHeight = minH,
            maxWidth = maxW,
            maxHeight = maxH,
        )
    }

    fun withTransparentEdge(edgePx: Int): FramedWindowSizing {
        val edge = edgePx.coerceAtLeast(0)
        val framePixels = edge * 2
        val contentMaxWidth = (PICO_PLANAR_MAX_WIDTH - framePixels)
            .coerceAtLeast(PICO_PLANAR_MIN_WIDTH)
        val contentMaxHeight = (PICO_PLANAR_MAX_HEIGHT - framePixels)
            .coerceAtLeast(PICO_PLANAR_MIN_HEIGHT)
        val content = normalizedWithin(contentMaxWidth, contentMaxHeight)
        fun framed(value: Int, maximum: Int): Int = (value + framePixels).coerceAtMost(maximum)
        val container = content.copy(
            width = framed(content.width, PICO_PLANAR_MAX_WIDTH),
            height = framed(content.height, PICO_PLANAR_MAX_HEIGHT),
            minWidth = framed(content.minWidth, PICO_PLANAR_MAX_WIDTH),
            minHeight = framed(content.minHeight, PICO_PLANAR_MAX_HEIGHT),
            maxWidth = framed(content.maxWidth, PICO_PLANAR_MAX_WIDTH),
            maxHeight = framed(content.maxHeight, PICO_PLANAR_MAX_HEIGHT),
        )
        return FramedWindowSizing(content, container, edge)
    }

    /**
     * Temporary PICO bounds used only to contain an oversized, explicitly
     * parented Wayland toplevel. A fixed root remains fixed at the temporary
     * target, while a normally resizable root only extends the overflowing
     * edge of its existing range.
     */
    fun withTransientOverflow(width: Int, height: Int): LinuxWindowSizing {
        val targetWidth = width.coerceIn(PICO_PLANAR_MIN_WIDTH, PICO_PLANAR_MAX_WIDTH)
        val targetHeight = height.coerceIn(PICO_PLANAR_MIN_HEIGHT, PICO_PLANAR_MAX_HEIGHT)
        val fixedWidth = minWidth > 0 && minWidth == maxWidth
        val fixedHeight = minHeight > 0 && minHeight == maxHeight
        return copy(
            width = targetWidth,
            height = targetHeight,
            minWidth = if (fixedWidth) targetWidth else minOf(minWidth, targetWidth),
            minHeight = if (fixedHeight) targetHeight else minOf(minHeight, targetHeight),
            maxWidth = if (fixedWidth) targetWidth else maxOf(maxWidth, targetWidth),
            maxHeight = if (fixedHeight) targetHeight else maxOf(maxHeight, targetHeight),
        )
    }
}

data class FramedContentSize(val content: IntSize, val container: IntSize, val edgePx: Int)

/** Requested media/app content pixels plus the optional transparent PICO frame. */
fun framedContentSize(width: Int, height: Int, edgePx: Int): FramedContentSize {
    val edge = edgePx.coerceAtLeast(0)
    val framePixels = edge * 2
    val content = IntSize(
        width.coerceIn(PICO_PLANAR_MIN_WIDTH, PICO_PLANAR_MAX_WIDTH - framePixels),
        height.coerceIn(PICO_PLANAR_MIN_HEIGHT, PICO_PLANAR_MAX_HEIGHT - framePixels),
    )
    return FramedContentSize(
        content = content,
        container = IntSize(content.width + framePixels, content.height + framePixels),
        edgePx = edge,
    )
}

// PICO OS 6 planar limits are physical px at Swan's spatial density 2.0.
const val PICO_PLANAR_MIN_WIDTH = 640
const val PICO_PLANAR_MIN_HEIGHT = 360
const val PICO_PLANAR_MAX_WIDTH = 5400
const val PICO_PLANAR_MAX_HEIGHT = 3600

val DEFAULT_LINUX_WINDOW_SIZING = LinuxWindowSizing(1920, 1080)

/**
 * dp -> px conversion using the runtime Spatial density (SpatialAppScope.density,
 * 2.0 on device). Never use `wm density` (2.5 on device) — AGENTS.md hard rule.
 */
fun expectedPx(widthDp: Int, heightDp: Int, density: Float): IntSize =
    IntSize(round(widthDp * density).toInt(), round(heightDp * density).toInt())

data class InitialLinuxWindowBudget(
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val transparentEdgePx: Int,
)

/** Small-font startup budget; native scales the outer size and keeps this frame fixed. */
fun initialLinuxWindowContentLimit(
    spatialDensity: Float,
    frame: ChildWindowFrameConfig = ChildWindowFrameConfig(),
): IntSize {
    require(spatialDensity.isFinite() && spatialDensity > 0f)
    val launcher = WindowContainerSpecs.LAUNCHER
    val outer = expectedPx(launcher.widthDp, launcher.heightDp, spatialDensity)
    val framePixels = frame.edgePx(spatialDensity) * 2
    return IntSize(
        (outer.width - framePixels).coerceAtLeast(1),
        (outer.height - framePixels).coerceAtLeast(1),
    )
}

/** Bundle keys passed through the framework's `pico_os_extra_data_bundle` extra. */
const val BUNDLE_KEY_WINDOW_ID = "window_id"
const val BUNDLE_KEY_WINDOW_GENERATION = "window_generation"
const val BUNDLE_KEY_WINDOW_PRESENTATION_REVISION = "window_presentation_revision"
const val BUNDLE_KEY_PARENT_ID = "parent_id"
const val BUNDLE_KEY_WINDOW_WIDTH = "window_width"
const val BUNDLE_KEY_WINDOW_HEIGHT = "window_height"
const val BUNDLE_KEY_WINDOW_MIN_WIDTH = "window_min_width"
const val BUNDLE_KEY_WINDOW_MIN_HEIGHT = "window_min_height"
const val BUNDLE_KEY_WINDOW_MAX_WIDTH = "window_max_width"
const val BUNDLE_KEY_WINDOW_MAX_HEIGHT = "window_max_height"
const val BUNDLE_KEY_TRANSPARENT_EDGE_PX = "transparent_edge_px"
const val BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX = "content_corner_radius_px"
const val BUNDLE_KEY_MEDIA_LIBRARY = "media_library"
const val BUNDLE_KEY_MEDIA_PATH = "media_path"
const val BUNDLE_KEY_MEDIA_BENCHMARK_DECODE = "media_benchmark_decode"
const val BUNDLE_KEY_MEDIA_TITLE = "media_title"

/** Framework-internal Intent extra name carrying the openWindowContainer bundle. */
const val EXTRA_DATA_BUNDLE_KEY = "pico_os_extra_data_bundle"

/** Stable business parent ID of the main window (G1 device fact). */
const val PARENT_ID_MAIN = "main"

/** Container tag format: `wl-<sessionId>-<windowId>` (protocol/control-schema/v1.md). */
fun containerTag(sessionIdRaw: String, windowIdRaw: String): String = "wl-$sessionIdRaw-$windowIdRaw"

const val BUNDLE_KEY_FILE_DIRECTORY = "file_directory"
