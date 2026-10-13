package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.image.IsolatedImageService

open class HostImageDecodeService : IsolatedImageService() {
    override fun decode(fd: Int, kind: Int, width: Int, height: Int): LongArray? = NativeBridge.nativeImageDecode(fd, kind, width, height)
}
