package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.File

/**
 * Extracts the xkeyboard-config asset (xkb.tar.zst) into `files/xkb` once per
 * install. The compositor needs the data tree before the first keymap compile;
 * extraction is lazy and idempotent (marker file).
 *
 * The asset itself is opened by the app (ParcelFileDescriptor); this class
 * only drives the native extractor.
 */
class XkbManager(
    private val xkbDir: File,
    private val openAssetFd: () -> Int,
) {

    val isReady: Boolean
        get() = File(xkbDir, MARKER).isFile && File(xkbDir, "rules").isDirectory

    /**
     * Extracts when missing. Returns true when the data tree is ready
     * afterwards. Never throws: failures are logged with 40xx codes.
     */
    fun ensureExtracted(): Boolean {
        if (isReady) return true
        if (!xkbDir.exists() && !xkbDir.mkdirs()) {
            StructuredLog.event(
                LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.ROOTFS_VERIFY_FAILED,
                result = "error", errorCode = ErrorCode.ROOTFS_SPACE_INSUFFICIENT,
                fields = mapOf("detail" to "cannot create xkb dir"),
            )
            return false
        }
        val fd = openAssetFd()
        if (fd < 0) {
            StructuredLog.event(
                LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.ROOTFS_VERIFY_FAILED,
                result = "error", errorCode = ErrorCode.ROOTFS_ABSENT,
                fields = mapOf("detail" to "xkb asset missing"),
            )
            return false
        }
        return try {
            val result = CompositorNative.nativeExtractXkb(fd, xkbDir.absolutePath)
            val ok = result?.contains("\"ok\":true") == true
            if (ok) {
                StructuredLog.event(
                    LogLevel.INFO, Component.NATIVE_BRIDGE, Events.ROOTFS_STATE,
                    result = "ok", fields = mapOf("target" to "xkb"),
                )
                File(xkbDir, MARKER).writeText("1")
                isReady
            } else {
                StructuredLog.event(
                    LogLevel.ERROR, Component.NATIVE_BRIDGE, Events.ROOTFS_VERIFY_FAILED,
                    result = "error", errorCode = ErrorCode.ROOTFS_VERIFY_FAILED,
                    fields = mapOf("detail" to (result ?: "null result"), "target" to "xkb"),
                )
                false
            }
        } finally {
            runCatching { android.os.ParcelFileDescriptor.adoptFd(fd).close() }
        }
    }

    private companion object {
        const val MARKER = "xkb-extracted-v1"
    }
}
