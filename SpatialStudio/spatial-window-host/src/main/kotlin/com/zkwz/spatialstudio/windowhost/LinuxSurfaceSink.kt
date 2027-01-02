package com.zkwz.spatialstudio.windowhost

import android.view.Surface
import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * Surface + input events of the Linux content window, forwarded by
 * [LinuxContainerActivity] to the compositor (Phase 3+). `spatial-window-host`
 * stays PICO-only: the sink interface is implemented by `compositor-host`.
 *
 * Threading: surface callbacks arrive on the main thread; input events arrive
 * on the main thread via the activity's dispatch methods.
 */
interface LinuxSurfaceSink {
    /** The Android Surface for [windowId] was created at its actual pixel size. */
    fun onSurfaceReady(
        windowId: WindowId,
        surface: Surface,
        width: Int,
        height: Int,
        contentCornerRadiusPx: Int,
        renderWidth: Int = width,
        renderHeight: Int = height,
    )

    /** The actual output Surface and the independent Guest raster budget. */
    fun onSurfaceSizeChanged(windowId: WindowId, width: Int, height: Int,
        renderWidth: Int = width, renderHeight: Int = height)

    /** The Android Surface for [windowId] was destroyed. */
    fun onSurfaceGone(windowId: WindowId)

    /** One GPU copy of certified content into independent immutable targets; never resizes Guest. */
    suspend fun freezeFrame(windowId: WindowId, revision: Int, width: Int, height: Int,
        full: Surface, thumbnail: Surface, thumbnailWidth: Int, thumbnailHeight: Int): Boolean

    /** PICO container close observed (user button or host API). */
    fun onWindowContainerClosed(windowId: WindowId)

    /** Immutable GPU contour mask, 256x224 FP16; null clears, no CPU pixel transfer. */
    fun onFeatherMask(windowId: WindowId, width: Int, height: Int, mask: android.hardware.HardwareBuffer?) =
        onFeatherTransition(windowId,width,height,mask,null,1f)

    /** v4 descriptors change only when textures change; progress updates import no buffers. */
    fun onFeatherTransition(windowId: WindowId,width: Int,height: Int,mask: android.hardware.HardwareBuffer?,previous: android.hardware.HardwareBuffer?,blend: Float) {}
    fun onFeatherBlend(windowId: WindowId,width: Int,height: Int,blend: Float) {}

    /** v5 shared immutable caster images and row-major projective matrices, at most three per side. */
    fun onFeatherContours(windowId: WindowId,width: Int,height: Int,current: List<LinuxFeatherSample>,previous: List<LinuxFeatherSample>,blend: Float) {}

    /** Host focus fade on content edges; fraction 0 clears all axes. */
    fun onEdgeFade(windowId: WindowId, left: Boolean, right: Boolean, top: Boolean, bottom: Boolean,
        fraction: Float) {}

    /** User close intent, keeping the guest model and any save dialog alive. */
    fun requestApplicationClose(windowId: WindowId) {}

    /** Explicit instance termination; must not send a normal close/save request. */
    fun forceStopApplication(windowId: WindowId) {}

    /** Resolve the motion target and end its frame, then send any scroll in a second frame. */
    fun onPointerAt(
        windowId: WindowId, x: Float, y: Float, timeMs: Long,
        vertical: Float = 0f, horizontal: Float = 0f, source: PointerAxisSource? = null,
    )

    /** A keyboard command has a logical direction independent of physical mouse inversion. */
    fun scrollByKey(windowId: WindowId, vertical: Float, timeMs: Long)

    /** Last content pointer in the caller's view pixels, for clients without a text caret. */
    fun pointerInView(windowId: WindowId, width: Int, height: Int): android.graphics.RectF?

    /** Absolute pointer motion in the current window's logical coordinates. */
    fun onPointerMotion(windowId: WindowId, x: Float, y: Float, timeMs: Long)

    /** Linux evdev BTN_* code, including side/extra navigation buttons. */
    fun onPointerButton(windowId: WindowId, button: Int, pressed: Boolean, timeMs: Long)

    /** Wayland scroll deltas in surface pixels; FINGER with both deltas zero ends the gesture. */
    fun onPointerAxis(
        windowId: WindowId,
        vertical: Float,
        horizontal: Float,
        source: PointerAxisSource,
        timeMs: Long,
    )

    /** End of a pointer event batch. */
    fun onPointerFrame(windowId: WindowId, timeMs: Long)

    /** Validate a same-session opaque drag token; never authorize external file access. */
    fun acceptsGuestDrag(dragId: String): Boolean = false
    /** True for either end of the current real Guest drag; required for safe presentation retirement. */
    fun hasActiveGuestDrag(id: WindowId): Boolean
    fun onGuestDragEvent(dragId: String, target: WindowId?, action: GuestDragAction, x: Float, y: Float, timeMs: Long) {}

    /** Keyboard event; [scanCode] is the Linux evdev code (0 = unknown). */
    fun onKey(windowId: WindowId, scanCode: Int, pressed: Boolean, timeMs: Long)

    /** Android repeat on an already-down key: IME gets it, native Wayland retains its own repeat. */
    fun onKeyRepeat(windowId: WindowId, scanCode: Int, timeMs: Long)

    /** Keyboard focus gained/lost (activity resume/pause). */
    fun onFocus(windowId: WindowId, focused: Boolean)

    /**
     * 0 = Hidden (hold frame callbacks), 1 = Visible, 2 = Focused.
     * Both visible tiers default to 16 ms. A stopped container is always hidden.
     */
    fun onVisibility(windowId: WindowId, level: Int)

    fun attachIme(windowId: WindowId, target: LinuxImeTarget)
    fun detachIme(windowId: WindowId, target: LinuxImeTarget)
    fun imePreedit(text: String, cursorBegin: Int, cursorEnd: Int)
    fun imeCommit(text: String)
    fun imeCommitDirect(text: String) = imeCommit(text)
    fun imeDelete(before: Int, after: Int)
    fun clipboardSet(text: String, copiedAt: Long)
    /** Explicit PRIMARY read for this window, without replacing the user's clipboard. */
    suspend fun selectedText(windowId: WindowId): String? = null
    /** Bounded PNG from the host's explicit window screenshot action. */
    fun clipboardSetImage(png: ByteArray) {}
}

internal fun LinuxSurfaceSink.sendBrowserBack(windowId: WindowId, timeMs: Long) {
    onKey(windowId, LinuxEvdev.KEY_BROWSER_BACK, true, timeMs)
    onKey(windowId, LinuxEvdev.KEY_BROWSER_BACK, false, timeMs)
}

/** Wayland text-input enable/disable, without surrounding text. */
interface LinuxImeTarget {
    fun onImeEnable(purpose: Int, hint: Int, qt: Boolean = false)
    fun onImeDisable()
    fun onImeCursor(x: Int, y: Int, width: Int, height: Int, bufferWidth: Int, bufferHeight: Int)
}

/** GPU resource generation is stable across receivers and matrix-only changes; no raw native IDs. */
data class LinuxFeatherSample(val buffer: android.hardware.HardwareBuffer,val generation: Long,val matrix: List<Float>) {
    companion object {const val MAX_DIRECT_SOURCES=3}
}
