package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import kotlin.math.round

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
)

object WindowContainerSpecs {
    /** Default container: declared in AndroidManifest.xml meta-data (id `launcher`). */
    val LAUNCHER = WindowContainerSpec(
        containerName = "launcher",
        widthDp = 880,
        heightDp = 600,
        materialBackground = true,
        captionBarAutoHide = false,
        resizeType = ContainerResizeType.ContentMinSize,
    )

    /** Placeholder Linux content window: no guest process in Phase 1. */
    val LINUX_WINDOW = WindowContainerSpec(
        containerName = "linux-window",
        widthDp = 960,
        heightDp = 540,
        materialBackground = false,
        captionBarAutoHide = false,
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
    fun normalized(): LinuxWindowSizing {
        val fullyFixed = minWidth > 0 && minHeight > 0 &&
            minWidth == maxWidth && minHeight == maxHeight
        if (fullyFixed) {
            // xdg_toplevel min/max describe the window geometry, while the
            // first committed buffer may additionally include client-side
            // shadows/borders. PICO sizes the Android Surface itself. Using
            // the smaller geometry bounds for that Surface clips the visual
            // envelope of fixed GTK/LibreOffice dialogs. Keep the natural
            // first-buffer extent and only expand an axis to PICO's planar
            // floor; transparent clear supplies any unavoidable letterbox.
            val visualWidth = width.coerceIn(PICO_PLANAR_MIN_WIDTH, PICO_PLANAR_MAX_WIDTH)
            val visualHeight = height.coerceIn(PICO_PLANAR_MIN_HEIGHT, PICO_PLANAR_MAX_HEIGHT)
            return copy(
                width = visualWidth,
                height = visualHeight,
                minWidth = visualWidth,
                minHeight = visualHeight,
                maxWidth = visualWidth,
                maxHeight = visualHeight,
            )
        }
        val minW = minWidth.takeIf { it > 0 }?.coerceIn(PICO_PLANAR_MIN_WIDTH, PICO_PLANAR_MAX_WIDTH)
            ?: PICO_PLANAR_MIN_WIDTH
        val minH = minHeight.takeIf { it > 0 }?.coerceIn(PICO_PLANAR_MIN_HEIGHT, PICO_PLANAR_MAX_HEIGHT)
            ?: PICO_PLANAR_MIN_HEIGHT
        val maxW = maxWidth.takeIf { it > 0 }?.coerceIn(minW, PICO_PLANAR_MAX_WIDTH)
            ?: PICO_PLANAR_MAX_WIDTH
        val maxH = maxHeight.takeIf { it > 0 }?.coerceIn(minH, PICO_PLANAR_MAX_HEIGHT)
            ?: PICO_PLANAR_MAX_HEIGHT
        return copy(
            width = width.coerceIn(minW, maxW),
            height = height.coerceIn(minH, maxH),
            minWidth = minW,
            minHeight = minH,
            maxWidth = maxW,
            maxHeight = maxH,
        )
    }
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

/** Bundle keys passed through the framework's `pico_os_extra_data_bundle` extra. */
const val BUNDLE_KEY_WINDOW_ID = "window_id"
const val BUNDLE_KEY_PARENT_ID = "parent_id"
const val BUNDLE_KEY_WINDOW_WIDTH = "window_width"
const val BUNDLE_KEY_WINDOW_HEIGHT = "window_height"
const val BUNDLE_KEY_WINDOW_MIN_WIDTH = "window_min_width"
const val BUNDLE_KEY_WINDOW_MIN_HEIGHT = "window_min_height"
const val BUNDLE_KEY_WINDOW_MAX_WIDTH = "window_max_width"
const val BUNDLE_KEY_WINDOW_MAX_HEIGHT = "window_max_height"
const val BUNDLE_KEY_MEDIA_PATH = "media_path"
const val BUNDLE_KEY_MEDIA_TITLE = "media_title"

/** Framework-internal Intent extra name carrying the openWindowContainer bundle. */
const val EXTRA_DATA_BUNDLE_KEY = "pico_os_extra_data_bundle"

/** Stable business parent ID of the main window (G1 device fact). */
const val PARENT_ID_MAIN = "main"

/** Container tag format: `wl-<sessionId>-<windowId>` (protocol/control-schema/v1.md). */
fun containerTag(sessionIdRaw: String, windowIdRaw: String): String = "wl-$sessionIdRaw-$windowIdRaw"
