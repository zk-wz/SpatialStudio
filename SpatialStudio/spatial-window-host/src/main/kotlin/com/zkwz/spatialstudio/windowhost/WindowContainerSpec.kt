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

    /** Debug-only direct-to-Surface MediaCodec feasibility Gate. */
    val MEDIA_CODEC_PROBE = WindowContainerSpec(
        containerName = "media-codec-probe",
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
 * dp -> px conversion using the runtime Spatial density (SpatialAppScope.density,
 * 2.0 on device). Never use `wm density` (2.5 on device) — AGENTS.md hard rule.
 */
fun expectedPx(widthDp: Int, heightDp: Int, density: Float): IntSize =
    IntSize(round(widthDp * density).toInt(), round(heightDp * density).toInt())

/** Bundle keys passed through the framework's `pico_os_extra_data_bundle` extra. */
const val BUNDLE_KEY_WINDOW_ID = "window_id"
const val BUNDLE_KEY_PARENT_ID = "parent_id"
const val BUNDLE_KEY_MEDIA_PATH = "media_path"
const val BUNDLE_KEY_RUN_ID = "run_id"
const val BUNDLE_KEY_MEDIA_MAX_DURATION_US = "media_max_duration_us"
const val BUNDLE_KEY_MEDIA_TITLE = "media_title"

/** Framework-internal Intent extra name carrying the openWindowContainer bundle. */
const val EXTRA_DATA_BUNDLE_KEY = "pico_os_extra_data_bundle"

/** Stable business parent ID of the main window (G1 device fact). */
const val PARENT_ID_MAIN = "main"

/** Container tag format: `wl-<sessionId>-<windowId>` (protocol/control-schema/v1.md). */
fun containerTag(sessionIdRaw: String, windowIdRaw: String): String = "wl-$sessionIdRaw-$windowIdRaw"
