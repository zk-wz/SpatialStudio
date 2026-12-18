@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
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
    val displayFrameSize get() = framedSizing.container.let { IntSize(it.width, it.height) }
    private val transparentEdgePx = transparentEdgePx
    private val containerId: Int?
    class Boundary(val bounds: FramedWindowSizing, val source: String)
    var boundary by mutableStateOf<Boundary?>(null)
        private set
    private var placedBoundary: Boundary? = null
    private var pendingResize: IntSize? = null

    init {
        containerId = runCatching { retrievePicoContainerId(activity) }
            .onFailure { logFailure("retrieve", it) }
            .getOrNull()

        containerId?.let { id ->
            active[windowId.raw] = WeakReference(this)
            if (displayBounds() != null) {
                setBoundary("display_bounds")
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
        setBoundary(if (transientOverflow) "transient_resize" else "client_resize", frame)
        pendingResize = null
        return runCatching {
            SpatialContainerManager.resizeWindowContainer(
                id,
                requested.container.width,
                requested.container.height,
            )
            // The old min/max still govern this immediate request until SpatialUI measures the
            // new root. Only a request outside those limits can need a second dispatch.
            val previous = placedBoundary?.bounds?.container
            if (previous != null && !previous.contains(requested.container)) {
                pendingResize = requested.container
            }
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
        setBoundary("natural_size")
    }

    /** Apply boundaries only after the initial resize has reached the Surface. */
    fun onSurfaceSize(width: Int, height: Int) {
        if (containerId == null || boundary != null || displayBounds() == null && (width != sizing.width || height != sizing.height)) return
        setBoundary("surface_size")
    }

    /** Focus can precede the initial Surface callback. The root keeps these constraints on every layout. */
    fun onContainerInteractive() {
        if (containerId != null && boundary == null) setBoundary("container_interactive")
    }

    private fun LinuxWindowSizing.contains(size: IntSize) =
        size.width in minWidth..maxWidth && size.height in minHeight..maxHeight

    private fun setBoundary(source: String, bounds: FramedWindowSizing = framedSizing) {
        val current = boundary?.bounds?.container
        val next = bounds.container
        if (current != null && current.minWidth == next.minWidth && current.maxWidth == next.maxWidth &&
            current.minHeight == next.minHeight && current.maxHeight == next.maxHeight) return
        pendingResize = pendingResize?.takeIf { next.contains(it) }
        boundary = Boundary(bounds, source)
    }

    /** SpatialUI applies windowConstraints while measuring the root, before child placement. */
    fun onBoundaryPlaced(placed: Boundary, measured: IntSize) {
        val id = containerId ?: return
        if (placedBoundary === placed || boundary !== placed || active[windowId.raw]?.get() !== this) return
        placedBoundary = placed
        val bounds = placed.bounds
        val target = pendingResize
        pendingResize = null
        if (target != null && target != measured) {
            runCatching { SpatialContainerManager.resizeWindowContainer(id, target.width, target.height) }
                .onFailure { logFailure("resize_after_constraints", it) }
        }
        StructuredLog.event(
            LogLevel.INFO,
            Component.WINDOW_HOST,
            Events.SURFACE_CHANGED,
            windowId = windowId.raw,
            fields = mapOf(
                "state" to "constraints_applied",
                "source" to placed.source,
                "containerId" to id.toString(),
                "contentMinSize" to "${bounds.content.minWidth}x${bounds.content.minHeight}",
                "contentMaxSize" to "${bounds.content.maxWidth}x${bounds.content.maxHeight}",
                "containerMinSize" to
                    "${bounds.container.minWidth}x${bounds.container.minHeight}",
                "containerMaxSize" to
                    "${bounds.container.maxWidth}x${bounds.container.maxHeight}",
                "transparentEdgePx" to bounds.edgePx.toString(),
            ),
        )
    }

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
