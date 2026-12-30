package com.zkwz.spatialstudio.compositor

import android.view.Surface

/**
 * The ONLY JNI entry class for the native compositor
 * (`com.zkwz.spatialstudio.compositor.CompositorNative`). Symbols must match
 * `native/crates/native-bridge/src/compositor_jni.rs` exactly.
 *
 * `System.loadLibrary` is idempotent; `app`'s NativeBridge loads the same
 * `libspatial_native.so` first (single library, single class-loader).
 */
object CompositorNative {
    const val REQUEST_NOT_QUEUED = -1
    const val REQUEST_DYNAMIC = 0
    const val REQUEST_FIXED = 1

    init {
        System.loadLibrary("spatial_native")
    }

    /**
     * Starts the compositor thread. Blocks until the Wayland socket is bound
     * and EGL is initialized (or 5s timeout). Returns a JSON result string:
     *   {"ok":true}
     *   {"ok":false,"errorCode":5001|5002,"detail":"..."}
     * [configJson] keys: socketDir, xkbConfigRoot, readbackEnabled,
     * windowWidth, windowHeight.
     */
    external fun nativeStart(configJson: String, listener: CompositorListener): String?

    /** Stops and joins the compositor thread (idempotent). */
    external fun nativeStop()

    /** Positive handles mean queued, not attached. Zero means no message was sent. */
    external fun nativeSurfaceReady(
        windowId: String,
        surface: Surface,
        width: Int,
        height: Int,
        contentCornerRadiusPx: Int,
        presentationRevision: Int,
        renderWidth: Int,
        renderHeight: Int,
    ): Long
    /** Reports adoption by the actual presenter, not just a successful Handler.post. */
    external fun nativeFramePresented(windowId: String, handle: Long, serial: Long, accepted: Boolean)

    /** IO-only, completes after both immutable GPU outputs reach their fences. */
    external fun nativeFreezeFrame(windowId: String, handle: Long, revision: Int, width: Int, height: Int,
        full: Surface, thumbnail: Surface, thumbnailWidth: Int, thumbnailHeight: Int): Boolean

    external fun nativeFeatherMask(version: Int, windowId: String, handle: Long, width: Int, height: Int, mask: android.hardware.HardwareBuffer?, previous: android.hardware.HardwareBuffer?, blend: Float)
    external fun nativeFeatherContours(version: Int,windowId: String,handle: Long,width: Int,height: Int,currentCount: Int,buffers: Array<android.hardware.HardwareBuffer>,generations: LongArray,matrices: FloatArray,blend: Float)
    external fun nativeFeatherBlend(version: Int, windowId: String, handle: Long, width: Int, height: Int, blend: Float)

    /** Host focus fade on content edges; fraction 0 clears all axes. Effects-only repaint. */
    external fun nativeEdgeFade(windowId: String, left: Boolean, right: Boolean, top: Boolean, bottom: Boolean,
        fraction: Float)

    /** Resizes the actual output; xdg configure follows the independent raster budget. */
    external fun nativeResizeWindow(windowId: String, width: Int, height: Int, renderWidth: Int, renderHeight: Int)

    /** Detaches a Surface (stale handles are ignored). */
    external fun nativeSurfaceGone(windowId: String, handle: Long)

    /** User close intent; keep the container alive while the client decides. */
    external fun nativeRequestApplicationClose(windowId: String)
    /** Terminal acknowledgement for a destroyed role, never a stop request. */
    external fun nativeCloseWindow(windowId: String)
    external fun nativeForceStopApplication(windowId: String)
    /** IO-only: live protocol role count, or -1 on unknown/timeout/lifecycle change. */
    external fun nativeCountToplevels(): Int
    /** IO-only: positive permit, -1 for live roles, 0 for unknown/busy. */
    external fun nativeBeginSessionStop(discardWindows: Boolean = false): Long
    external fun nativeFinishSessionStop(token: Long, stopped: Boolean): Boolean

    /** Launch registry association (host resolved the peer pid). */
    external fun nativeSetLaunchId(windowId: String, launchId: String)

    /** Source -1 finishes motion without emitting an axis frame. */
    external fun nativePointerAt(
        windowId: String, timeMs: Int, motion: Boolean, x: Double, y: Double,
        vertical: Double, horizontal: Double, source: Int,
    )
    external fun nativePointerMotion(windowId: String, x: Double, y: Double, timeMs: Int)
    external fun nativePointerButton(windowId: String, button: Int, pressed: Boolean, timeMs: Int)
    external fun nativePointerAxis(
        windowId: String,
        vertical: Double,
        horizontal: Double,
        source: Int,
        timeMs: Int,
    )
    external fun nativePointerFrame(windowId: String, timeMs: Int)
    /** v1: opaque token, explicit target or leave, no clipboard/file body. Non-blocking. */
    external fun nativeDragEvent(version: Int, dragId: String, targetWindowId: String?, action: Int, x: Double, y: Double, timeMs: Int)
    external fun nativeKey(windowId: String, scanCode: Int, pressed: Boolean, timeMs: Int)
    external fun nativeFocus(windowId: String, focused: Boolean)

    /** PICO container visibility tier (0 hidden / 1 visible / 2 focused). */
    external fun nativeSetWindowVisibility(windowId: String, level: Int)

    /** Diagnostics: dumps all window models into the native JSONL. */
    external fun nativeDumpTopology()

    /** Debug-only: reads the framebuffer hash into the native JSONL. */
    external fun nativeReadback(windowId: String)

    /** Debug override of the concurrent toplevel cap. */
    external fun nativeSetMaxWindows(max: Int)

    /** Debug: pin the visibility tier (activity updates ignored). */
    external fun nativePinVisibility(windowId: String, level: Int)

    /** Debug: release a visibility pin. */
    external fun nativeUnpinVisibility(windowId: String)

    /**
     * Extracts a tar.zst archive from a borrowed asset fd into [destPath].
     * Returns `{"ok":true,"wroteBytes":N,"entryCount":N}` or an error JSON.
     */
    external fun nativeExtractXkb(fd: Int, destPath: String): String?

    /**
     * Upcall interface: every method runs on the compositor thread; the
     * implementation (CompositorHost) marshals to the main thread itself.
     */
    interface CompositorListener {
        /** REQUEST_NOT_QUEUED or the raster policy actually enqueued on Main. */
        fun onWindowRequest(
            windowId: String,
            appId: String,
            pid: Int,
            parentId: String?,
            width: Int,
            height: Int,
            naturalWidth: Int,
            naturalHeight: Int,
            minWidth: Int,
            minHeight: Int,
            maxWidth: Int,
            maxHeight: Int,
            presentationRevision: Int,
            preparing: Boolean,
        ): Int
        fun onWindowSurfaceAttachFailed(windowId: String, surfaceHandle: Long, presentationRevision: Int): Boolean
        fun onWindowFrameSubmitted(windowId: String, surfaceHandle: Long, presentationRevision: Int, serial: Long,
            contentLeft: Int, contentTop: Int, contentWidth: Int, contentHeight: Int,
            renderLeft: Int, renderTop: Int, renderWidth: Int, renderHeight: Int): Boolean
        fun onWindowResizeRequest(
            windowId: String,
            width: Int,
            height: Int,
            transientOverflow: Boolean,
        )
        fun onWindowClose(windowId: String): Boolean
        fun onWindowUnmapped(windowId: String, revision: Int)
        fun onWindowMinimizeRequest(windowId: String, presentationRevision: Int)
        fun onCloseEscalated(windowId: String, launchId: String?, stage: String)
        fun onFatal(errorCode: Int, detail: String)
        fun onWindowParentChanged(windowId: String, parentId: String?)
        fun onWindowPresentationChanged(windowId: String, embedded: Boolean, revision: Int)
        fun onWindowMetadataChanged(windowId: String, appId: String, title: String)
        fun onWindowRejected(windowId: String, reason: String)
        fun onImeEnable(windowId: String, purpose: Int, hint: Int)
        fun onImeDisable(windowId: String)
        fun onImeCursor(windowId: String, x: Int, y: Int, width: Int, height: Int, bufferWidth: Int, bufferHeight: Int)
        fun onGuestCopy(bytes: ByteArray, mime: String, copiedAt: Long, system: Boolean, history: Boolean)
        fun onDragStarted(dragId: String, windowId: String, button: Int)
        fun onDragEnded(dragId: String, accepted: Boolean)
        fun onDragIcon(dragId: String, width: Int, height: Int, rgba: ByteArray)
    }

    external fun nativeImePreedit(text: String, cursorBegin: Int, cursorEnd: Int)
    external fun nativeImeCommit(text: String)
    external fun nativeImeDelete(before: Int, after: Int)
    external fun nativeClipboardSet(text: String, copiedAt: Long)
    external fun nativeReadPrimarySelection(windowId: String): String?
    external fun nativeClipboardSetImage(png: ByteArray)
}
