package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.media.MediaControlEndpoint

/** Host-internal diagnostics are callable only through the Debug receiver. */
internal interface MediaWindowEndpoint : MediaControlEndpoint {
    fun selectLibraryMediaForDebug(relativePath: String): Boolean
    fun captureFrame(requestId: String): Boolean
    fun recreateSurface(requestId: String): Boolean
    fun resizeWindow(width: Int, height: Int): Boolean
}
