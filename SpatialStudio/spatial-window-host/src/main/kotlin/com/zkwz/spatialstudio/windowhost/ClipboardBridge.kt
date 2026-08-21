package com.zkwz.spatialstudio.windowhost

/**
 * Shared origin token for the Linux ↔ Android text clipboard.
 * Never log clip bodies; only MIME/byte counts.
 */
object ClipboardBridge {
    const val ORIGIN_EXTRA = "com.zkwz.spatialstudio.clip.origin"
}
