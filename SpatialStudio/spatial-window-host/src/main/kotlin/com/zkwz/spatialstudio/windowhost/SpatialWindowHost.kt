@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.os.Bundle
import android.view.SurfaceView
import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.pico.spatial.core.container.SpatialContainerManager
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.runtime.api.SessionId
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.lang.ref.WeakReference

/**
 * The ONLY adapter between the app and PICO window containers. All container
 * operations (open/close/validate) go through this class; nothing else may call
 * SpatialContainerManager or the container DSL (module boundary, AGENTS.md).
 */
class SpatialWindowHost(
    private val context: Context,
    val registry: WindowContainerRegistry,
    private val sessionId: SessionId,
    private val childWindowFrameConfig: ChildWindowFrameConfig = ChildWindowFrameConfig(),
) {
    private val mediaControls = java.util.concurrent.ConcurrentHashMap<WindowId, MediaWindowEndpoint>()
    private val linuxSurfaces = java.util.concurrent.ConcurrentHashMap<WindowId, WeakReference<SurfaceView>>()
    private val linuxDragEndpoints = java.util.concurrent.ConcurrentHashMap<WindowId, WeakReference<LinuxDragEndpoint>>()
    @Volatile
    private var spatialDensity = 2.0f

    init {
        // host-side container closes (user button / close API / open failure)
        // reach the compositor so the model can enter Closing and converge
        registry.onClosed = { windowId ->
            (context.applicationContext as? SpatialWindowHostProvider)
                ?.surfaceSink
                ?.onWindowContainerClosed(windowId)
        }
    }
    /**
     * Opens the placeholder Linux content window. Never starts a guest process
     * (Phase 1 boundary). Throws IllegalStateException on failure after logging.
     */
    fun openLinuxWindow(
        windowId: WindowId = Ids.newWindowId(),
        parentId: String = PARENT_ID_MAIN,
        sizing: LinuxWindowSizing = DEFAULT_LINUX_WINDOW_SIZING,
        appId: String = "",
        backPolicy: LinuxBackPolicy = LinuxBackPolicy.PICO_SYSTEM,
        peerPid: Int = 0,
    ): WindowId {
        val spec = WindowContainerSpecs.LINUX_WINDOW
        val framedSizing = sizing.withTransparentEdge(childWindowFrameConfig.edgePx(spatialDensity))
        val contentCornerRadiusPx = childWindowFrameConfig.contentCornerRadiusPx(spatialDensity)
        val normalizedSizing = framedSizing.content
        val containerSizing = framedSizing.container
        val tag = containerTag(sessionId.raw, windowId.raw)
        registry.onOpenRequested(
            windowId,
            WindowContentSource.LINUX,
            spec.containerName,
            tag,
            parentId,
            backPolicy = backPolicy,
        )
        if (appId.isNotEmpty()) registry.updateAppId(windowId, appId)
        registry.updatePeerPid(windowId, peerPid)
        return StructuredLog.span(
            Component.WINDOW_HOST,
            Events.CONTAINER_OPEN_REQUEST,
            windowId = windowId.raw,
            errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
        ) {
            try {
                val bundle = Bundle().apply {
                    putString(BUNDLE_KEY_WINDOW_ID, windowId.raw)
                    putString(BUNDLE_KEY_PARENT_ID, parentId)
                    putInt(BUNDLE_KEY_WINDOW_WIDTH, normalizedSizing.width)
                    putInt(BUNDLE_KEY_WINDOW_HEIGHT, normalizedSizing.height)
                    putInt(BUNDLE_KEY_WINDOW_MIN_WIDTH, normalizedSizing.minWidth)
                    putInt(BUNDLE_KEY_WINDOW_MIN_HEIGHT, normalizedSizing.minHeight)
                    putInt(BUNDLE_KEY_WINDOW_MAX_WIDTH, normalizedSizing.maxWidth)
                    putInt(BUNDLE_KEY_WINDOW_MAX_HEIGHT, normalizedSizing.maxHeight)
                    putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, framedSizing.edgePx)
                    putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, contentCornerRadiusPx)
                    putString(BUNDLE_KEY_BACK_POLICY, backPolicy.wireValue)
                }
                SpatialContainerManager.openWindowContainer(context, spec.containerName, tag, bundle)
                registry.onContainerOpened(windowId)
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_OPENED,
                    windowId = windowId.raw, result = "ok",
                    fields = mapOf(
                        "container" to spec.containerName,
                        "tag" to tag,
                        "parentId" to parentId,
                        "initialSize" to "${normalizedSizing.width}x${normalizedSizing.height}",
                        "minSize" to "${normalizedSizing.minWidth}x${normalizedSizing.minHeight}",
                        "maxSize" to "${normalizedSizing.maxWidth}x${normalizedSizing.maxHeight}",
                        "containerInitialSize" to "${containerSizing.width}x${containerSizing.height}",
                        "transparentEdgePx" to framedSizing.edgePx.toString(),
                        "contentCornerRadiusPx" to contentCornerRadiusPx.toString(),
                        "appId" to appId,
                        "backPolicy" to backPolicy.wireValue,
                    ),
                )
            } catch (e: IllegalStateException) {
                registry.onContainerClosed(windowId)
                val code = if (e.message?.contains("not registered", ignoreCase = true) == true) {
                    ErrorCode.CONTAINER_NOT_REGISTERED
                } else {
                    ErrorCode.CONTAINER_OPEN_FAILED
                }
                StructuredLog.event(
                    LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_OPEN_REQUEST,
                    windowId = windowId.raw, result = "error", errorCode = code,
                    fields = mapOf("container" to spec.containerName, "detail" to (e.message ?: "")),
                )
                throw e
            }
            windowId
        }
    }

    /** Resize an existing Linux container by physical pixels, within its xdg bounds. */
    fun resizeWindow(
        windowId: WindowId,
        width: Int,
        height: Int,
        transientOverflow: Boolean = false,
    ): Boolean = PicoWindowSizing.requestResize(
        windowId,
        width,
        height,
        transientOverflow,
    )

    internal fun registerLinuxSurface(windowId: WindowId, surfaceView: SurfaceView) {
        linuxSurfaces[windowId] = WeakReference(surfaceView)
    }

    internal fun registerLinuxDragEndpoint(windowId: WindowId, endpoint: LinuxDragEndpoint) {
        linuxDragEndpoints[windowId] = WeakReference(endpoint)
    }

    internal fun unregisterLinuxDragEndpoint(windowId: WindowId, endpoint: LinuxDragEndpoint) {
        linuxDragEndpoints.computeIfPresent(windowId) { _, reference ->
            if (reference.get() === endpoint) null else reference
        }
    }

    /** Called on the same main queue as all other window callbacks. */
    fun startGuestDrag(request: GuestDragRequest): Boolean =
        linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.startGuestDrag(request) == true

    fun updateGuestDragIcon(request: GuestDragRequest, width: Int, height: Int, rgba: ByteArray) {
        linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.updateGuestDragIcon(request.dragId, width, height, rgba)
    }

    fun endGuestDrag(request: GuestDragRequest) {
        linuxDragEndpoints[WindowId(request.sourceWindowId)]?.get()?.endGuestDrag(request.dragId)
    }

    internal fun unregisterLinuxSurface(windowId: WindowId, surfaceView: SurfaceView) {
        linuxSurfaces.computeIfPresent(windowId) { _, reference ->
            if (reference.get() === surfaceView) null else reference
        }
    }

    internal fun linuxSurfaceForDebug(windowId: WindowId): SurfaceView? {
        val surface = linuxSurfaces[windowId]?.get()
        if (surface == null) linuxSurfaces.remove(windowId)
        return surface
    }

    internal fun linuxSurfacesForDebug(): Map<WindowId, SurfaceView> = buildMap {
        linuxSurfaces.forEach { (windowId, reference) ->
            val surface = reference.get()
            if (surface == null) {
                linuxSurfaces.remove(windowId, reference)
            } else {
                put(windowId, surface)
            }
        }
    }

    /** Opens a product host-decoded media window over a private app-files-relative source. */
    fun openMediaPlayer(mediaPath: String, title: String): WindowId {
        val windowId = Ids.newWindowId()
        val spec = WindowContainerSpecs.MEDIA_PLAYER
        val tag = containerTag(sessionId.raw, windowId.raw)
        val edgePx = childWindowFrameConfig.edgePx(spatialDensity)
        val contentCornerRadiusPx = childWindowFrameConfig.contentCornerRadiusPx(spatialDensity)
        val contentSize = expectedPx(spec.widthDp, spec.heightDp, spatialDensity)
        registry.onOpenRequested(
            windowId, WindowContentSource.HOST_MEDIA, spec.containerName, tag, PARENT_ID_MAIN,
            title = title.take(160),
        )
        val bundle = Bundle().apply {
            putString(BUNDLE_KEY_WINDOW_ID, windowId.raw)
            putString(BUNDLE_KEY_PARENT_ID, PARENT_ID_MAIN)
            putString(BUNDLE_KEY_MEDIA_PATH, mediaPath)
            putString(BUNDLE_KEY_MEDIA_TITLE, title.take(160))
            putInt(BUNDLE_KEY_WINDOW_WIDTH, contentSize.width)
            putInt(BUNDLE_KEY_WINDOW_HEIGHT, contentSize.height)
            putInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX, edgePx)
            putInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX, contentCornerRadiusPx)
        }
        return try {
            SpatialContainerManager.openWindowContainer(context, spec.containerName, tag, bundle)
            registry.onContainerOpened(windowId)
            StructuredLog.event(
                LogLevel.INFO,
                Component.WINDOW_HOST,
                Events.CONTAINER_OPENED,
                windowId = windowId.raw,
                result = "ok",
                fields = mapOf(
                    "container" to spec.containerName,
                    "tag" to tag,
                    "contentSize" to "${contentSize.width}x${contentSize.height}",
                    "transparentEdgePx" to edgePx.toString(),
                    "contentCornerRadiusPx" to contentCornerRadiusPx.toString(),
                ),
            )
            windowId
        } catch (e: Throwable) {
            registry.onContainerClosed(windowId)
            StructuredLog.event(
                LogLevel.ERROR,
                Component.WINDOW_HOST,
                Events.CONTAINER_OPEN_REQUEST,
                windowId = windowId.raw,
                result = "error",
                errorCode = ErrorCode.CONTAINER_OPEN_FAILED,
                fields = mapOf("container" to spec.containerName, "detail" to (e.message ?: "")),
            )
            throw e
        }
    }

    internal fun registerMediaControl(windowId: WindowId, endpoint: MediaWindowEndpoint) {
        mediaControls[windowId] = endpoint
    }

    internal fun unregisterMediaControl(windowId: WindowId, endpoint: MediaWindowEndpoint) {
        mediaControls.remove(windowId, endpoint)
    }

    fun controlMediaPlayer(windowId: WindowId, command: MediaCommand): MediaPlaybackSnapshot? =
        mediaControls[windowId]?.execute(command)

    fun captureMediaFrame(windowId: WindowId, requestId: String): Boolean =
        mediaControls[windowId]?.captureFrame(requestId) ?: false

    fun recreateMediaSurface(windowId: WindowId, requestId: String): Boolean =
        mediaControls[windowId]?.recreateSurface(requestId) ?: false

    fun resizeMediaPlayer(windowId: WindowId, width: Int, height: Int): Boolean =
        mediaControls[windowId]?.resizeWindow(width, height) ?: false

    /** Requests PICO to restore an existing tagged container without reopening its guest window. */
    fun restoreWindow(windowId: WindowId): Boolean {
        val record = registry.windows.value[windowId]
        if (record == null) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw, result = "error",
                fields = mapOf("detail" to "unknown window"),
            )
            return false
        }
        return try {
            val restored = SpatialContainerManager.restoreWindowContainer(record.containerName, record.tag)
            StructuredLog.event(
                if (restored) LogLevel.INFO else LogLevel.WARN,
                Component.WINDOW_HOST,
                Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw,
                result = if (restored) "ok" else "error",
                fields = mapOf(
                    "container" to record.containerName,
                    "tag" to record.tag,
                    "restored" to restored.toString(),
                ),
            )
            restored
        } catch (e: Throwable) {
            StructuredLog.event(
                LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_RESTORE_REQUEST,
                windowId = windowId.raw, result = "error",
                fields = mapOf("detail" to (e.message ?: e.javaClass.simpleName)),
            )
            false
        }
    }

    /** Closes the window for [windowId]. Actual registry removal is activity-driven (onDestroy). */
    fun closeWindow(windowId: WindowId) {
        val record = registry.windows.value[windowId]
        if (record == null) {
            StructuredLog.event(
                LogLevel.WARN, Component.WINDOW_HOST, Events.CONTAINER_CLOSE_REQUEST,
                windowId = windowId.raw, result = "error", errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
                fields = mapOf("detail" to "unknown window"),
            )
            return
        }
        registry.onCloseRequested(windowId)
        StructuredLog.span(
            Component.WINDOW_HOST,
            Events.CONTAINER_CLOSE_REQUEST,
            windowId = windowId.raw,
            errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
        ) {
            try {
                SpatialContainerManager.closeWindowContainer(record.containerName, record.tag)
                StructuredLog.event(
                    LogLevel.INFO, Component.WINDOW_HOST, Events.CONTAINER_CLOSED,
                    windowId = windowId.raw, result = "ok",
                    fields = mapOf("container" to record.containerName),
                )
            } catch (e: Throwable) {
                registry.onCloseFailed(windowId, record.state)
                StructuredLog.event(
                    LogLevel.ERROR, Component.WINDOW_HOST, Events.CONTAINER_CLOSE_REQUEST,
                    windowId = windowId.raw, result = "error", errorCode = ErrorCode.CONTAINER_CLOSE_FAILED,
                    fields = mapOf("detail" to (e.message ?: "")),
                )
                throw e
            }
        }
    }

    /**
     * Validates both specs against the runtime Spatial density and logs the
     * computed pixel sizes. Density != 2.0 is recorded, not fatal (assertion
     * happens in the device smoke step).
     */
    fun validateSpecs(density: Float) {
        spatialDensity = density
        for (spec in listOf(
            WindowContainerSpecs.LAUNCHER,
            WindowContainerSpecs.LINUX_WINDOW,
            WindowContainerSpecs.MEDIA_PLAYER,
        )) {
            val px = expectedPx(spec.widthDp, spec.heightDp, density)
            val edgeDp = if (spec == WindowContainerSpecs.LAUNCHER) {
                0
            } else {
                childWindowFrameConfig.transparentEdgeDp
            }
            StructuredLog.event(
                LogLevel.INFO, Component.WINDOW_HOST, Events.WINDOW_SPEC_VALIDATED,
                fields = mapOf(
                    "container" to spec.containerName,
                    "dp" to "${spec.widthDp}x${spec.heightDp}",
                    "density" to density.toString(),
                    "expectedPx" to "${px.width}x${px.height}",
                    "materialBackground" to spec.materialBackground.toString(),
                    "transparentEdgeDp" to edgeDp.toString(),
                ),
            )
        }
    }
}
