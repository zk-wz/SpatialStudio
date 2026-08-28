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
    val sizing: LinuxWindowSizing,
    transparentEdgePx: Int,
) {
    private val framedSizing = sizing.withTransparentEdge(transparentEdgePx)
    private val containerId: Int?
    private var boundaryApplied = false
    private var interactiveBoundaryApplied = false

    init {
        containerId = runCatching { retrievePicoContainerId(activity) }
            .onFailure { logFailure("retrieve", it) }
            .getOrNull()

        containerId?.let { id ->
            active[windowId.raw] = WeakReference(this)
            runCatching {
                SpatialContainerManager.resizeWindowContainer(
                    id,
                    framedSizing.container.width,
                    framedSizing.container.height,
                )
            }.onFailure { logFailure("initial_resize", it) }
        }
    }

    /** Product-facing resize request; PICO applies the already-installed bounds. */
    fun requestResize(width: Int, height: Int): Boolean {
        val id = containerId ?: return false
        val boundedWidth = width.coerceIn(sizing.minWidth, sizing.maxWidth)
        val boundedHeight = height.coerceIn(sizing.minHeight, sizing.maxHeight)
        val requested = framedContentSize(boundedWidth, boundedHeight, framedSizing.edgePx)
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

    /** Apply boundaries only after the initial resize has reached the Surface. */
    fun onSurfaceSize(width: Int, height: Int) {
        val id = containerId ?: return
        if (boundaryApplied || width != sizing.width || height != sizing.height) return
        applyBoundary(id, "surface_size")
    }

    /** Reassert after the PICO container is fully interactive to close the
     * startup race where an early boundary update can retain default bounds. */
    fun onContainerInteractive() {
        val id = containerId ?: return
        if (interactiveBoundaryApplied) return
        interactiveBoundaryApplied = applyBoundary(id, "container_interactive")
    }

    private fun applyBoundary(id: Int, source: String): Boolean = runCatching {
        SpatialContainerManager.setWindowContainerBoundary(
            id,
            Form.PLANAR,
            framedSizing.container.minWidth,
            framedSizing.container.maxWidth,
            framedSizing.container.minHeight,
            framedSizing.container.maxHeight,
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
                "contentMinSize" to "${sizing.minWidth}x${sizing.minHeight}",
                "contentMaxSize" to "${sizing.maxWidth}x${sizing.maxHeight}",
                "containerMinSize" to
                    "${framedSizing.container.minWidth}x${framedSizing.container.minHeight}",
                "containerMaxSize" to
                    "${framedSizing.container.maxWidth}x${framedSizing.container.maxHeight}",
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

        fun requestResize(windowId: WindowId, width: Int, height: Int): Boolean {
            val sizing = active[windowId.raw]?.get()
            if (sizing == null) {
                active.remove(windowId.raw)
                return false
            }
            return sizing.requestResize(width, height)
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

internal fun bundleWindowSizing(bundle: Bundle?): LinuxWindowSizing = LinuxWindowSizing(
    width = bundle?.getInt(BUNDLE_KEY_WINDOW_WIDTH, 1920) ?: 1920,
    height = bundle?.getInt(BUNDLE_KEY_WINDOW_HEIGHT, 1080) ?: 1080,
    minWidth = bundle?.getInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, 0) ?: 0,
    minHeight = bundle?.getInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, 0) ?: 0,
    maxWidth = bundle?.getInt(BUNDLE_KEY_WINDOW_MAX_WIDTH, 0) ?: 0,
    maxHeight = bundle?.getInt(BUNDLE_KEY_WINDOW_MAX_HEIGHT, 0) ?: 0,
).normalized()
