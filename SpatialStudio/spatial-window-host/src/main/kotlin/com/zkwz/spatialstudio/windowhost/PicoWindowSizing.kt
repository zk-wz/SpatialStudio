@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.os.Bundle
import com.pico.spatial.core.container.Form
import com.pico.spatial.core.container.SpatialContainerManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/** PICO-only adapter for one custom-Activity WindowContainer instance. */
internal class PicoWindowSizing(
    activity: Activity,
    private val windowId: WindowId,
    private val sizingState: LinuxWindowSizingState,
    transparentEdgePx: Int,
    private val displayBounds: () -> LinuxWindowSizing? = { null },
) {
    private val sizing get() = sizingState.effective
    private val framedSizing get() = displayBounds()?.withTransparentEdge(0)
        ?: sizingState.displaySizing(sizing).withTransparentEdge(transparentEdgePx)
    val displayFrameSize get() = androidx.compose.ui.unit.IntSize(framedSizing.container.width, framedSizing.container.height)
    private val transparentEdgePx = transparentEdgePx
    private val containerId: Int?
    private var boundaryApplied = false
    private var interactiveBoundaryApplied = false

    init {
        containerId = runCatching { retrievePicoContainerId(activity) }
            .onFailure { logFailure("retrieve", it) }
            .getOrNull()

        containerId?.let { id ->
            active[windowId.raw] = WeakReference(this)
            if (displayBounds() != null) {
                applyBoundary(id, "display_bounds")
                return@let
            }
            runCatching {
                SpatialContainerManager.resizeWindowContainer(
                    id,
                    framedSizing.container.width,
                    framedSizing.container.height,
                )
            }.onFailure { logFailure("initial_resize", it) }
        }
    }

    /**
     * Product-facing resize request. [transientOverflow] is reserved for the
     * compositor's explicit-parent child containment path; ordinary client
     * or user resizes remain constrained by the xdg_toplevel bounds.
     */
    fun requestResize(width: Int, height: Int, transientOverflow: Boolean): Boolean {
        val id = containerId ?: return false
        val frame = framedSizing
        val requested = framedContentSize(frame.content.width, frame.content.height, frame.edgePx)
        if (!applyBoundary(id, if (transientOverflow) "transient_resize" else "client_resize")) return false
        return runCatching {
            SpatialContainerManager.resizeWindowContainer(
                id,
                requested.container.width,
                requested.container.height,
            )
            StructuredLog.event(
                LogLevel.INFO,
                Component.WINDOW_HOST,
                Events.SURFACE_CHANGED,
                windowId = windowId.raw,
                fields = mapOf(
                    "state" to "resize_requested",
                    "containerId" to id.toString(),
                    "requestedContentSize" to "${requested.content.width}x${requested.content.height}",
                    "requestedContainerSize" to
                        "${requested.container.width}x${requested.container.height}",
                    "sourceRequestSize" to "${width}x$height",
                    "transientOverflow" to transientOverflow.toString(),
                    "transparentEdgePx" to requested.edgePx.toString(),
                ),
            )
            true
        }.onFailure { logFailure("resize", it) }.getOrDefault(false)
    }

    fun release() {
        active.computeIfPresent(windowId.raw) { _, reference ->
            if (reference.get() === this) null else reference
        }
    }

    private fun updateSizing() {
        boundaryApplied = false
        interactiveBoundaryApplied = false
        containerId?.let { applyBoundary(it, "natural_size") }
    }

    /** Apply boundaries only after the initial resize has reached the Surface. */
    fun onSurfaceSize(width: Int, height: Int) {
        val id = containerId ?: return
        if (boundaryApplied || displayBounds() == null && (width != sizing.width || height != sizing.height)) return
        applyBoundary(id, "surface_size")
    }

    /** Reassert after the PICO container is fully interactive to close the
     * startup race where an early boundary update can retain default bounds. */
    fun onContainerInteractive() {
        val id = containerId ?: return
        if (interactiveBoundaryApplied) return
        interactiveBoundaryApplied = applyBoundary(id, "container_interactive")
    }

    private fun applyBoundary(
        id: Int,
        source: String,
        bounds: FramedWindowSizing = framedSizing,
    ): Boolean = runCatching {
        SpatialContainerManager.setWindowContainerBoundary(
            id,
            Form.PLANAR,
            bounds.container.minWidth,
            bounds.container.maxWidth,
            bounds.container.minHeight,
            bounds.container.maxHeight,
            0,
            0,
        )
        boundaryApplied = true
        StructuredLog.event(
            LogLevel.INFO,
            Component.WINDOW_HOST,
            Events.SURFACE_CHANGED,
            windowId = windowId.raw,
            fields = mapOf(
                "state" to "constraints_applied",
                "source" to source,
                "containerId" to id.toString(),
                "contentMinSize" to "${bounds.content.minWidth}x${bounds.content.minHeight}",
                "contentMaxSize" to "${bounds.content.maxWidth}x${bounds.content.maxHeight}",
                "containerMinSize" to
                    "${bounds.container.minWidth}x${bounds.container.minHeight}",
                "containerMaxSize" to
                    "${bounds.container.maxWidth}x${bounds.container.maxHeight}",
                "transparentEdgePx" to framedSizing.edgePx.toString(),
            ),
        )
        true
    }.onFailure { logFailure("constraints", it) }.getOrDefault(false)

    private fun logFailure(operation: String, error: Throwable) {
        StructuredLog.event(
            LogLevel.WARN,
            Component.WINDOW_HOST,
            Events.SURFACE_CHANGED,
            windowId = windowId.raw,
            fields = mapOf(
                "state" to "pico_window_sizing_failed",
                "operation" to operation,
                "detail" to (error.message ?: error.javaClass.simpleName),
            ),
        )
    }

    companion object {
        private val active = ConcurrentHashMap<String, WeakReference<PicoWindowSizing>>()

        fun updateSizing(windowId: WindowId) {
            active[windowId.raw]?.get()?.updateSizing()
        }

        fun requestResize(
            windowId: WindowId,
            width: Int,
            height: Int,
            transientOverflow: Boolean,
        ): Boolean {
            val sizing = active[windowId.raw]?.get()
            if (sizing == null) {
                active.remove(windowId.raw)
                return false
            }
            return sizing.requestResize(width, height, transientOverflow)
        }
    }
}

/** Resolves the transient PICO container id for immediate SDK calls; never persist this id. */
internal fun retrievePicoContainerId(activity: Activity): Int {
    val container = Class.forName("com.pico.spatial.core.container.ContextExtKt")
        .getMethod("retrieveSpatialContainer", Activity::class.java)
        .invoke(null, activity)
        ?: error("PICO returned no SpatialContainer")
    return container.javaClass
        .getMethod("getContainerId\$spatialsdk_core_core")
        .invoke(container) as Int
}

internal fun bundleWindowSizing(bundle: Bundle?, defaultWidth: Int = 1920, defaultHeight: Int = 1080): LinuxWindowSizing = LinuxWindowSizing(
    width = bundle?.getInt(BUNDLE_KEY_WINDOW_WIDTH, defaultWidth) ?: defaultWidth,
    height = bundle?.getInt(BUNDLE_KEY_WINDOW_HEIGHT, defaultHeight) ?: defaultHeight,
    minWidth = bundle?.getInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, 0) ?: 0,
    minHeight = bundle?.getInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, 0) ?: 0,
    maxWidth = bundle?.getInt(BUNDLE_KEY_WINDOW_MAX_WIDTH, 0) ?: 0,
    maxHeight = bundle?.getInt(BUNDLE_KEY_WINDOW_MAX_HEIGHT, 0) ?: 0,
).normalized()
